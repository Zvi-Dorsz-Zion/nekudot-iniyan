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
        val salons = Filters(catId = 93)
        check(catalog.categoriesOf(3).sumOf { it.cnt } == engine.count(Filters(grpId = 3), null))
        check(engine.count(salons, null) == catalog.catById[93]!!.cnt)
        for (term in listOf("יהודה", "מספרת")) {
            val options = engine.suggest(term, salons)
            check(options.all { engine.poi(it.poiId)?.catId == 93 })
            if (term == "מספרת") check(options.isNotEmpty())
            check(engine.search(term, salons, null, Sort.RELEVANCE).hits.all { it.poi.catId == 93 })
        }
        for (term in listOf("מקום לתקן טלפון","מקום לתקן פלאפון","מקום לתקון פלאפון")) {
            val hits = engine.search(term, Filters(), null, Sort.RELEVANCE).hits
            println(term + " -> " + hits.take(3).map { catalog.catById[it.poi.catId]?.name })
            check(hits.take(3).any { catalog.catById[it.poi.catId]?.name?.contains("סלולר") == true })
        }
        val pizza = engine.search("פיצה בבני ברק", Filters(), null, Sort.RELEVANCE).hits.first().poi
        check(engine.poisByUids(listOf(pizza.uid))[pizza.uid]?.id == pizza.id)
        println("National checks passed")
    } finally {
        db.close()
    }
}