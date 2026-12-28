import il.nekudot.core.*
import java.io.File

fun main(args: Array<String>) {
 val db = BridgeSql(args[0])
 try {
  val k = Kashrut.parse(File("app/assets/kashrut.tsv").readText())
  val e = Engine(db, Engine.loadCatalog(db), Thesaurus.parse(File(args[1]).readText()), k)
  val now = Kashrut.day()
  println("day=" + now)
  check(k.records.size >= 603)
  val all = e.poisByUids(k.records.keys.toList())
  check(k.records.all { (i,r) -> k.get(all.getValue(i)) == r })
  val dated = k.records.values.first { it.until.isNotEmpty() }
  check(dated.matches(KosherFilter(dated=true),dated.until))
  check(!dated.matches(KosherFilter(dated=true),"2029-01-01"))
  check(!dated.matches(KosherFilter(dated=true),"2020-01-01"))
  check(k.records.values.none { it.until.isEmpty() && it.matches(KosherFilter(dated=true),now) })
  for (f in listOf(KosherFilter(dated=true),KosherFilter(level="מהדרין"),KosherFilter(type="חלבי"),KosherFilter(body="בד״ץ בית יוסף"),KosherFilter(type="בשרי",level="רגיל"),KosherFilter(source="שירת הים"))) {
   val expected = k.records.values.filter { it.matches(f,now) }.map { it.uid }.toSet()
   val filters=Filters(kosher=f)
   check(e.count(filters,null)==expected.size)
   check(e.browse(filters,null,Sort.RELEVANCE,0,700).map { it.poi.uid }.toSet()==expected)
   check(e.suggest("פיצה",filters).all { e.poi(it.poiId)!!.uid in expected })
   check(e.search("פיצה",filters,null,Sort.RELEVANCE).hits.all { it.poi.uid in expected })
   println(f.summary()+" "+expected.size)
  }
  for (q in listOf("פיצה מהדרין","מסעדה בשרית","מהדרין","בד״ץ בית יוסף","בד״ץ לא ידוע")) {
   val hits=e.search(q,Filters(),null,Sort.RELEVANCE).hits
   println(q+" "+hits.size)
   if(q=="מסעדה בשרית") check(hits.all { it.poi.catId==14 })
   if(q=="פיצה מהדרין") check(hits.all { it.poi.catId==15 })
   if(q=="בד״ץ בית יוסף") check(hits.size==9)
   check(hits.all { k.get(it.poi)?.matches(k.interpret(q,KosherFilter()).second,now)==true })
   if(q=="בד״ץ לא ידוע") check(hits.isEmpty()) else if(now=="2026-12-17") check(hits.isNotEmpty())
  }
  val entries = k.records.values.flatMap { it.entries() }
  check(entries.all { it.source.isBlank() == it.url.isBlank() })
  check(k.sources.none { it.isBlank() })
  check(entries.filter { it.until.isBlank() }.none { it.matches(KosherFilter(dated=true), now) })
  for ((query, raw) in listOf("בד״ץ יורה דעה" to "יורה דעה", "בד״ץ העדה החרדית" to "עדה חרדית", "בד״ץ בית יוסף" to "בית יוסף")) {
   val expectedIds = File("app/assets/kashrut.tsv").readLines().map { it.split('\t') }
       .filter { raw in it[7].replace("העדה החרדית","עדה חרדית") }.map { it[1].toLong() }.toSet()
   val foundIds = e.search(query,Filters(),null,Sort.RELEVANCE).hits.map { it.poi.uid }
   println(query + " expected " + expectedIds.size + " got " + foundIds.size)
   check(foundIds.size == expectedIds.size && foundIds.toSet() == expectedIds)
  }
  println("Kashrut checks passed")
 } finally { db.close() }
}
