package il.nekudot.core

class Alt(val kind: Int, val fts: String?, val catId: Int, val sub: String?, val w: Int) {
    var bit = 0

    companion object {
        const val FTS = 0
        const val CAT = 1
        const val SUB = 2
    }
}

class QTok(val raw: String, val fuzzyOk: Boolean, val strong: Boolean = true)

class QGroup(val tokens: List<QTok>, val alts: MutableList<Alt>, val catIds: Set<Int>, val subs: Set<String>, val label: String)

class Analysis(
    val groups: List<QGroup>, val cityId: Int, val nearMe: Boolean, val phone: String?,
    val tokens: List<String>, val catNames: List<String>,
    /** the city was guessed from a bare word that may also be a name ("אלעד", "עמנואל") */
    val citySoft: Boolean = false,
    /** the query without its city / near-me words */
    val phrase: List<String> = tokens
)

class Catalog(val cats: List<Category>, val cities: List<City>, val subs: Map<Int, String> = emptyMap(), val sources: Map<Int, String> = emptyMap()) {
    val subIds: Map<String, Int> = subs.entries.associate { it.value to it.key }
    val catById: Map<Int, Category> = cats.associateBy { it.id }
    val catByName: Map<String, Category> = cats.filter { !it.isGroup }.associateBy { it.name }
    val groups: List<Category> = cats.filter { it.isGroup }.sortedBy { it.ord }
    val cityById: Map<Int, City> = cities.associateBy { it.id }
    val cityByName: Map<String, City> = cities.associateBy { it.name }
    fun categoriesOf(group: Int): List<Category> = cats.filter { it.parentId == group }.sortedByDescending { it.cnt }
}

/** Turns a free-text Hebrew query into groups of alternatives (words, stems, skeletons, concepts -> categories). */
class Analyzer(private val cat: Catalog, private val th: Thesaurus) {
    private val ambiguous = setOf("אזור", "נשר", "מרכז", "חמד", "שלווה", "שחר", "אור", "גיל", "גילת", "אורה", "עוז", "חולדה", "תא", "בש", "רג", "כס", "אשל", "עופר", "אביב", "מגדל", "חצב", "נטע", "ידידיה", "גפנ", "בני", "אדמ", "להב", "אומנ", "רימונ", "סלע", "ברכה", "אחווה", "נועמ", "מצפה", "ארז", "חגור", "גזית", "גוננ", "גשר", "גבע", "שילה", "צור", "שקד")
    private val cityPhrases: List<Pair<List<String>, Int>>

    companion object {
        /** a one-word city that opens the query ("חיפה מוסך") is accepted only when it is a sizeable place */
        private const val LEADING_CITY_MIN = 300
        private val AREA = setOf("באזור", "באיזור", "בסביבה", "בסביבת")
        private val AFTER_NEAR = setOf("אלי", "אליי", "אלינו", "עלי", "עליי", "שלי", "שלנו", "לי", "לנו")
        private const val MARKS = "\"'\u05F3\u05F4\u2019\u201D\u201C\u2018"
    }

    init {
        val list = ArrayList<Pair<List<String>, Int>>()
        for (c in cat.cities) list.add(Pair(Text.tokens(Text.normalize(c.name)), c.id))
        for ((ph, name) in th.aliases) cat.cityByName[name]?.let { list.add(Pair(ph, it.id)) }
        for (c in cat.cities) {
            val aliases = when (c.name) {
                "תל אביב-יפו" -> listOf("תל אביב", "תא", "תל אביב יפו", "יפו")
                "באר שבע" -> listOf("בש", "באר שבא")
                "רמת גן" -> listOf("רג")
                "כפר סבא" -> listOf("כס")
                "מודיעין-מכבים-רעות" -> listOf("מודיעין", "מודיעין מכבים רעות")
                "ראשון לציון" -> listOf("ראשלצ")
                "הרצליה" -> listOf("הרצלייה")
                "נהריה" -> listOf("נהרייה")
                else -> emptyList()
            }
            for (alias in aliases + listOf(c.name.replace("קריית", "קרית"), c.name.replace("קרית", "קריית")))
                list.add(Pair(Text.tokens(Text.normalize(alias)), c.id))
        }
        cityPhrases = list.distinct().filter { it.first.isNotEmpty() }.sortedByDescending { it.first.size }
    }

    private fun matchPhrase(toks: List<String>, i: Int, ph: List<String>): Boolean {
        for (k in ph.indices) {
            val t = toks[i + k]
            if (t == ph[k] || (k == 0 && t == "ב" + ph[k])) continue
            if (k == 0 && Text.hasHebrew(t) && ph[k] in Text.stripPrefixes(t)) continue
            return false
        }
        return true
    }

    private fun directKeys(raw: String): Set<String> = hashSetOf(raw, Text.stemKey(raw))

    private fun strippedKeys(raw: String): Set<String> {
        val s = HashSet<String>()
        for (f in Text.stripPrefixes(raw)) { s.add(f); s.add(Text.stemKey(f)) }
        return s
    }

