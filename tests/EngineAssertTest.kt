import il.nekudot.core.*
import java.io.File

var failures = 0
var checks = 0
fun check(name: String, ok: Boolean, detail: () -> String = { "" }) {
    checks++
    if (ok) println("  ok   $name") else { failures++; println("  FAIL $name  ${detail()}") }
}

fun main(args: Array<String>) {
    val db = BridgeSql(args[0])
    val th = Thesaurus.parse(File(args[1]).readText())
    val cat = Engine.loadCatalog(db)
    val eng = Engine(db, cat, th)
    fun cn(p: Poi) = cat.catById[p.catId]!!.name
    fun top(q: String, n: Int = 10, f: Filters = Filters(), loc: LatLng? = null, sort: Sort = Sort.RELEVANCE) = eng.search(q, f, loc, sort).hits.take(n).map { it.poi }
    val bb = cat.cityByName["בני ברק"]!!
    println("-- natural language")
    var h = top("אני צריך מקום לקנות בו לחם")
    check("bread -> bakeries/supermarkets", h.count { cn(it) in setOf("מאפיות ולחם", "סופרמרקטים ומכולות") } >= 9) { h.joinToString { it.name + "/" + cn(it) } }
    h = top("חנות בגדים לגברים", 5)
    check("men's clothing -> sub-category ביגוד גברים", h.count { it.sub == "ביגוד גברים" } >= 4) { h.joinToString { it.name + "/" + it.sub } }
    h = top("מקום לתקן טלפון", 6)
    check("fix a phone -> סלולר ותיקונים", h.count { cn(it) == "סלולר ותיקונים" } >= 5) { h.joinToString { it.name + "/" + cn(it) } }
    h = top("מספרה", 6)
    check("מספרה is not confused with ספרים", h.count { cn(it) == "מספרות וסלוני יופי" } >= 5) { h.joinToString { it.name + "/" + cn(it) } }
    h = top("רופא ילדים בית שמש", 5)
    check("pediatrician in Beit Shemesh stays in Beit Shemesh", h.all { catCity(cat, it) == "בית שמש" }) { h.joinToString { it.name } }
    println("-- typos / partial words")
    h = top("מסעדא", 6); check("typo מסעדא", h.count { cn(it) == "מסעדות" } >= 5) { h.joinToString { it.name + "/" + cn(it) } }
    h = top("פיצריא בבני ברק", 5); check("typo + city", h.isNotEmpty() && h.all { it.cityId == bb.id } && h.count { cn(it) == "פיצריות" } >= 4) { h.joinToString { it.name + "/" + cn(it) } }
    h = top("עורך דיין", 6); check("typo עורך דיין", h.count { cn(it) == "עורכי דין" } >= 5) { h.joinToString { it.name + "/" + cn(it) } }
    h = top("קייטרניג", 6); check("typo קייטרניג", h.any { cn(it) == "קייטרינג ואוכל מוכן" }) { h.joinToString { it.name + "/" + cn(it) } }
    h = top("בית כנס בני ברק", 8); check("partial word + city", h.all { it.cityId == bb.id && cn(it) == "בתי כנסת" }) { h.joinToString { it.name + "/" + cn(it) } }
    h = top("פיצ", 6); check("prefix פיצ", h.count { cn(it) == "פיצריות" } >= 5) { h.joinToString { it.name + "/" + cn(it) } }
    println("-- phone numbers in any format")
    val rows = db.query("SELECT p.id, ph.num, ph.num FROM phone ph JOIN poi p ON p.id = ph.k / 64 WHERE ph.kind = 2 AND ph.k % 64 = 0 AND (SELECT COUNT(*) FROM phone x WHERE x.num = ph.num) < 10 ORDER BY p.id LIMIT 40 OFFSET 1000", emptyArray())
    var okPhone = 0
    for (r in rows) {
        val id = r[0]!!.toInt(); val num = r[1]!!; val disp = r[2]!!
        val variants = listOf(disp, num, "+972" + num.substring(1), "972-" + num.substring(1), num.substring(2))
        val good = variants.all { v -> val res = eng.search(v, Filters(), null, Sort.RELEVANCE).hits; res.isNotEmpty() && res.any { it.poi.id == id } && res.size < 25 }
        if (good) okPhone++
    }
    check("40 random landlines found in 5 formats each", okPhone == rows.size) { "$okPhone/${rows.size}" }
    println("-- filters, sorting, location")
    val loc = LatLng(bb.lat, bb.lng)
    val d = eng.search("מסעדות", Filters(), loc, Sort.DISTANCE).hits.take(30).map { it.distM }
    check("distance sort is ascending", d.zipWithNext().all { it.first <= it.second + 1e-6 }) { d.take(8).toString() }
    val r = eng.search("מסעדות", Filters(cityId = bb.id), null, Sort.RELEVANCE)
    check("city filter", r.hits.isNotEmpty() && r.hits.all { it.poi.cityId == bb.id })
    val r2 = eng.search("מסעדות בבני ברק", Filters(), null, Sort.RELEVANCE)
    check("city detected in text", r2.interpretation.cityId == bb.id && r2.hits.all { it.poi.cityId == bb.id })
    val r3 = eng.search("", Filters(cityId = bb.id, catId = cat.catByName["בתי כנסת"]!!.id), null, Sort.RELEVANCE)
    check("empty query + filters = browse", r3.hits.size > 20 && r3.hits.all { cn(it.poi) == "בתי כנסת" })
    val reg = eng.search("מסעדות", Filters(region = "ירושלים והסביבה"), null, Sort.RELEVANCE)
    check("region filter (text search)", reg.hits.isNotEmpty() && reg.hits.all { cat.cityById[it.poi.cityId]?.region == "ירושלים והסביבה" })
    val regB = eng.browse(Filters(region = "צפון"), null, Sort.RELEVANCE, 0, 100)
    check("region filter (browse)", regB.isNotEmpty() && regB.all { cat.cityById[it.poi.cityId]?.region == "צפון" })
    val cityWins = eng.search("מסעדות בבני ברק", Filters(region = "דרום"), null, Sort.RELEVANCE)
    check("city in text overrides region filter", cityWins.hits.isNotEmpty() && cityWins.hits.all { it.poi.cityId == bb.id })
    val near = eng.browse(Filters(radiusKm = 1.0), loc, Sort.DISTANCE, 0, 50)
    check("radius 1km around Bnei Brak centre", near.isNotEmpty() && near.all { it.distM <= 1000.0 }) { near.size.toString() }
    check("count()", eng.count(Filters(cityId = bb.id), null) > 1000)
    println("-- autocomplete")
    val s = eng.suggest("פיצ", Filters())
    check("suggest פיצ -> pizza", s.any { it.text.contains("פיצ") }) { s.joinToString { it.text } }
    val s2 = eng.suggest("בני", Filters())
    check("suggest בני -> city", s2.any { it.kind == 2 && it.text == "בני ברק" }) { s2.joinToString { it.text } }
    val s3 = eng.suggest("בית כנ", Filters())
    check("suggest בית כנ -> category", s3.any { it.text == "בתי כנסת" }) { s3.joinToString { it.text } }
    println("-- hostile input never throws")
    for (q in listOf("", "   ", "'''", "%%%", "ab*cd", "\"", "NEAR", "OR AND NOT", "(((", "a".repeat(400), "א".repeat(60), "ירושלים ".repeat(30), "\u0000\u0001", "😀😀", "1234567890123456", "* *", "- -", "q", "qא", "^", "n:", "docid")) {
        try { eng.search(q, Filters(), loc, Sort.RELEVANCE); eng.suggest(q, Filters()); checks++ } catch (e: Throwable) { failures++; println("  FAIL hostile [$q]: $e") }
    }
    println("\n$checks checks, $failures failures")
    db.close()
    System.exit(if (failures == 0) 0 else 1)
}

fun catCity(cat: Catalog, p: Poi) = cat.cityById[p.cityId]!!.name
