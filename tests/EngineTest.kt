import il.nekudot.core.*
import java.io.*

fun main(args: Array<String>) {
    val db = BridgeSql(args[0])
    val th = Thesaurus.parse(File(args[1]).readText())
    val cat = Engine.loadCatalog(db)
    val eng = Engine(db, cat, th)
    println("catalog: ${cat.cats.size} categories, ${cat.cities.size} cities, ${th.concepts.size} concepts")
    val bb = cat.cityByName["בני ברק"]!!
    val loc = LatLng(bb.lat, bb.lng)
    fun show(q: String, f: Filters = Filters(), l: LatLng? = null, sort: Sort = Sort.RELEVANCE, n: Int = 6) {
        val r = eng.search(q, f, l, sort)
        println("\n▶ [$q] ${r.hits.size} hits${if (r.limited) "+" else ""} ${r.ms}ms city=${r.interpretation.cityName} cats=${r.interpretation.catNames} fuzzy=${r.interpretation.fuzzy} near=${r.interpretation.nearMe} phone=${r.interpretation.phone}")
        for (h in r.hits.take(n)) {
            val p = h.poi
            println("   %6.1f  %-34s | %-18s | %-12s | %s%s".format(h.score, p.name.take(34), cat.catById[p.catId]?.name?.take(18), cat.cityById[p.cityId]?.name, p.sub ?: "", if (h.distM >= 0) "  ${Geo.formatDistance(h.distM)}" else ""))
        }
    }
    for (q in args.drop(2)) {
        if (q.startsWith("near:")) show(q.substring(5), Filters(), loc, Sort.RELEVANCE)
        else if (q.startsWith("dist:")) show(q.substring(5), Filters(), loc, Sort.DISTANCE)
        else show(q)
    }
    println("\nSQL statements issued: ${db.queries}")
    db.close()
}
