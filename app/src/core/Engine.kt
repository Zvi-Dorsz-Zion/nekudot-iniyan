package il.nekudot.core

import java.util.Locale

/** Local search engine: FTS4 retrieval over groups of alternatives, then re-ranking in Kotlin. No network, no server. */
class Engine(private val db: SqlSource, val catalog: Catalog, val th: Thesaurus, val kashrut: Kashrut = Kashrut()) {
    private val analyzer = Analyzer(catalog, th)

    companion object {
        const val POI_COLS = "p.id,p.name,p.alt,p.cat_id,p.grp_id,p.sub,p.addr,p.city_id,p.lat,p.lng,(SELECT ifnull(h.disp,h.num) FROM phone h WHERE h.k=p.id*64),p.web,p.hours,p.src,p.q,p.flags,p.uid"

        fun loadCatalog(db: SqlSource): Catalog {
            val cats = db.query("SELECT id,name,parent_id,icon,ord,cnt FROM category ORDER BY id", emptyArray()).map {
                Category(it[0]!!.toInt(), it[1]!!, it[2]!!.toInt(), it[3]!!, it[4]!!.toInt(), it[5]!!.toInt())
            }
            val cities = db.query("SELECT id,name,region,cnt,lat,lng,tier FROM city ORDER BY id", emptyArray()).map {
                City(it[0]!!.toInt(), it[1]!!, it[2], it[3]!!.toInt(), it[4]?.toDouble() ?: 0.0, it[5]?.toDouble() ?: 0.0, it[6]?.toInt() ?: 2)
            }
            fun names(table: String) = db.query("SELECT id,name FROM $table", emptyArray()).associate { it[0]!!.toInt() to it[1]!! }
            return Catalog(cats, cities, names("sub"), names("src"))
        }

        /** coordinates are stored as integers, 1e-6 degree */
        private fun e6(d: Double): Long = Math.round(d * 1e6)
        private const val NEARBY_KM = 15.0
        private fun shown(stored: String) = if (Text.isDigits(stored)) Phones.display(stored) else stored
    }

    private fun parsePoi(r: Array<String?>) = Poi(
        r[0]!!.toInt(), r[1]!!, r[2], r[3]!!.toInt(), r[4]!!.toInt(), r[5]?.let { catalog.subs[it.toInt()] }, r[6], r[7]!!.toInt(),
        r[8]!!.toLong() / 1e6, r[9]!!.toLong() / 1e6, r[10]?.let { shown(it) }, r[11], r[12], r[13]?.let { catalog.sources[it.toInt()] },
        r[14]!!.toInt() / 1000.0, r[15]?.toInt() ?: 0, r[16]?.toLong() ?: 0L
    )

    private class Cand(val id: Int, val c: Int, val ws: Int, val mask: Long)

    // ------------------------------------------------------------------------------------------------ SQL pieces
    private fun whereFilters(f: Filters, loc: LatLng?, args: MutableList<String>): String {
        val sb = StringBuilder()
        if (f.cityId != 0) sb.append(" AND p.city_id = ").append(f.cityId)
        if (f.catId != 0) sb.append(" AND p.cat_id = ").append(f.catId)
        if (f.grpId != 0) sb.append(" AND p.grp_id = ").append(f.grpId)
        if (f.sub != null) sb.append(" AND p.sub = ").append(catalog.subIds[f.sub] ?: -1)
        if (f.region != null) { sb.append(" AND p.city_id IN (SELECT id FROM city WHERE region = ?)"); args.add(f.region) }
        sb.append(kashrut.condition(f.kosher))
        if (f.hasPhone) sb.append(" AND (p.flags & 2) <> 0")
        if (f.radiusKm > 0 && loc != null) {
            val b = Geo.box(loc.lat, loc.lng, f.radiusKm)
            sb.append(" AND p.lat BETWEEN ").append(e6(b[0])).append(" AND ").append(e6(b[1]))
            sb.append(" AND p.lng BETWEEN ").append(e6(b[2])).append(" AND ").append(e6(b[3]))
        }
        return sb.toString()
    }

    private fun dist2(loc: LatLng): String {
        val cosv = String.format(Locale.ROOT, "%.8f", Math.cos(Math.toRadians(loc.lat)))
        val la = e6(loc.lat)
        val lo = e6(loc.lng)
        return "((p.lat - $la)*(p.lat - $la) + ((p.lng - $lo)*$cosv)*((p.lng - $lo)*$cosv))"
    }

