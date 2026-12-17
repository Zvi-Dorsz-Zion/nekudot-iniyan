package il.nekudot.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class KosherFilter(val dated: Boolean = false, val level: String = "", val type: String = "", val source: String = "", val body: String = "") {
    val active get() = dated || level.isNotEmpty() || type.isNotEmpty() || body.isNotEmpty() || source.isNotEmpty()
    fun summary() = listOf(if (dated) "תאריך תוקף שטרם חלף" else "", level, type, body, source).filter { it.isNotEmpty() }.joinToString(" · ")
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
    fun status(day: String) = when {
        day < checked -> "יש לבדוק את תאריך המכשיר"
        until.isEmpty() -> "לא פורסם תאריך תוקף במידע שנאסף"
        day > until -> "תוקף התעודה ברשומה פג"
        else -> "לפי הרשומה, התוקף עד"
    }
    private fun matchesSingle(f: KosherFilter, day: String): Boolean =
        day >= checked && (if (until.isEmpty()) !f.dated else day <= until) &&
        (f.body.isEmpty() || f.body in agencies) && (f.source.isEmpty() || f.source == source) && (f.level.isEmpty() || f.level == level) &&
        (f.type.isEmpty() || f.type in types)
    fun description() = listOf(level, types.joinToString(" / ")).filter { it.isNotEmpty() }.joinToString(" · ")
}

class Kashrut(val records: Map<Int, Listing> = emptyMap()) {
    private val listings = records.values.flatMap { it.entries() }
    val sources = listings.map { it.source }.filter { it.isNotBlank() }.distinct().sorted()
    val bodies = listings.flatMap { it.agencies }.distinct().sorted()
    private val named = bodies.filter { it.startsWith("בד״ץ ") }.sortedByDescending { it.length }
    companion object {
        fun day() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        fun display(s: String) = s.split("-").reversed().joinToString(".")
        fun parse(text: String): Kashrut {
            val data = HashMap<Int, Listing>()
            for (line in text.lineSequence().filter { it.isNotBlank() }) {
                val a = line.split('\t')
                require(a.size == 9 && (a[8].startsWith("https://") || (a[2].isEmpty() && a[8].isEmpty() && a[7].isNotBlank() && a[5].isEmpty())))
                val entry = Listing(a[0].toInt(), a[1].toLong(), a[2], a[3], a[4].split(",").filter { it.isNotBlank() }, a[5], a[6], a[7], a[8])
                val previous = data[entry.id]
                data[entry.id] = if (previous == null) entry else {
                    require(previous.uid == entry.uid && previous.supplement == null && entry.source.isEmpty() && previous.source != entry.source)
                    previous.copy(supplement = entry)
                }
            }
            return Kashrut(data)
        }
    }
    fun get(p: Poi) = records[p.id]?.takeIf { it.uid == p.uid && p.grpId == 1 }
    fun condition(f: KosherFilter): String {
        if (!f.active) return ""
        val now = day()
        val ids = records.values.filter { it.matches(f, now) }
        if (ids.isEmpty()) return " AND 0=1"
        return " AND p.grp_id=1 AND p.id IN (" + ids.joinToString(",") { it.id.toString() } + ")"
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
                "מהדרין","למהדרין" -> f = f.copy(level="מהדרין", dated=true)
                "כשר","כשרה","כשרות" -> f = f.copy(dated=true)
                "בשרי","בשרית" -> f = f.copy(type="בשרי", dated=true)
                "חלבי","חלבית" -> f = f.copy(type="חלבי", dated=true)
                "פרווה","פרוה" -> f = f.copy(type="פרווה", dated=true)
                else -> return@filter true
            }
            false
        }
        // מסעדה is also a locality. A standalone dining request should select restaurants.
        val terms = if (f.active && rest.firstOrNull() == "מסעדה") listOf("מסעדות") + rest.drop(1) else rest
        return terms.joinToString(" ") to f
    }
}
