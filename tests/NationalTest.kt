import il.nekudot.core.*
import java.io.File

fun main(args: Array<String>) {
    val db = BridgeSql(args[0])
    try {
        val catalog = Engine.loadCatalog(db)
        val th = Thesaurus.parse(File(args[1]).readText())
        val engine = Engine(db, catalog, th)
        val analyzer = Analyzer(catalog, th)
        check(catalog.cities.count { it.tier <= 2 } == 20)
        check(catalog.cities.size > 100)
        val cases = mapOf("מסעדות בתל אביב" to "תל אביב-יפו", "חנויות בחיפה" to "חיפה",
            "מסעדות באילת" to "אילת", "מאפיות בבאר שבע" to "באר שבע",
            "פיצה בראשלצ" to "ראשון לציון", "מסעדות בירושלים" to "ירושלים",
            "בתי קפה ברמת גן" to "רמת גן", "מוסך במודיעין" to "מודיעין-מכבים-רעות")
        for ((q, city) in cases) {
            val result = engine.search(q, Filters(), null, Sort.RELEVANCE)
            println("$q -> ${result.interpretation.cityName}, ${result.hits.size}")
            check(result.interpretation.cityName == city && result.hits.isNotEmpty())
            check(result.hits.all { it.poi.cityId == catalog.cityByName[city]!!.id })
        }
        for (q in listOf("נשר", "מגדל ביטוח", "אזור תעשייה", "שקד", "בית מרקחת"))
            check(analyzer.analyze(q).cityId == 0) { q }
        check(analyzer.analyze("מוסך בנשר").cityId == catalog.cityByName["נשר"]!!.id)
        check(analyzer.analyze("מאפייה במודיעין עילית").cityId == catalog.cityByName["מודיעין עילית"]!!.id)
        println("National checks passed")
    } finally {
        db.close()
    }
}