    /**
     * Every alternative contributes rows (doc, weight, bit). They are summed per document first; the poi table is touched only
     * for filters and distances, and the number of matched groups comes from the bit mask. This is what keeps wide queries fast.
     */
    private fun retrieve(groups: List<QGroup>, f: Filters, loc: LatLng?, sort: Sort, limit: Int): List<Cand> {
        val args = ArrayList<String>()
        val rows = StringBuilder()
        for (g in groups) for (a in g.alts) {
            if (rows.isNotEmpty()) rows.append(" UNION ALL ")
            val b = 1L shl a.bit
            when (a.kind) {
                Alt.FTS -> { rows.append("SELECT docid AS d, ${a.w} AS w, $b AS b FROM fts WHERE fts MATCH ?"); args.add(Text.ftsKey(a.fts!!)) }
                Alt.CAT -> rows.append("SELECT id AS d, ${a.w} AS w, $b AS b FROM poi WHERE cat_id = ${a.catId}")
                else -> rows.append("SELECT id AS d, ${a.w} AS w, $b AS b FROM poi WHERE cat_id = ${a.catId} AND sub = ${catalog.subIds[a.sub] ?: -1}")
            }
        }
        if (rows.isEmpty()) return emptyList()
        val byDistance = sort == Sort.DISTANCE && loc != null
        val where = whereFilters(f, loc, args)
        val matched = groups.filter { it.alts.isNotEmpty() }.joinToString("+") { g -> "((t.s & ${g.alts.fold(0L) { m, a -> m or (1L shl a.bit) }}) <> 0)" }
        val sb = StringBuilder("SELECT t.d, ").append(matched).append(" AS k, t.w, t.s FROM (SELECT f.d AS d, SUM(f.w) AS w, SUM(f.b) AS s, MAX(f.w) AS m FROM (")
            .append(rows).append(") f")
        if (where.isNotEmpty()) sb.append(" WHERE f.d IN (SELECT p.id FROM poi p WHERE 1=1").append(where).append(")")
        sb.append(" GROUP BY f.d) t")
        if (byDistance) sb.append(" JOIN poi p ON p.id = t.d")
        sb.append(" ORDER BY k DESC, ")
        if (byDistance) sb.append("(t.m >= 5) DESC, ").append(dist2(loc!!)).append(" ASC") else sb.append("t.w DESC, t.d ASC")
        sb.append(" LIMIT ").append(limit)
        return db.query(sb.toString(), args.toTypedArray()).map { Cand(it[0]!!.toInt(), it[1]!!.toInt(), it[2]!!.toInt(), it[3]!!.toLong()) }
    }

    /** businesses whose own name contains the words of [phrase] in this order, whatever the concepts say */
    private fun byName(phrase: List<String>, f: Filters, loc: LatLng?): List<Poi> {
        if (phrase.isEmpty() || phrase.size > 12) return emptyList()
        val args = arrayListOf(Text.ftsKey(phrase.map { Text.stemKey(it) }.distinct().joinToString(" ") { "n:$it" }))
        val where = whereFilters(f, loc, args)
        val sql = "SELECT docid FROM fts WHERE fts MATCH ?" + (if (where.isEmpty()) "" else " AND docid IN (SELECT p.id FROM poi p WHERE 1=1$where)") + " LIMIT 300"
        val wanted = " " + phrase.joinToString(" ") + " "
        val ids = db.query(sql, args.toTypedArray()).map { it[0]!!.toInt() }
        val pois = hydrate(ids)
        return ids.mapNotNull { pois[it] }.filter { (" " + Text.normalize(it.name) + " ").contains(wanted) || (" " + Text.normalize(it.alt) + " ").contains(wanted) }
    }

