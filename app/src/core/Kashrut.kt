package il.nekudot.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** [dated] = a certificate with a published date that has not passed. [orExpired] = also keep the ones whose date did pass (shown last and marked). */
data class KosherFilter(val dated: Boolean = false, val level: String = "", val type: String = "", val source: String = "", val body: String = "",
                        val orExpired: Boolean = false) {
    val active get() = dated || level.isNotEmpty() || type.isNotEmpty() || body.isNotEmpty() || source.isNotEmpty()
    fun summary() = listOf(if (dated && orExpired) "כשרות לפי רישום" else if (dated) "תאריך תוקף שטרם חלף" else "", level, type, body, source).filter { it.isNotEmpty() }.joinToString(" · ")
}

data class Listing(val id: Int, val uid: Long, val source: String, val level: String, val types: List<String>,
                   val until: String, val checked: String, val body: String, val url: String, val supplement: Listing? = null) {
    val agencies: List<String> = body.replace("בד\"צ","בד״ץ").replace("בד\"ץ","בד״ץ")
        .replace("בד״ץ עדה חרדית","בד״ץ העדה החרדית")
        .replace("בד״ץ מהדרין רובין","בד״ץ מהדרין הרב רובין")
        .split(Regex("""[. ]+ו?(?=בד״ץ )| ו(?=הרב לנדא|חתם סופר)""")).filter { it.isNotBlank() }
    fun entries() = listOfNotNull(this, supplement)
    fun matches(f: KosherFilter, day: String): Boolean =
        matchesSingle(f,day) || supplement?.matchesSingle(f,day) == true
    /** the published date has passed for every listing of this business */
    fun expired(day: String): Boolean = entries().map { it.until }.filter { it.isNotEmpty() }.let { d -> d.isNotEmpty() && d.all { day > it } }
    /** short text for a result row */
    fun note(day: String): String =
        if (!expired(day)) "פרטי כשרות בכרטיס" else {
            val which = (entries().map { it.body } + entries().map { it.description() }).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            "הייתה כשרות" + (if (which.isEmpty()) "" else " ($which)") + ", פג התוקף בתאריך " + Kashrut.display(entries().maxOf { it.until })
        }
    fun status(day: String) = when {
        day < checked -> "יש לבדוק את תאריך המכשיר"
        until.isEmpty() -> "לא פורסם תאריך תוקף במידע שנאסף"
        day > until -> "הייתה כשרות, פג התוקף בתאריך"
        else -> "לפי הרשומה, התוקף עד"
    }
    private fun matchesSingle(f: KosherFilter, day: String): Boolean =
        day >= checked && (!f.dated || (until.isNotEmpty() && (f.orExpired || day <= until))) &&
        (f.body.isEmpty() || f.body in agencies) && (f.source.isEmpty() || f.source == source) && (f.level.isEmpty() || f.level == level) &&
        (f.type.isEmpty() || f.type in types)
    fun description() = listOf(level, types.joinToString(" / ")).filter { it.isNotEmpty() }.joinToString(" · ")
}

/** records are keyed by the permanent uid of the business, so they survive a rebuild of the database */
class Kashrut(val records: Map<Long, Listing> = emptyMap()) {
    private val listings = records.values.flatMap { it.entries() }
    val sources = listings.map { it.source }.filter { it.isNotBlank() }.distinct().sorted()
    val bodies = listings.flatMap { it.agencies }.distinct().sorted()
    private val named = bodies.filter { it.startsWith("בד״ץ ") }.sortedByDescending { it.length }
    companion object {
        /** id of the food group in the category table */
        const val FOOD = 1
        fun day() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        fun display(s: String) = s.split("-").reversed().joinToString(".")
        fun parse(text: String): Kashrut {
            val data = HashMap<Long, Listing>()
            for (line in text.lineSequence().filter { it.isNotBlank() }) {
                val a = line.split('\t')
                require(a.size == 9 && (a[8].startsWith("https://") || (a[2].isEmpty() && a[8].isEmpty() && a[7].isNotBlank() && a[5].isEmpty())))
                val entry = Listing(a[0].toInt(), a[1].toLong(), a[2], a[3], a[4].split(",").filter { it.isNotBlank() }, a[5], a[6], a[7], a[8])
                val previous = data[entry.uid]
                data[entry.uid] = if (previous == null) entry else {
                    require(previous.uid == entry.uid && previous.supplement == null && entry.source.isEmpty() && previous.source != entry.source)
                    previous.copy(supplement = entry)
                }
            }
            return Kashrut(data)
        }
    }
    fun get(p: Poi) = records[p.uid]?.takeIf { p.grpId == FOOD }
    fun condition(f: KosherFilter): String {
        if (!f.active) return ""
        val now = day()
        val ids = records.values.filter { it.matches(f, now) }
        if (ids.isEmpty()) return " AND 0=1"
        return " AND p.grp_id=$FOOD AND p.uid IN (" + ids.joinToString(",") { it.uid.toString() } + ")"
    }
    /** uids that match only because their certificate already ended */
    fun expiredIn(f: KosherFilter): Set<Long> {
        if (!f.active) return emptySet()
        val now = day()
        return records.values.filter { it.matches(f, now) && it.expired(now) }.map { it.uid }.toHashSet()
    }
    fun interpret(q: String, initial: KosherFilter): Pair<String,KosherFilter> {
        if (records.isEmpty()) return q to initial
        var f = initial
        var cleaned = q.replace(Regex("""בד["״׳']?[ץצ](?=\s)"""), "בד״ץ")
        if ("בד״ץ" in cleaned) {
            for (agency in named) {
                val pattern = Regex("""(?:^|\s)""" + Regex.escape(agency) + """(?=\s|$)""")
                if (pattern.containsMatchIn(cleaned)) {
                    f = f.copy(body = agency)
                    cleaned = pattern.replace(cleaned, " ")
                    break
                }
            }
        }
        if (Regex("""(?:^|\s)בד["״׳']?[ץצ](?=\s|$)""").containsMatchIn(cleaned)) {
            return cleaned to f.copy(body = "אין מידע על גוף הכשרות המבוקש")
        }
        val words = cleaned.trim().split(Regex("\\s+"))
        val rest = words.filter { w ->
            when (w) {
                "מהדרין","למהדרין" -> f = f.copy(level="מהדרין", dated=true, orExpired=true)
                "כשר","כשרה","כשרות","כשרים" -> f = f.copy(dated=true, orExpired=true)
                "בשרי","בשרית" -> f = f.copy(type="בשרי", dated=true, orExpired=true)
                "חלבי","חלבית" -> f = f.copy(type="חלבי", dated=true, orExpired=true)
                "פרווה","פרוה" -> f = f.copy(type="פרווה", dated=true, orExpired=true)
                else -> return@filter true
            }
            false
        }
        // מסעדה is also a locality. A standalone dining request should select restaurants.
        val terms = if (f.active && rest.firstOrNull() == "מסעדה") listOf("מסעדות") + rest.drop(1) else rest
        return terms.joinToString(" ") to f
    }
}
