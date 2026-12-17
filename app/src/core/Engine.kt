package il.nekudot.core

import java.util.Locale

/** Local search engine: FTS4 retrieval over groups of alternatives, then re-ranking in Kotlin. No network, no server. */
class Engine(private val db: SqlSource, val catalog: Catalog, val th: Thesaurus, val kashrut: Kashrut = Kashrut()) {
    private val analyzer = Analyzer(catalog, th)

    companion object {
        const val POI_COLS = "p.id,p.name,p.alt,p.cat_id,p.grp_id,p.sub,p.addr,p.city_id,p.lat,p.lng,p.phone1,p.web,p.hours,p.src,p.q,p.flags,p.uid"

        fun loadCatalog(db: SqlSource): Catalog {
            val cats = db.query("SELECT id,name,parent_id,icon,ord,cnt FROM category ORDER BY id", emptyArray()).map {
                Category(it[0]!!.toInt(), it[1]!!, it[2]!!.toInt(), it[3]!!, it[4]!!.toInt(), it[5]!!.toInt())
            }
            val cities = db.query("SELECT id,name,region,cnt,lat,lng,tier FROM city ORDER BY id", emptyArray()).map {
                City(it[0]!!.toInt(), it[1]!!, it[2], it[3]!!.toInt(), it[4]?.toDouble() ?: 0.0, it[5]?.toDouble() ?: 0.0, it[6]?.toInt() ?: 2)
            }
            return Catalog(cats, cities)
        }

        fun parsePoi(r: Array<String?>) = Poi(
            r[0]!!.toInt(), r[1]!!, r[2], r[3]!!.toInt(), r[4]!!.toInt(), r[5], r[6], r[7]!!.toInt(),
            r[8]!!.toDouble(), r[9]!!.toDouble(), r[10], r[11], r[12], r[13], r[14]?.toDouble() ?: 0.0, r[15]?.toInt() ?: 0, r[16]?.toLong() ?: 0L
        )

        private fun num(d: Double) = String.format(Locale.ROOT, "%.7f", d)
    }

    private class Cand(val id: Int, val c: Int, val ws: Int, val mask: Long)

    // ------------------------------------------------------------------------------------------------ SQL pieces
    private fun whereFilters(f: Filters, loc: LatLng?, args: MutableList<String>): String {
        val sb = StringBuilder()
        if (f.cityId != 0) sb.append(" AND p.city_id = ").append(f.cityId)
        if (f.catId != 0) sb.append(" AND p.cat_id = ").append(f.catId)
        if (f.grpId != 0) sb.append(" AND p.grp_id = ").append(f.grpId)
        if (f.sub != null) { sb.append(" AND p.sub = ?"); args.add(f.sub) }
        if (f.region != null) { sb.append(" AND p.city_id IN (SELECT id FROM city WHERE region = ?)"); args.add(f.region) }
        sb.append(kashrut.condition(f.kosher))
        if (f.hasPhone) sb.append(" AND p.phone1 IS NOT NULL")
        if (f.radiusKm > 0 && loc != null) {
            val b = Geo.box(loc.lat, loc.lng, f.radiusKm)
            sb.append(" AND p.lat BETWEEN ").append(num(b[0])).append(" AND ").append(num(b[1]))
            sb.append(" AND p.lng BETWEEN ").append(num(b[2])).append(" AND ").append(num(b[3]))
        }
        return sb.toString()
    }

    private fun dist2(loc: LatLng): String {
        val cosv = String.format(Locale.ROOT, "%.8f", Math.cos(Math.toRadians(loc.lat)))
        val la = num(loc.lat)
        val lo = num(loc.lng)
        return "((p.lat - $la)*(p.lat - $la) + ((p.lng - $lo)*$cosv)*((p.lng - $lo)*$cosv))"
    }