    private fun hydrate(ids: List<Int>): Map<Int, Poi> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<Int, Poi>()
        for (chunk in ids.chunked(300)) {
            for (r in db.query("SELECT $POI_COLS FROM poi p WHERE p.id IN (${chunk.joinToString(",")})", emptyArray())) {
                val p = parsePoi(r)
                out[p.id] = p
            }
        }
        return out
    }

    // ------------------------------------------------------------------------------------------------ ranking
    private class Field(val toks: Array<String>, val stems: Array<String>, val skels: Array<String>)

    private fun field(text: String?): Field? {
        if (text.isNullOrEmpty()) return null
        val t = Text.tokens(Text.normalize(text))
        if (t.isEmpty()) return null
        val toks = t.toTypedArray()
        val stems = Array(toks.size) { Text.stemKey(toks[it]) }
        val skels = Array(toks.size) { if (Text.hasHebrew(stems[it])) Text.skeleton(stems[it]) else stems[it] }
        return Field(toks, stems, skels)
    }

    private class QI(val raw: String, val stem: String, val skel: String, val stripped: List<String>, val strippedStems: List<String>, val fuzzyOk: Boolean, val strong: Boolean)

    private fun qi(t: QTok): QI {
        val stem = Text.stemKey(t.raw)
        val st = if (Text.hasHebrew(t.raw)) Text.stripPrefixes(t.raw) else emptyList()
        return QI(t.raw, stem, if (Text.hasHebrew(stem)) Text.skeleton(stem) else stem, st, st.map { Text.stemKey(it) }, t.fuzzyOk, t.strong)
    }

    private fun strength(q: QI, f: Field): Double {
        var best = 0.0
        for (i in f.toks.indices) {
            val t = f.toks[i]
            val ts = f.stems[i]
            var s = 0.0
            if (t == q.raw) s = 1.0
            else if (ts == q.stem) s = 0.92
            else if (q.stripped.isNotEmpty() && (t in q.stripped || ts in q.strippedStems)) s = 0.88
            else if (q.raw.length >= 3 && t.startsWith(q.raw)) s = 0.75
            else if (q.stem.length >= 3 && ts.startsWith(q.stem)) s = 0.72
            else if (q.skel.length >= 2 && Text.hasHebrew(q.raw) && f.skels[i] == q.skel) s = 0.62
            else if (q.raw.length >= 4 && t.contains(q.raw)) s = 0.42
            else if (q.fuzzyOk && q.stem.length >= 4 && Math.abs(ts.length - q.stem.length) <= 2) {
                val d = Fuzzy.distance(q.stem, ts)
                if (d <= Fuzzy.maxDistance(q.stem.length)) s = 0.5 - 0.12 * d
            }
            if (s > best) best = s
            if (best >= 1.0) break
        }
        return best
    }

    private fun rank(cands: List<Cand>, pois: Map<Int, Poi>, groups: List<QGroup>, loc: LatLng?, sort: Sort,
                     phrases: List<String>, expired: Set<Long>): List<Hit> {
        val gq = groups.map { g -> g.tokens.map { qi(it) } }
        val wholePhrases = phrases.filter { it.length >= 2 }.distinct()
        val onlyCategories = groups.isNotEmpty() && groups.all { it.catIds.isNotEmpty() }
        class Row(val hit: Hit, val matched: Int)
        val rows = ArrayList<Row>(cands.size)
        for (c in cands) {
            val p = pois[c.id] ?: continue
            val name = field(p.name)
            val alt = field(p.alt)
            val cat = field(catalog.catById[p.catId]?.name)
            val sub = field(p.sub)
            val addr = field(p.addr)
            var total = 0.0
            var matched = 0
            for ((gi, g) in groups.withIndex()) {
                val inCat = g.catIds.isEmpty() || p.catId in g.catIds
                var best = 0.0
                var nameHits = 0
                var typed = 0.0
                for (q in gq[gi]) {
                    var qb = 0.0
                    if (name != null) { val st = strength(q, name); qb = 10.0 * st; if (st >= 0.6 && (q.strong || inCat)) nameHits++; if (st >= 0.6 && q.fuzzyOk) typed += if (q.strong) 8.0 * st else 1.5 * st }
                    if (alt != null) qb = Math.max(qb, 6.0 * strength(q, alt))
                    if (cat != null) qb = Math.max(qb, 7.0 * strength(q, cat))
                    if (sub != null) qb = Math.max(qb, 7.0 * strength(q, sub))
                    if (addr != null) qb = Math.max(qb, 3.0 * strength(q, addr))
                    if (!inCat) qb *= if (q.strong) 0.75 else 0.45   // outside the concept's categories a text match counts less than a category match
                    if (qb > best) best = qb
                }
                if (best > 0 && nameHits > 1) best += Math.min(4.5, 1.5 * (nameHits - 1))
                if (g.catIds.isNotEmpty() && inCat) best = Math.max(best, 9.0)
                if (p.sub != null && p.sub in g.subs && inCat) best += 6.0
                // "קופת חולים מאוחדת": words the user typed outrank words that only came from the concept
                if (g.catIds.isNotEmpty() && g.tokens.count { it.fuzzyOk } > 1) best += typed
                // a stray word in the address does not turn a kindergarten into a shoe shop
                if (g.catIds.isNotEmpty() && !inCat && best < 7.0) best = 0.0
                if (best > 0) matched++
                total += best
            }
            val gc = groups.size
            if (gc > 0) total += if (matched == gc) 6.0 else -4.0 * (gc - matched)
            val d = if (loc != null) Geo.distanceM(loc.lat, loc.lng, p.lat, p.lng) else -1.0
            val nn = Text.normalize(p.name)
            var whole = 0.0
            for (ph in wholePhrases) {
                if (nn == ph) whole = Math.max(whole, 14.0)
                else if (nn.startsWith(ph)) whole = Math.max(whole, 6.0)
                else if (ph.length >= 3 && nn.contains(ph)) whole = Math.max(whole, 3.0)
            }
            // with a position, a nearby pharmacy beats a far one that happens to be called just "בית מרקחת"
            total += if (d >= 0 && onlyCategories) Math.min(whole, 6.0) else whole
            if (p.uid in expired) total -= 100.0
            total += 3.0 * p.q
            if (d >= 0 && sort == Sort.RELEVANCE) total += (if (onlyCategories) 14.0 else 5.0) / (1.0 + d / 3000.0)
            rows.add(Row(Hit(p, total, d), matched))
        }
        val cmp: Comparator<Row> = when {
            sort == Sort.DISTANCE && loc != null -> compareBy<Row>({ it.hit.poi.uid in expired }, { -it.matched }, { it.hit.distM }, { it.hit.poi.id })
            sort == Sort.NAME -> compareBy<Row>({ it.hit.poi.uid in expired }, { -it.matched }, { it.hit.poi.name }, { it.hit.poi.id })
            else -> compareBy<Row>({ -it.hit.score }, { it.hit.poi.id })
        }
        rows.sortWith(cmp)
        return rows.map { it.hit }
    }

    // ------------------------------------------------------------------------------------------------ fuzzy repair
    /** vocabulary keys close to a mistyped token (trigram shortlist from SQLite, weighted edit distance in Kotlin) */
    private fun repair(token: String): List<String> {
        val s = Text.stemKey(token)
        if (s.length < 3) return emptyList()
        val gs = Fuzzy.grams(s).toList()
        val shared = HashMap<Int, Int>()
        for (r in db.query("SELECT hex(v) FROM vgram WHERE g IN (${gs.joinToString(",") { "?" }})", gs.toTypedArray())) {
            val hex = r[0]!!
            var id = 0
            var delta = 0
            var shift = 0
            for (i in 0 until hex.length / 2) {
                val byte = (Character.digit(hex[2 * i], 16) shl 4) or Character.digit(hex[2 * i + 1], 16)
                delta = delta or ((byte and 127) shl shift)
                if (byte and 128 != 0) { shift += 7; continue }
                id += delta
                delta = 0
                shift = 0
                shared[id] = (shared[id] ?: 0) + 1
            }
        }
        val near = shared.entries.sortedWith(compareBy({ -it.value }, { it.key })).take(40).map { it.key }
        if (near.isEmpty()) return emptyList()
        val rows = db.query("SELECT term, df FROM vocab WHERE id IN (${near.joinToString(",")})", emptyArray())
        val sk = Text.skeleton(s)
        class R(val term: String, val d: Double, val df: Int)
        val out = ArrayList<R>()
        for (r in rows) {
            val term = r[0] ?: continue
            if (term == s) continue
            var d = Fuzzy.distance(s, term)
            if (Text.hasHebrew(term)) d = Math.min(d, Fuzzy.distance(sk, Text.skeleton(term)) + 0.25)
            if (d <= Fuzzy.maxDistance(s.length)) out.add(R(term, d, r[1]?.toInt() ?: 1))
        }
        out.sortWith(compareBy<R>({ it.d }, { -it.df }))
        return out.take(3).map { it.term }
    }

    // ------------------------------------------------------------------------------------------------ public API
    /** kosher words are a filter when the query is about food ("פיצה מהדרין"), and plain words otherwise ("מכון כשרות", "סעיד חלבי") */
    fun kosherOf(query: String, f: Filters): Pair<String, KosherFilter> {
        val read = kashrut.interpret(query, f.kosher)
        if (read.second == f.kosher || read.second.body != f.kosher.body) return read
        if (f.grpId == Kashrut.FOOD || isFood(f.catId)) return read
        val an = analyzer.analyze(read.first)
        val food = an.phone == null && (an.groups.isEmpty() || an.groups.any { g -> g.catIds.any { isFood(it) } })
        return if (food) read else Pair(query, f.kosher)
    }

    private fun isFood(catId: Int) = catalog.catById[catId]?.parentId == Kashrut.FOOD

    private class Found(val hits: List<Hit>, val limited: Boolean, val complete: Boolean, val fuzzy: Boolean)

    fun search(query: String, f: Filters, loc: LatLng?, sort: Sort, limit: Int = 300): SearchResult {
        val t0 = System.nanoTime()
        val (cleanQuery, requested) = kosherOf(query, f)
        val an = analyzer.analyze(cleanQuery)
        // Broad concept expansion must not turn a restaurant request into a grocery list.
        val mealCategory = if (requested.active && f.catId == 0) when (cleanQuery.substringBefore(' ')) {
            "מסעדות" -> 14
            "פיצה", "פיצות", "פיצריה", "פיצריות" -> 15
            "מאפיה", "מאפייה", "מאפיות" -> 17
            else -> 0
        } else f.catId
        val anywhere = f.copy(catId = mealCategory, kosher = requested)
        fun inCity(id: Int) = if (id == 0) anywhere else anywhere.copy(cityId = id, region = null)
        fun result(hits: List<Hit>, limited: Boolean, a: Analysis, city: Int, fuzzy: Boolean): SearchResult {
            val cityId = if (city != 0) city else f.cityId
            return SearchResult(hits, limited, Interpretation(cityId, catalog.cityById[cityId]?.name, a.catNames, a.nearMe && loc != null, a.phone, fuzzy,
                a.tokens, a.nearMe && loc == null), (System.nanoTime() - t0) / 1_000_000)
        }
        if (an.phone != null) {
            val numbers = phoneSearch(an.phone, anywhere, loc)
            // "770", "365": a short number is usually part of a name
            if (numbers.isNotEmpty() && (an.phone.length > 5 || '*' in query || '+' in query)) return result(numbers, numbers.size >= 300, an, 0, false)
            val text = analyzer.analyze(cleanQuery, allowCity = false, allowPhone = false)
            val named = find(text, anywhere, loc, sort, limit).let { r -> r.hits.filter { h -> text.phrase.all { t -> t in Text.tokens(Text.normalize(h.poi.name)) } } }
            val seen = named.mapTo(HashSet()) { it.poi.id }
            return result(named + numbers.filter { it.poi.id !in seen }, false, an, 0, false)
        }
        val main = find(an, inCity(an.cityId), loc, sort, limit)
        if (!an.citySoft) return result(main.hits, main.limited, an, an.cityId, main.fuzzy)

        // The "city" may really be a name: "אלעד כהן", "בית כנסת עמנואל", "תחנת דלק יעד"
        val whole = analyzer.analyze(cleanQuery, allowCity = false)
        if (main.hits.isEmpty()) {
            // Only when the word is part of the name. Otherwise "nothing in Bnei Brak" would turn into results from elsewhere.
            val place = whole.phrase.toMutableList().also { rest -> an.phrase.forEach { rest.remove(it) } }
            val hits = find(whole, anywhere, loc, sort, limit).let { r -> if (r.complete) r.hits else emptyList() }.filter { h -> Text.tokens(Text.normalize(h.poi.name)).containsAll(place) }
            return if (hits.isEmpty()) result(main.hits, false, an, an.cityId, false) else result(hits, false, whole, 0, false)
        }
        if (an.phrase.isEmpty()) return result(main.hits, main.limited, an, an.cityId, main.fuzzy)
        val known = main.hits.mapTo(HashSet()) { it.poi.id }
        val named = byName(whole.phrase, anywhere, loc).filter { it.id !in known }
        if (named.isEmpty()) return result(main.hits, main.limited, an, an.cityId, main.fuzzy)
        val text = whole.phrase.joinToString(" ")
        val (exact, partial) = rank(named.map { Cand(it.id, 1, 0, 0L) }, named.associateBy { it.id }, whole.groups, loc, order(whole, loc, sort), listOf(text), kashrut.expiredIn(requested))
            .partition { Text.normalize(it.poi.name) == text }
        return result(exact + main.hits + partial, main.limited, an, an.cityId, main.fuzzy)
    }

    private fun order(an: Analysis, loc: LatLng?, sort: Sort) = if (an.nearMe && loc != null && sort == Sort.RELEVANCE) Sort.DISTANCE else sort

    private fun find(an: Analysis, ff: Filters, loc: LatLng?, sort: Sort, limit: Int, corrected: Boolean = false): Found {
        val effSort = order(an, loc, sort)
        val expired = kashrut.expiredIn(ff.kosher)
        val phrase = an.phrase.joinToString(" ")
        val named = byName(an.phrase, ff, loc)
        if (an.groups.isEmpty()) {
            // only filler words, a city or "near me". Filler words can still be a name: "זול טוב"
            val first = rank(named.map { Cand(it.id, 1, 0, 0L) }, named.associateBy { it.id }, emptyList(), loc, effSort, listOf(phrase), expired)
            val known = first.mapTo(HashSet()) { it.poi.id }
            val rest = browse(ff, loc, effSort, 0, limit)
            return Found(first + rest.filter { it.poi.id !in known }, rest.size >= limit, true, false)
        }
        var cands = retrieve(an.groups, ff, loc, effSort, limit)
        var fuzzy = false
        if (!corrected) {
            // a word that exists nowhere and is one step away from a known concept: "מסעדא" is searched as "מסעדה"
            val seen = cands.fold(0L) { m, c -> m or c.mask }
            val fixed = HashMap<String, String>()
            for (g in an.groups) if (g.catIds.isEmpty() && g.alts.none { (seen shr it.bit) and 1L == 1L })
                for (t in g.tokens) repair(t.raw).firstOrNull { key -> th.concepts.any { c -> c.cats.isNotEmpty() && listOf(key) in c.trigKeys } }?.let { fixed[t.raw] = it }
            if (fixed.isNotEmpty()) {
                val again = analyzer.analyze(an.phrase.joinToString(" ") { fixed[it] ?: it }, allowCity = false, allowPhone = false)
                val r = find(again, ff, loc, effSort, limit, corrected = true)
                if (r.hits.isNotEmpty()) return Found(r.hits, r.limited, r.complete, true)
            }
        }
        val complete = cands.any { it.c == an.groups.size }
        val weak = !complete || cands.size < 5
        if (an.groups.any { g -> g.tokens.any { it.fuzzyOk } }) {
            var bits = 0L
            for (c in cands) bits = bits or c.mask
            var added = false
            var nextBit = an.groups.sumOf { it.alts.size }
            for (g in an.groups) {
                val matched = g.alts.any { (bits shr it.bit) and 1L == 1L }
                if (matched && !(weak && g.catIds.isEmpty())) continue
                for (t in g.tokens) {
                    if (!t.fuzzyOk) continue
                    for (term in repair(t.raw)) {
                        if (nextBit >= 60) break
                        val a = Alt(Alt.FTS, term, 0, null, 2)
                        a.bit = nextBit++
                        g.alts.add(a)
                        added = true
                    }
                }
            }
            if (added) {
                val more = retrieve(an.groups, ff, loc, effSort, limit)
                fuzzy = more.size > cands.size || more.map { it.id } != cands.map { it.id }
                cands = more
            }
        }
        val limited = cands.size >= limit
        // the list is cut by text weight, so ask separately for what is close to the user
        if (loc != null && effSort == Sort.RELEVANCE && ff.cityId == 0 && ff.radiusKm == 0.0 && limited)
            cands = (cands + retrieve(an.groups, ff.copy(radiusKm = NEARBY_KM), loc, Sort.DISTANCE, limit)).distinctBy { it.id }
        val known = cands.mapTo(HashSet()) { it.id }
        cands = cands + named.filter { it.id !in known }.map { Cand(it.id, 0, 0, 0L) }
        val pois = hydrate(cands.map { it.id })
        val core = an.groups.flatMap { g -> g.tokens.filter { it.fuzzyOk }.map { it.raw } }.joinToString(" ")
        var hits = rank(cands, pois, an.groups, loc, effSort, listOf(phrase, core), expired)
        if (ff.radiusKm > 0 && loc != null) hits = hits.filter { it.distM < 0 || it.distM <= ff.radiusKm * 1000.0 }
        return Found(hits, limited, complete, fuzzy)
    }

    fun browse(f: Filters, loc: LatLng?, sort: Sort, offset: Int, limit: Int): List<Hit> {
        val args = ArrayList<String>()
        val sb = StringBuilder("SELECT $POI_COLS FROM poi p WHERE 1=1").append(whereFilters(f, loc, args))
        sb.append(" ORDER BY ")
        val expired = kashrut.expiredIn(f.kosher)
        if (expired.isNotEmpty()) sb.append("p.uid IN (").append(expired.joinToString(",")).append("), ")
        when {
            sort == Sort.DISTANCE && loc != null -> sb.append(dist2(loc)).append(" ASC, p.id")
            sort == Sort.NAME -> sb.append("p.name, p.id")
            else -> sb.append("p.id")
        }
        sb.append(" LIMIT ").append(limit).append(" OFFSET ").append(offset)
        var hits = db.query(sb.toString(), args.toTypedArray()).map {
            val p = parsePoi(it)
            Hit(p, p.q, if (loc != null) Geo.distanceM(loc.lat, loc.lng, p.lat, p.lng) else -1.0)
        }
        if (f.radiusKm > 0 && loc != null) hits = hits.filter { it.distM <= f.radiusKm * 1000.0 }
        return hits
    }

    fun count(f: Filters, loc: LatLng?): Int {
        val args = ArrayList<String>()
        val sql = "SELECT COUNT(*) FROM poi p WHERE 1=1" + whereFilters(f, loc, args)
        return db.query(sql, args.toTypedArray()).firstOrNull()?.get(0)?.toInt() ?: 0
    }

    private fun phoneSearch(digits: String, f: Filters, loc: LatLng?): List<Hit> {
        if (digits.length < 3) return emptyList()
        val args = ArrayList<String>()
        val filter = StringBuilder(whereFilters(f, loc, args)).let { if (it.isEmpty()) "" else " AND h.k/64 IN (SELECT p.id FROM poi p WHERE 1=1$it)" }
        val own = args.toList()
        args.add(0, digits); args.add(1, digits); args.add(2, Phones.upperBound(digits))
        val sql = StringBuilder("SELECT h.k/64, CASE WHEN h.num = ? THEN 0 ELSE 1 END FROM phone h WHERE h.num >= ? AND h.num < ?$filter")
        if (digits.length >= 5) { sql.append(" UNION ALL SELECT h.k/64, 2 FROM phone h WHERE h.num LIKE ?$filter"); args.add("%$digits"); args.addAll(own) }
        sql.append(" LIMIT 300")
        val best = LinkedHashMap<Int, Int>()
        for (r in db.query(sql.toString(), args.toTypedArray())) {
            val id = r[0]!!.toInt()
            val rk = r[1]!!.toInt()
            if (best[id] == null || best[id]!! > rk) best[id] = rk
        }
        val pois = hydrate(best.keys.toList())
        val out = ArrayList<Hit>()
        for ((id, rk) in best) {
            val p = pois[id] ?: continue
            out.add(Hit(p, 100.0 - rk * 10 + p.q, if (loc != null) Geo.distanceM(loc.lat, loc.lng, p.lat, p.lng) else -1.0))
        }
        out.sortWith(compareBy<Hit>({ -it.score }, { it.poi.id }))
        return out
    }

    private fun suggestKey(raw: String): String {
        if (!Text.hasHebrew(raw)) return raw
        if (raw.length >= 5 && (raw.last() == 'ו' || raw.last() == 'י')) return raw.dropLast(1)
        return Text.stemRaw(raw)
    }

    /** "פיצה בני" -> "פיצה בבני ברק" */
    private fun cityEndings(text: String, toks: List<String>): List<String> {
        val words = text.trim().split(Regex("\\s+"))
        if (words.size != toks.size) return emptyList()
        for (size in minOf(3, toks.size - 1) downTo 1) {
            val tail = toks.takeLast(size).joinToString(" ")
            if (tail.length < 2 || analyzer.analyze(words.dropLast(size).joinToString(" "), allowCity = false).catNames.isEmpty()) continue
            val found = catalog.cities.filter { c -> val n = Text.normalize(c.name); n.startsWith(tail) || (tail[0] == 'ב' && tail.length > 2 && n.startsWith(tail.substring(1))) }
            if (found.isNotEmpty()) return found.sortedByDescending { it.cnt }.take(3).map { words.dropLast(size).joinToString(" ") + " ב" + it.name }
        }
        return emptyList()
    }

    fun suggest(text: String, f: Filters, limit: Int = 9, loc: LatLng? = null): List<Suggestion> {
        if (kosherOf(text, f).second != f.kosher) return emptyList()
        val norm = Text.normalize(text)
        if (norm.isEmpty()) return emptyList()
        val toks = Text.tokens(norm)
        val last = toks.lastOrNull() ?: return emptyList()
        val out = ArrayList<Suggestion>()
        val seen = HashSet<String>()
        fun addSug(txt: String, kind: Int) { if (f.isEmpty && seen.add(Text.normalize(txt))) out.add(Suggestion(txt, kind, 0, null)) }
        for (r in db.query("SELECT text, kind, w FROM suggest WHERE norm >= ? AND norm < ? ORDER BY w DESC LIMIT 5", arrayOf(norm, norm + "\uffff")))
            addSug(r[0]!!, r[1]!!.toInt())
        val head = toks.dropLast(1).map { Text.skeleton(Text.stemKey(it)) }
        if (last.length >= 2) for (r in db.query("SELECT text, kind, norm FROM suggest WHERE norm LIKE ? ORDER BY w DESC LIMIT 20", arrayOf("% $last%"))) {
            if (out.size >= 5) break
            // the earlier words count too: "בית כנ" is "בתי כנסת", but "פיצה בני" is not "חומרי בניין"
            val words = Text.tokens(r[2]!!).map { Text.skeleton(Text.stemKey(it)) }
            if (head.all { h -> words.any { it.startsWith(h) } }) addSug(r[0]!!, r[1]!!.toInt())
        }
        if (toks.size > 1) cityEndings(text, toks).forEach { addSug(it, 3) }
        val top = out.take(5)
        out.clear(); out.addAll(top)
        if (last.length >= 2 || toks.size > 1) {
            val parts = ArrayList<String>()
            for ((i, t) in toks.withIndex()) {
                if (t in th.stop && toks.size > 1) continue
                val k = suggestKey(t)
                if (k.isEmpty()) continue
                parts.add(if (i == toks.size - 1) "n:$k*" else "n:$k")
            }
            if (parts.isNotEmpty()) {
                val args = arrayListOf(Text.ftsKey(parts.joinToString(" ")))
                val sql = "SELECT p.id, p.name, p.sub, p.cat_id, p.city_id FROM fts JOIN poi p ON p.id = fts.docid WHERE fts MATCH ?" +
                    whereFilters(f, loc, args) + " ORDER BY fts.docid LIMIT 5"
                for (r in db.query(sql, args.toTypedArray())) {
                    val cat = catalog.catById[r[3]!!.toInt()]?.name
                    val city = catalog.cityById[r[4]!!.toInt()]?.name
                    out.add(Suggestion(r[1]!!, 0, r[0]!!.toInt(), listOfNotNull(r[2]?.let { catalog.subs[it.toInt()] } ?: cat, city).joinToString(" · ")))
                }
            }
        }
        return out.take(limit)
    }

    fun poi(id: Int): Poi? = hydrate(listOf(id))[id]
    fun poisByIds(ids: List<Int>): Map<Int, Poi> = hydrate(ids)

    /** ids of businesses that were merged into another one -> the uid that replaced them */
    fun aliases(uids: Collection<Long>): Map<Long, Long> {
        val out = HashMap<Long, Long>()
        for (chunk in uids.chunked(300))
            for (r in db.query("SELECT old, uid FROM alias WHERE old IN (${chunk.joinToString(",")})", emptyArray())) out[r[0]!!.toLong()] = r[1]!!.toLong()
        return out
    }

    fun poisByUids(uids: List<Long>): Map<Long, Poi> {
        if (uids.isEmpty()) return emptyMap()
        val moved = aliases(uids)
        val out = HashMap<Long, Poi>()
        for (chunk in uids.map { moved[it] ?: it }.distinct().chunked(300)) {
            for (r in db.query("SELECT $POI_COLS FROM poi p WHERE p.uid IN (${chunk.joinToString(",")})", emptyArray())) {
                val p = parsePoi(r)
                out[p.uid] = p
            }
        }
        for ((old, new) in moved) out[new]?.let { out[old] = it }
        return out
    }

    fun phones(poiId: Int): List<PhoneRow> =
        db.query("SELECT ifnull(disp, num), num, kind FROM phone WHERE k BETWEEN ${poiId * 64L} AND ${poiId * 64L + 63} ORDER BY k", emptyArray())
            .map { PhoneRow(shown(it[0]!!), it[1]!!, it[2]!!.toInt()) }

    fun categoryCounts(cityId: Int): Map<Int, Int> {
        val sql = if (cityId == 0) "SELECT cat_id, COUNT(*) FROM poi GROUP BY cat_id" else "SELECT cat_id, COUNT(*) FROM poi WHERE city_id = $cityId GROUP BY cat_id"
        return db.query(sql, emptyArray()).associate { it[0]!!.toInt() to it[1]!!.toInt() }
    }

    fun subCategories(catId: Int, cityId: Int): List<Pair<String, Int>> {
        val sql = "SELECT sub, COUNT(*) c FROM poi WHERE cat_id = $catId AND sub IS NOT NULL" + (if (cityId != 0) " AND city_id = $cityId" else "") + " GROUP BY sub ORDER BY c DESC LIMIT 30"
        return db.query(sql, emptyArray()).mapNotNull { r -> catalog.subs[r[0]!!.toInt()]?.let { Pair(it, r[1]!!.toInt()) } }
    }

    fun meta(key: String): String? = db.query("SELECT value FROM meta WHERE key = ?", arrayOf(key)).firstOrNull()?.get(0)
}