    private fun addAlt(list: MutableList<Alt>, a: Alt) {
        for (i in list.indices) {
            val b = list[i]
            if (b.kind == a.kind && b.fts == a.fts && b.catId == a.catId && b.sub == a.sub) {
                if (a.w > b.w) list[i] = a
                return
            }
        }
        list.add(a)
    }

    /** FTS alternatives of one query token */
    private fun tokenAlts(raw: String, isLast: Boolean, out: MutableList<Alt>) {
        if (Text.hasHebrew(raw)) {
            val s = Text.stemRaw(raw)
            val k = Text.skeleton(s)
            addAlt(out, Alt(Alt.FTS, s, 0, null, 6))
            if (isLast && s.length >= 2) addAlt(out, Alt(Alt.FTS, "$s*", 0, null, 4))
            if (isLast && raw.length >= 5 && (raw.last() == 'ו' || raw.last() == 'י')) addAlt(out, Alt(Alt.FTS, raw.dropLast(1) + "*", 0, null, 3))
            if (k != s) addAlt(out, Alt(Alt.FTS, "q$k", 0, null, 3))
            for (f in Text.stripPrefixes(raw)) {
                val fs = Text.stemRaw(f)
                addAlt(out, Alt(Alt.FTS, fs, 0, null, 4))
                val fk = Text.skeleton(fs)
                if (fk != fs) addAlt(out, Alt(Alt.FTS, "q$fk", 0, null, 2))
                if (isLast && fs.length >= 3) addAlt(out, Alt(Alt.FTS, "$fs*", 0, null, 3))
            }
        } else {
            addAlt(out, Alt(Alt.FTS, raw, 0, null, 6))
            if (isLast && raw.length >= 2) addAlt(out, Alt(Alt.FTS, "$raw*", 0, null, 4))
        }
    }

    /** does some category concept appear in the query, leaving token [skip] out? */
    private fun namesCategory(toks: List<String>, skip: Int): Boolean {
        val keys = toks.indices.filter { it != skip }.map { directKeys(toks[it]) + strippedKeys(toks[it]) }
        return th.concepts.any { c -> c.cats.isNotEmpty() && c.trigKeys.any { ph -> ph.all { k -> keys.any { k in it } } } }
    }

    /** tokens that were written as an abbreviation: ת"א, ב"ש */
    private fun abbreviations(query: String, toks: List<String>): BooleanArray {
        val marked = HashSet<String>()
        for (w in query.split(Regex("\\s+"))) {
            val inner = w.trim { !it.isLetterOrDigit() }
            if (inner.any { it in MARKS }) Text.tokens(Text.normalize(inner)).singleOrNull()?.let { marked.add(it) }
        }
        return BooleanArray(toks.size) { toks[it].length <= 5 && toks[it] in marked }
    }