    private fun retrieve(groups: List<QGroup>, f: Filters, loc: LatLng?, sort: Sort, limit: Int): List<Cand> {
        val args = ArrayList<String>()
        val sb = StringBuilder("SELECT f.d, COUNT(DISTINCT f.g), SUM(f.w), SUM(f.b) FROM (")
        var first = true
        for ((gi, g) in groups.withIndex()) for (a in g.alts) {
            if (!first) sb.append(" UNION ALL ")
            first = false
            val b = 1L shl a.bit
            when (a.kind) {
                Alt.FTS -> { sb.append("SELECT docid AS d, $gi AS g, ${a.w} AS w, $b AS b FROM fts WHERE fts MATCH ?"); args.add(Text.ftsKey(a.fts!!)) }
                Alt.CAT -> sb.append("SELECT id AS d, $gi AS g, ${a.w} AS w, $b AS b FROM poi WHERE cat_id = ${a.catId}")
                else -> { sb.append("SELECT id AS d, $gi AS g, ${a.w} AS w, $b AS b FROM poi WHERE cat_id = ${a.catId} AND sub = ?"); args.add(a.sub!!) }
            }
        }
        if (first) return emptyList()
        sb.append(") f JOIN poi p ON p.id = f.d WHERE 1=1").append(whereFilters(f, loc, args))
        sb.append(" GROUP BY f.d ORDER BY COUNT(DISTINCT f.g) DESC, ")
        if (sort == Sort.DISTANCE && loc != null) sb.append("(MAX(f.w) >= 5) DESC, ").append(dist2(loc)).append(" ASC") else sb.append("SUM(f.w) DESC, f.d ASC")
        sb.append(" LIMIT ").append(limit)
        return db.query(sb.toString(), args.toTypedArray()).map { Cand(it[0]!!.toInt(), it[1]!!.toInt(), it[2]!!.toInt(), it[3]!!.toLong()) }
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

    private fun rank(cands: List<Cand>, pois: Map<Int, Poi>, groups: List<QGroup>, loc: LatLng?, sort: Sort): List<Hit> {
        val gq = groups.map { g -> g.tokens.map { qi(it) } }
        val queryNorm = groups.joinToString(" ") { it.tokens.first().raw }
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
                for (q in gq[gi]) {
                    var qb = 0.0
                    if (name != null) { val st = strength(q, name); qb = 10.0 * st; if (st >= 0.6 && (q.strong || inCat)) nameHits++ }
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
                if (best > 0) matched++
                total += best
            }
            val gc = groups.size
            if (gc > 0) total += if (matched == gc) 6.0 else -4.0 * (gc - matched)
            val nn = Text.normalize(p.name)
            if (queryNorm.length >= 2) {
                if (nn == queryNorm) total += 14.0
                else if (nn.startsWith(queryNorm)) total += 6.0
                else if (queryNorm.length >= 3 && nn.contains(queryNorm)) total += 3.0
            }
            total += 3.0 * p.q
            val d = if (loc != null) Geo.distanceM(loc.lat, loc.lng, p.lat, p.lng) else -1.0
            if (d >= 0 && sort == Sort.RELEVANCE) total += 3.0 / (1.0 + d / 1000.0)
            rows.add(Row(Hit(p, total, d), matched))
        }
        val cmp: Comparator<Row> = when {
            sort == Sort.DISTANCE && loc != null -> compareBy<Row>({ -it.matched }, { it.hit.distM }, { it.hit.poi.id })
            sort == Sort.NAME -> compareBy<Row>({ -it.matched }, { it.hit.poi.name }, { it.hit.poi.id })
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
        val marks = gs.joinToString(",") { "?" }
        val rows = db.query("SELECT v.term, v.df, COUNT(*) AS c FROM vgram g JOIN vocab v ON v.id = g.vid WHERE g.g IN ($marks) GROUP BY g.vid ORDER BY c DESC LIMIT 40", gs.toTypedArray())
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
    fun search(query: String, f: Filters, loc: LatLng?, sort: Sort, limit: Int = 300): SearchResult {
        val t0 = System.nanoTime()
        val (cleanQuery, requested) = kashrut.interpret(query, f.kosher)
        val an = analyzer.analyze(cleanQuery)
        val cityId = if (an.cityId != 0) an.cityId else f.cityId
        // Broad concept expansion must not turn a restaurant request into a grocery list.
        val mealCategory = if (requested.active && f.catId == 0) when (cleanQuery.substringBefore(' ')) {
            "מסעדות" -> 14
            "פיצה", "פיצות", "פיצריה", "פיצריות" -> 15
            "מאפיה", "מאפייה", "מאפיות" -> 17
            else -> 0
        } else f.catId
        val ff = f.copy(catId = mealCategory, kosher = requested, cityId = cityId, region = if (an.cityId != 0) null else f.region)
        val nearMe = an.nearMe && loc != null
        val effSort = if (nearMe && sort == Sort.RELEVANCE) Sort.DISTANCE else sort
        fun interp(fuzzy: Boolean) = Interpretation(cityId, catalog.cityById[cityId]?.name, an.catNames, nearMe, an.phone, fuzzy, an.tokens)
        fun ms() = (System.nanoTime() - t0) / 1_000_000
        if (an.phone != null) {
            val hits = phoneSearch(an.phone, ff, loc)
            return SearchResult(hits, false, interp(false), ms())
        }
        if (an.groups.isEmpty()) {
            val hits = browse(ff, loc, if (effSort == Sort.RELEVANCE) Sort.RELEVANCE else effSort, 0, limit)
            return SearchResult(hits, hits.size >= limit, interp(false), ms())
        }
        var cands = retrieve(an.groups, ff, loc, effSort, limit)
        var fuzzy = false
        if (an.groups.any { g -> g.tokens.any { it.fuzzyOk } }) {
            var bits = 0L
            for (c in cands) bits = bits or c.mask
            var added = false
            for (g in an.groups) {
                val matched = g.alts.any { (bits shr it.bit) and 1L == 1L }
                if (matched) continue
                var nextBit = an.groups.sumOf { it.alts.size }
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
            if (added) { cands = retrieve(an.groups, ff, loc, effSort, limit); fuzzy = true }
        }
        val pois = hydrate(cands.map { it.id })
        var hits = rank(cands, pois, an.groups, loc, effSort)
        if (ff.radiusKm > 0 && loc != null) hits = hits.filter { it.distM < 0 || it.distM <= ff.radiusKm * 1000.0 }
        return SearchResult(hits, cands.size >= limit, interp(fuzzy), ms())
    }

    fun browse(f: Filters, loc: LatLng?, sort: Sort, offset: Int, limit: Int): List<Hit> {
        val args = ArrayList<String>()
        val sb = StringBuilder("SELECT $POI_COLS FROM poi p WHERE 1=1").append(whereFilters(f, loc, args))
        sb.append(" ORDER BY ")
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
        val sql = StringBuilder("SELECT poi_id, 0 AS r FROM phone WHERE num = ? UNION ALL SELECT poi_id, 1 FROM phone WHERE num >= ? AND num < ?")
        val args = arrayListOf(digits, digits, Phones.upperBound(digits))
        if (digits.length >= 5) {
            val rev = digits.reversed()
            sql.append(" UNION ALL SELECT poi_id, 2 FROM phone WHERE rev >= ? AND rev < ?")
            args.add(rev); args.add(Phones.upperBound(rev))
        }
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
            if (f.kosher.active && kashrut.get(p)?.matches(f.kosher, Kashrut.day()) != true) continue
            if (f.cityId != 0 && p.cityId != f.cityId) continue
            if (f.catId != 0 && p.catId != f.catId) continue
            if (f.grpId != 0 && p.grpId != f.grpId) continue
            if (f.region != null && catalog.cityById[p.cityId]?.region != f.region) continue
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

    fun suggest(text: String, f: Filters, limit: Int = 9, loc: LatLng? = null): List<Suggestion> {
        if (kashrut.interpret(text, f.kosher).second != f.kosher) return emptyList()
        val norm = Text.normalize(text)
        if (norm.isEmpty()) return emptyList()
        val toks = Text.tokens(norm)
        val last = toks.lastOrNull() ?: return emptyList()
        val out = ArrayList<Suggestion>()
        val seen = HashSet<String>()
        fun addSug(txt: String, kind: Int) { if (f.isEmpty && seen.add(Text.normalize(txt))) out.add(Suggestion(txt, kind, 0, null)) }
        for (r in db.query("SELECT text, kind, w FROM suggest WHERE norm >= ? AND norm < ? ORDER BY w DESC LIMIT 5", arrayOf(norm, norm + "\uffff")))
            addSug(r[0]!!, r[1]!!.toInt())
        if (last.length >= 2) for (r in db.query("SELECT text, kind, w FROM suggest WHERE norm LIKE ? ORDER BY w DESC LIMIT 5", arrayOf("% $last%")))
            addSug(r[0]!!, r[1]!!.toInt())
        val head = out.take(5)
        out.clear(); out.addAll(head)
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
                    out.add(Suggestion(r[1]!!, 0, r[0]!!.toInt(), listOfNotNull(r[2] ?: cat, city).joinToString(" · ")))
                }
            }
        }
        return out.take(limit)
    }

    fun poi(id: Int): Poi? = hydrate(listOf(id))[id]
    fun poisByIds(ids: List<Int>): Map<Int, Poi> = hydrate(ids)

    fun poisByUids(uids: List<Long>): Map<Long, Poi> {
        if (uids.isEmpty()) return emptyMap()
        val out = HashMap<Long, Poi>()
        for (chunk in uids.chunked(300)) {
            for (r in db.query("SELECT $POI_COLS FROM poi p WHERE p.uid IN (${chunk.joinToString(",")})", emptyArray())) {
                val p = parsePoi(r)
                out[p.uid] = p
            }
        }
        return out
    }

    fun phones(poiId: Int): List<PhoneRow> =
        db.query("SELECT disp, num, kind FROM phone WHERE poi_id = $poiId ORDER BY ord", emptyArray()).map { PhoneRow(it[0]!!, it[1]!!, it[2]!!.toInt()) }

    fun categoryCounts(cityId: Int): Map<Int, Int> {
        val sql = if (cityId == 0) "SELECT cat_id, COUNT(*) FROM poi GROUP BY cat_id" else "SELECT cat_id, COUNT(*) FROM poi WHERE city_id = $cityId GROUP BY cat_id"
        return db.query(sql, emptyArray()).associate { it[0]!!.toInt() to it[1]!!.toInt() }
    }

    fun subCategories(catId: Int, cityId: Int): List<Pair<String, Int>> {
        val sql = "SELECT sub, COUNT(*) c FROM poi WHERE cat_id = $catId AND sub IS NOT NULL" + (if (cityId != 0) " AND city_id = $cityId" else "") + " GROUP BY sub ORDER BY c DESC LIMIT 30"
        return db.query(sql, emptyArray()).map { Pair(it[0]!!, it[1]!!.toInt()) }
    }

    fun meta(key: String): String? = db.query("SELECT value FROM meta WHERE key = ?", arrayOf(key)).firstOrNull()?.get(0)
}
