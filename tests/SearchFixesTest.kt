import il.nekudot.core.*
import java.io.File

/** Searches that used to go wrong in 1.1.5. */
fun main(args: Array<String>) {
    val db = BridgeSql(args[0])
    var bad = 0
    try {
        val cat = Engine.loadCatalog(db)
        val e = Engine(db, cat, Thesaurus.parse(File(args[1]).readText()), Kashrut.parse(File("app/assets/kashrut.tsv").readText()))
        val bb = cat.cityByName["בני ברק"]!!
        val here = LatLng(bb.lat, bb.lng)
        fun city(p: Poi) = cat.cityById[p.cityId]!!.name
        fun cn(p: Poi) = cat.catById[p.catId]!!.name
        fun find(q: String, loc: LatLng? = null, f: Filters = Filters()) = e.search(q, f, loc, Sort.RELEVANCE)
        fun ok(name: String, pass: Boolean, r: SearchResult? = null) {
            println((if (pass) "  ok   " else "  FAIL ") + name)
            if (!pass) { bad++; r?.hits?.take(6)?.forEach { println("        %.1f %s | %s | %s | %.0f".format(it.score, it.poi.name, cn(it.poi), city(it.poi), it.distM)) } }
        }
        for (q in listOf("מסעדות באזור", "מסעדות באזור שלי", "מסעדות קרובות", "מסעדות קרובות אלי", "מסעדות קרוב אליי", "מסעדות לידי")) {
            val r = find(q, here); ok("$q -> near me", r.interpretation.nearMe && r.interpretation.cityName == null && r.hits.size > 20 && r.hits.take(10).all { it.distM < 3000 }, r)
        }
        find("פיצה קרוב אלי", here).let { r -> ok("פיצה קרוב אלי", r.hits.take(5).all { cn(it.poi) == "פיצריות" && it.distM < 5000 }, r) }
        ok("near me without a position is reported", find("מסעדות באזור").interpretation.needsLocation)
        find("מסעדות באזור ירושלים").let { r -> ok("מסעדות באזור ירושלים", r.hits.isNotEmpty() && r.hits.all { city(it.poi) == "ירושלים" }, r) }
        find("מסעדות אזור").let { r -> ok("מסעדות אזור is still the town", r.interpretation.cityName == "אזור", r) }
        for ((q, c) in listOf("חיפה מוסך" to "חיפה", "חולון מסעדות" to "חולון", "ת\"א פיצה" to "תל אביב-יפו", "פיצה בב\"ש" to "באר שבע", "פיצה ב\"ש" to "באר שבע", "ב״ש פיצה" to "באר שבע", "מוסך ר\"ג" to "רמת גן", "חיפה בית מרקחת" to "חיפה"))
            find(q).let { r -> ok("$q -> $c", r.interpretation.cityName == c && r.hits.size > 3 && r.hits.take(20).all { city(it.poi) == c }, r) }
        find("אלעד כהן").let { r -> ok("אלעד כהן", r.hits.isNotEmpty() && r.hits.first().poi.name.contains("אלעד"), r) }
        find("אלעד כהן עורך דין").let { r -> ok("אלעד כהן עורך דין", r.hits.take(1).any { "אלעד" in it.poi.name && cn(it.poi) == "עורכי דין" }, r) }
        find("בית כנסת עמנואל").let { r -> ok("בית כנסת עמנואל", r.hits.take(1).any { "עמנואל" in it.poi.name && cn(it.poi) == "בתי כנסת" }, r) }
        find("תחנת דלק יעד").let { r -> ok("תחנת דלק יעד", r.hits.take(1).any { "יעד" in it.poi.name }, r) }
        find("גן ילדים ניצן").let { r -> ok("גן ילדים ניצן", r.hits.take(3).any { it.poi.name == "גן ילדים ניצן" }, r) }
        for (q in listOf("770", "365")) find(q).let { r -> ok(q, r.hits.size > 3 && r.hits.take(3).all { q in it.poi.name }, r) }
        ok("a local number that starts with 972", Phones.canonical("9723000") == "9723000" && Phones.canonical("972-3-9723000") == "039723000" && Phones.canonical("+97239723000") == "039723000")
        find("מסעדא").let { r -> ok("מסעדא", r.hits.take(5).all { cn(it.poi) == "מסעדות" }, r) }
        find("סעיד חלבי").let { r -> ok("סעיד חלבי", r.hits.first().poi.name == "סעיד חלבי", r) }
        find("מכון כשרות").let { r -> ok("מכון כשרות is not a food filter", r.hits.isNotEmpty() && e.kosherOf("מכון כשרות", Filters()).second == KosherFilter(), r) }
        for (q in listOf("פיצה כשרה בני ברק", "סושי עמנואל", "מסעדה כשרה בני ברק")) find(q).let { r ->
            val c = r.interpretation.cityName
            ok("$q does not leave the city", c != null && r.hits.all { h -> city(h.poi) == c }, r)
        }
        ok("פיצה כשרה בני ברק stays a kosher filter", e.kosherOf("פיצה כשרה בני ברק", Filters()).second.active && find("פיצה כשרה בני ברק").hits.all { h -> e.kashrut.get(h.poi) != null })
        for ((q, w) in listOf("קופת חולים מאוחדת" to "מאוחדת", "קופת חולים מאוחדת ירושלים" to "מאוחדת", "קופת חולים מכבי בית שמש" to "מכבי"))
            find(q).let { r -> ok(q, r.hits.take(3).all { w in it.poi.name }, r) }
        find("מסעדות", here).let { r -> ok("מסעדות with a position prefers close ones", r.hits.take(5).all { it.distM < 4000 }, r) }
        find("בית מרקחת", here).let { r -> ok("בית מרקחת with a position prefers close ones", r.hits.take(5).all { it.distM < 4000 }, r) }
        find("אנגל").let { r -> ok("אנגל is not אנגלית", r.hits.take(5).none { "אנגלית" in it.poi.name }, r) }
        find("קפה קפה").let { r -> ok("קפה קפה", r.hits.take(5).all { it.poi.name.startsWith("קפה קפה") }, r) }
        find("זול טוב ירושלים").let { r -> ok("זול טוב ירושלים", r.hits.first().poi.name.startsWith("זול טוב"), r) }
        find("פיצא בני ברק").let { r -> ok("פיצא", r.hits.take(5).all { cn(it.poi) == "פיצריות" }, r) }
        find("מקווה נשים בית שמש").let { r -> ok("מקווה נשים בית שמש", "מקו" in r.hits.first().poi.name, r) }
        find("נעליים לילדים בירושלים").let { r -> ok("נעליים לילדים", r.hits.take(4).all { cn(it.poi) == "נעליים ותיקים" }, r) }
        e.suggest("פיצה בני", Filters()).let { s -> ok("suggest: פיצה בני", s.any { it.text == "פיצה בבני ברק" }) }
        // an ended certificate stays visible, says what it was, and never comes before one in force
        val some = e.kashrut.records.values.first { it.until.isNotEmpty() && it.body.isNotEmpty() || it.until.isNotEmpty() && it.level.isNotEmpty() }
        val old = Kashrut(e.kashrut.records + (some.uid to some.copy(until = "2026-12-18", checked = "2026-12-01", supplement = null)))
        val x = Engine(db, cat, e.th, old)
        val note = old.records.getValue(some.uid).note("2026-12-28")
        ok("ended certificate note: $note", "פג התוקף בתאריך 18.12.2026" in note && (some.level.isEmpty() || some.level in note) && (some.body.isEmpty() || some.body in note))
        ok("strict date filter leaves it out", x.browse(Filters(kosher = KosherFilter(dated = true)), null, Sort.RELEVANCE, 0, 700).none { it.poi.uid == some.uid })
        val all = x.search("כשר", Filters(), null, Sort.RELEVANCE, 700).hits
        val day = Kashrut.day()
        val firstEnded = all.indexOfFirst { old.get(it.poi)!!.expired(day) }
        ok("typed kosher search keeps it, last", all.any { it.poi.uid == some.uid } && all.drop(firstEnded).all { old.get(it.poi)!!.expired(day) })
        println(if (bad == 0) "Search fixes passed" else "$bad search checks failed")
    } finally { db.close() }
    if (bad > 0) kotlin.system.exitProcess(1)
}