    fun analyze(query: String, allowCity: Boolean = true, allowPhone: Boolean = true): Analysis {
        if (allowPhone && Phones.looksLikePhone(query)) return Analysis(emptyList(), 0, false, Phones.canonical(query), emptyList(), emptyList())
        val toks = Text.tokens(Text.normalize(query))
        val n = toks.size
        val used = BooleanArray(n)
        var cityId = 0
        var near = false
        var area = false
        for (j in 0 until n) if (!used[j] && (toks[j] in th.near || toks[j] in AREA)) {
            if (toks[j] in AREA) area = true else near = true
            used[j] = true
            if (j + 1 < n && toks[j + 1] in AFTER_NEAR) { used[j + 1] = true; near = true }
        }
        val abbr = abbreviations(query, toks)
        var soft = false
        // Prefer the longest place phrase, then an explicit location or trailing city.
        var best = 0
        var start = 0
        var length = 0
        if (allowCity) for (i in toks.indices) for ((ph, id) in cityPhrases) {
            if (i + ph.size > n || !matchPhrase(toks, i, ph) || (i until i + ph.size).any { used[it] }) continue
            val explicit = toks[i] == "ב" + ph[0]
            val last = (i + ph.size until n).all { used[it] }
            val city = cat.cityById[id]!!
            if (city.tier > 2 && ph.size == 1 && !explicit) {
                if (toks[i] != ph[0]) continue
                if (!last && !abbr[i] && !(city.cnt >= LEADING_CITY_MIN && ph[0] !in ambiguous && namesCategory(toks, i))) continue
                if (ph[0] in ambiguous && !abbr[i] && (n == 1 || ph[0] in th.stop)) continue
            }
            val score = ph.size * 10 + (if (explicit) 4 else 0) + (if (last) 2 else 0)
            if (score > best) { cityId = id; best = score; start = i; length = ph.size; soft = !explicit && !(abbr[i] && ph.size == 1) }
        }
        for (k in start until start + length) used[k] = true
        if (area && cityId == 0) near = true          // "מסעדות באזור" = around me, "באזור ירושלים" = in Jerusalem
        val phrase = toks.indices.filter { !used[it] }.map { toks[it] }
        val stopMark = BooleanArray(n)
        for (j in 0 until n) if (!used[j] && (toks[j] in th.stop || (toks[j].length == 1 && !Text.isDigits(toks[j])))) stopMark[j] = true
        var active = (0 until n).filter { !used[it] && !stopMark[it] }
        if (active.isEmpty()) active = (0 until n).filter { !used[it] && toks[it].length > 1 && !(toks[it] in th.stop && n > 1 && (cityId != 0 || near)) }
        if (active.size > 6) active = active.take(6)
        val lastActive = if (active.isEmpty()) -1 else active.last()

        // concepts: every trigger phrase whose keys are all present (any order); biggest / most specific first
        class Cand(val c: Concept, val idx: IntArray, val size: Int, val direct: Int)
        val direct = HashMap<Int, Set<String>>()
        val stripped = HashMap<Int, Set<String>>()
        for (j in active) { direct[j] = directKeys(toks[j]); stripped[j] = strippedKeys(toks[j]) }
        val cands = ArrayList<Cand>()
        for (c in th.concepts) for (ph in c.trigKeys) {
            val picked = IntArray(ph.size)
            val taken = HashSet<Int>()
            var ok = true
            var dir = 0
            for ((pi, key) in ph.withIndex()) {
                var found = -1
                for (j in active) if (j !in taken && direct[j]!!.contains(key)) { found = j; dir++; break }
                if (found < 0) for (j in active) if (j !in taken && stripped[j]!!.contains(key)) { found = j; break }
                if (found < 0) { ok = false; break }
                picked[pi] = found
                taken.add(found)
            }
            if (ok) cands.add(Cand(c, picked, ph.size, dir))
        }
        cands.sortWith(compareBy<Cand>({ -it.size }, { -it.direct }, { if (it.c.subs.isNotEmpty()) 0 else 1 }, { it.c.order }))
        val owner = IntArray(n) { -1 }
        val chosen = ArrayList<Concept>()
        val chosenIdx = ArrayList<MutableList<Int>>()
        for (cd in cands) {
            if (cd.idx.any { owner[it] >= 0 }) continue
            var slot = chosen.indexOf(cd.c)
            if (slot < 0) { chosen.add(cd.c); chosenIdx.add(ArrayList()); slot = chosen.size - 1 }
            for (j in cd.idx) { owner[j] = slot; chosenIdx[slot].add(j) }
        }

        val groups = ArrayList<QGroup>()
        val emitted = HashSet<Int>()
        val catNames = ArrayList<String>()
        for (j in active.sorted()) {
            val o = owner[j]
            if (o >= 0) {
                if (!emitted.add(o)) continue
                val c = chosen[o]
                val idxs = chosenIdx[o].sorted()
                val alts = ArrayList<Alt>()
                val qt = ArrayList<QTok>()
                for (x in idxs) {
                    // a token that is only part of a multi-word trigger ("בית" in "בית קפה") must not drive retrieval by itself
                    val specific = c.trigKeys.any { it.size == 1 && (it[0] in direct[x]!! || it[0] in stripped[x]!!) }
                    val tmp = ArrayList<Alt>()
                    tokenAlts(toks[x], x == lastActive, tmp)
                    for (a in tmp) addAlt(alts, if (specific) a else Alt(a.kind, a.fts, a.catId, a.sub, 1))
                    qt.add(QTok(toks[x], true, specific))
                }
                for (w in c.expWords.take(12)) {
                    val key = Text.stemKey(w)
                    addAlt(alts, Alt(Alt.FTS, key, 0, null, 3))
                    qt.add(QTok(w, false, false))
                }
                val catIds = HashSet<Int>()
                for (cn in c.cats) cat.catByName[cn]?.let {
                    catIds.add(it.id)
                    addAlt(alts, Alt(Alt.CAT, null, it.id, null, 8))
                    if (cn !in catNames) catNames.add(cn)
                }
                val subs = HashSet<String>()
                for (sn in c.subs) {
                    subs.add(sn)
                    for (cn in c.cats) cat.catByName[cn]?.let { addAlt(alts, Alt(Alt.SUB, null, it.id, sn, 9)) }
                }
                groups.add(QGroup(qt, alts, catIds, subs, c.sug ?: idxs.joinToString(" ") { toks[it] }))
            } else {
                val alts = ArrayList<Alt>()
                tokenAlts(toks[j], j == lastActive, alts)
                groups.add(QGroup(listOf(QTok(toks[j], true)), alts, emptySet(), emptySet(), toks[j]))
            }
        }
        // bit assignment (<= 60 alternatives so the SQL bit-mask fits a 64-bit integer)
        var total = groups.sumOf { it.alts.size }
        while (total > 60) {
            val g = groups.maxByOrNull { it.alts.size }!!
            g.alts.removeAt(g.alts.size - 1)
            total--
        }
        var b = 0
        for (g in groups) for (a in g.alts) a.bit = b++
        return Analysis(groups, cityId, near, null, toks, catNames, soft, phrase)
    }
}
