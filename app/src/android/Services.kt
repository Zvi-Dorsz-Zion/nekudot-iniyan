package il.nekudot.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import il.nekudot.core.Catalog
import il.nekudot.core.Engine
import il.nekudot.core.LatLng
import il.nekudot.core.Phones
import il.nekudot.core.Poi
import il.nekudot.core.SqlSource
import il.nekudot.core.Thesaurus
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/** SqlSource over the read-only prepackaged SQLite database */
class AndroidSql(private val db: SQLiteDatabase) : SqlSource {
    override fun query(sql: String, args: Array<String>): List<Array<String?>> {
        val c = db.rawQuery(sql, if (args.isEmpty()) null else args)
        try {
            val n = c.columnCount
            val out = ArrayList<Array<String?>>()
            while (c.moveToNext()) {
                val row = arrayOfNulls<String>(n)
                for (i in 0 until n) row[i] = if (c.isNull(i)) null else c.getString(i)
                out.add(row)
            }
            return out
        } finally {
            c.close()
        }
    }
}

class Prefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    /** 0 = follow the system, 1 = light, 2 = dark */
    var themeMode: Int
        get() = sp.getInt("theme", 0)
        set(v) { sp.edit().putInt("theme", v).apply() }
    var cityId: Int
        get() = sp.getInt("city", 0)
        set(v) { sp.edit().putInt("city", v).apply() }
}

class FavRow(val uid: Long, val name: String, val city: String?, val cat: String?, val ts: Long)

/** favourites + history: a tiny local database that is separate from the (replaceable) data database */
class UserStore(ctx: Context) : SQLiteOpenHelper(ctx, "user.db", null, 1) {
    private val favSet = HashSet<Long>()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE fav(uid INTEGER PRIMARY KEY, ts INTEGER NOT NULL, name TEXT NOT NULL, city TEXT, cat TEXT)")
        db.execSQL("CREATE TABLE seen(uid INTEGER PRIMARY KEY, ts INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE search(q TEXT PRIMARY KEY, ts INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun load() {
        val c = readableDatabase.rawQuery("SELECT uid FROM fav", null)
        try {
            synchronized(favSet) { favSet.clear(); while (c.moveToNext()) favSet.add(c.getLong(0)) }
        } finally { c.close() }
    }

    /** a favourite whose business was merged keeps pointing at the business that replaced it */
    fun follow(moved: Map<Long, Long>) {
        for ((old, new) in moved) try {
            writableDatabase.execSQL("UPDATE OR REPLACE fav SET uid=? WHERE uid=?", arrayOf<Any?>(new, old))
        } catch (t: Throwable) {}
    }

    fun isFav(uid: Long): Boolean = synchronized(favSet) { favSet.contains(uid) }
    fun favCount(): Int = synchronized(favSet) { favSet.size }

    /** returns the new state */
    fun toggleFav(p: Poi, city: String?, cat: String?): Boolean {
        val now = System.currentTimeMillis()
        val added = synchronized(favSet) { if (favSet.contains(p.uid)) { favSet.remove(p.uid); false } else { favSet.add(p.uid); true } }
        App.io.execute {
            try {
                if (added) writableDatabase.execSQL("INSERT OR REPLACE INTO fav(uid,ts,name,city,cat) VALUES(?,?,?,?,?)", arrayOf<Any?>(p.uid, now, p.name, city, cat))
                else writableDatabase.execSQL("DELETE FROM fav WHERE uid=?", arrayOf<Any?>(p.uid))
            } catch (t: Throwable) {}
        }
        return added
    }

    fun favorites(): List<FavRow> {
        val out = ArrayList<FavRow>()
        val c = readableDatabase.rawQuery("SELECT uid,name,city,cat,ts FROM fav ORDER BY ts DESC", null)
        try { while (c.moveToNext()) out.add(FavRow(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4))) } finally { c.close() }
        return out
    }

    fun markSeen(uid: Long) {
        App.io.execute {
            try {
                val db = writableDatabase
                db.execSQL("INSERT OR REPLACE INTO seen(uid,ts) VALUES(?,?)", arrayOf<Any?>(uid, System.currentTimeMillis()))
                db.execSQL("DELETE FROM seen WHERE uid NOT IN (SELECT uid FROM seen ORDER BY ts DESC LIMIT 60)")
            } catch (t: Throwable) {}
        }
    }

    fun recentSeen(limit: Int): List<Long> {
        val out = ArrayList<Long>()
        val c = readableDatabase.rawQuery("SELECT uid FROM seen ORDER BY ts DESC LIMIT $limit", null)
        try { while (c.moveToNext()) out.add(c.getLong(0)) } finally { c.close() }
        return out
    }

    fun addSearch(q: String) {
        val t = q.trim()
        if (t.length < 2) return
        App.io.execute {
            try {
                val db = writableDatabase
                db.execSQL("INSERT OR REPLACE INTO search(q,ts) VALUES(?,?)", arrayOf<Any?>(t, System.currentTimeMillis()))
                db.execSQL("DELETE FROM search WHERE q NOT IN (SELECT q FROM search ORDER BY ts DESC LIMIT 40)")
            } catch (t2: Throwable) {}
        }
    }

    fun recentSearches(limit: Int): List<String> {
        val out = ArrayList<String>()
        val c = readableDatabase.rawQuery("SELECT q FROM search ORDER BY ts DESC LIMIT $limit", null)
        try { while (c.moveToNext()) out.add(c.getString(0)) } finally { c.close() }
        return out
    }

    fun deleteSearch(q: String) { App.io.execute { try { writableDatabase.execSQL("DELETE FROM search WHERE q=?", arrayOf<Any?>(q)) } catch (t: Throwable) {} } }
    fun clearSearches() { App.io.execute { try { writableDatabase.execSQL("DELETE FROM search") } catch (t: Throwable) {} } }
    fun clearSeen() { App.io.execute { try { writableDatabase.execSQL("DELETE FROM seen") } catch (t: Throwable) {} } }
    fun clearFavs() {
        synchronized(favSet) { favSet.clear() }
        App.io.execute { try { writableDatabase.execSQL("DELETE FROM fav") } catch (t: Throwable) {} }
    }
}

object App {
    lateinit var ctx: Context
    val main = Handler(Looper.getMainLooper())
    val bg = Executors.newSingleThreadExecutor { r -> Thread(r, "poi-db").also { it.isDaemon = true } }
    val io = Executors.newSingleThreadExecutor { r -> Thread(r, "poi-io").also { it.isDaemon = true } }
    lateinit var engine: Engine
    lateinit var catalog: Catalog
    lateinit var user: UserStore
    lateinit var prefs: Prefs
    var loc: LatLng? = null
    @Volatile var ready = false
    var dbVersion = ""
    var poiCount = 0
    var builtAt = ""
    var attribution = ""
    var sources = ""

    fun cityName(id: Int): String? = catalog.cityById[id]?.name
    fun catName(id: Int): String? = catalog.catById[id]?.name
    fun groupIndex(grpId: Int): Int = catalog.groups.indexOfFirst { it.id == grpId }.let { if (it < 0) 0 else it }
    fun iconOf(catId: Int): String = catalog.catById[catId]?.icon ?: "pin"
    fun colorOf(grpId: Int): Int = Theme.accentFor(Theme.groupColor(groupIndex(grpId)))

    /** copies the data database from assets on first run (or when the app ships a newer one), then opens it */
    @Synchronized fun prepare(context: Context) {
        if (::ctx.isInitialized) return
        ctx = context.applicationContext
        prefs = Prefs(ctx)
        user = UserStore(ctx)
    }

    @Synchronized fun boot(ctx: Context, onProgress: (Int) -> Unit) {
        if (ready) return
        prepare(ctx)
        val file = DbInstaller.install(ctx, onProgress)
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        val sql = AndroidSql(db)
        val th = Thesaurus.parse(ctx.assets.open("thesaurus.txt").bufferedReader(Charsets.UTF_8).use { it.readText() })
        catalog = Engine.loadCatalog(sql)
        val directory = ctx.assets.open("kashrut.tsv").bufferedReader(Charsets.UTF_8).use {
            il.nekudot.core.Kashrut.parse(it.readText())
        }
        val base = Engine(sql, catalog, th)
        // a merged business hands its kashrut listing over to the one that replaced it
        val places = base.poisByUids(directory.records.keys.toList())
        val linked = HashMap<Long, il.nekudot.core.Listing>()
        for ((uid, entry) in directory.records) {
            val place = places[uid] ?: continue
            if (place.grpId == il.nekudot.core.Kashrut.FOOD && (place.uid == uid || place.uid !in directory.records)) linked[place.uid] = entry.copy(uid = place.uid)
        }
        engine = Engine(sql, catalog, th, il.nekudot.core.Kashrut(linked))
        poiCount = engine.meta("poi_count")?.toIntOrNull() ?: 0
        builtAt = engine.meta("built_at") ?: ""
        attribution = engine.meta("attribution") ?: ""
        sources = engine.meta("sources") ?: ""
        dbVersion = engine.meta("db_version") ?: ""
        user.follow(engine.aliases(user.favorites().map { it.uid }))
        user.load()
        ready = true
    }
}

object DbInstaller {
    fun install(ctx: Context, onProgress: (Int) -> Unit): File {
        val info = ctx.assets.open("db_version.txt").bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
        val parts = info.split('|')
        val ver = parts[0]
        val expected = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        val name = "poi_" + ver.replace(Regex("[^A-Za-z0-9]"), "_") + ".db"
        val dest = File(ctx.filesDir, name)
        if (dest.exists() && (expected == 0L || dest.length() == expected)) return dest
        ctx.filesDir.listFiles()?.forEach { if (it.name.startsWith("poi_")) it.delete() }
        val tmp = File(ctx.filesDir, "$name.tmp")
        // the database travels as .xz; 8 MB dictionary, so it also unpacks on old phones
        org.tukaani.xz.XZInputStream(ctx.assets.open("poi.db.xz").buffered(64 * 1024), 32 * 1024).use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(256 * 1024)
                var total = 0L
                var lastPct = -1
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    total += n
                    if (expected > 0) {
                        val pct = (total * 100 / expected).toInt()
                        if (pct != lastPct) { lastPct = pct; onProgress(pct) }
                    }
                }
                out.flush()
            }
        }
        if (expected > 0 && tmp.length() != expected) { tmp.delete(); throw IOException("database copy is incomplete") }
        if (!tmp.renameTo(dest)) throw IOException("cannot install database")
        return dest
    }
}

object Locator {
    const val REQ = 77
    private const val FINE = Manifest.permission.ACCESS_FINE_LOCATION
    private const val COARSE = Manifest.permission.ACCESS_COARSE_LOCATION

    fun has(ctx: Context): Boolean =
        ctx.checkPermission(FINE, android.os.Process.myPid(), android.os.Process.myUid()) == PackageManager.PERMISSION_GRANTED || ctx.checkPermission(COARSE, android.os.Process.myPid(), android.os.Process.myUid()) == PackageManager.PERMISSION_GRANTED

    /** best-effort position; the callback always runs on the main thread (null = unavailable) */
    fun refresh(ctx: Context, cb: (LatLng?) -> Unit) {
        if (!has(ctx)) { cb(null); return }
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (lm == null) { cb(null); return }
        var best: Location? = null
        try {
            for (p in lm.getProviders(true)) {
                val l = lm.getLastKnownLocation(p)
                if (l != null && (best == null || l.time > best!!.time)) best = l
            }
        } catch (e: SecurityException) { cb(null); return } catch (e: Throwable) {}
        val b = best
        if (b != null) App.loc = LatLng(b.latitude, b.longitude)
        if (b != null && System.currentTimeMillis() - b.time < 120_000) { cb(App.loc); return }
        val provider = try {
            when {
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                else -> null
            }
        } catch (e: Throwable) { null }
        if (provider == null) { cb(App.loc); return }
        var done = false
        val listener = object : LocationListener {
            override fun onLocationChanged(l: Location) {
                if (done) return
                done = true
                App.loc = LatLng(l.latitude, l.longitude)
                cb(App.loc)
            }
            override fun onStatusChanged(p: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(p: String) {}
            override fun onProviderDisabled(p: String) {}
        }
        try {
            lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
        } catch (e: Throwable) { cb(App.loc); return }
        App.main.postDelayed({
            if (!done) {
                done = true
                try { lm.removeUpdates(listener) } catch (e: Throwable) {}
                cb(App.loc)
            }
        }, 8000)
    }
}

/** hand-offs to other apps (dialer, navigation, share, browser, clipboard) */
object Actions {
    fun toast(ctx: Context, msg: String) { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show() }

    fun copy(ctx: Context, label: String, text: String) {
        try {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
            toast(ctx, "$label הועתק")
        } catch (t: Throwable) { toast(ctx, "ההעתקה נכשלה") }
    }

    private fun start(ctx: Context, i: Intent, missing: String) {
        try { ctx.startActivity(i) } catch (e: ActivityNotFoundException) { toast(ctx, missing) } catch (e: Throwable) { toast(ctx, missing) }
    }

    fun dial(ctx: Context, number: String) {
        val n = if (number.startsWith("+") || number.startsWith("*")) number else if (number.startsWith("970") || number.startsWith("962")) "+$number" else number
        start(ctx, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(n))), "לא נמצאה אפליקציית חיוג")
    }

    fun openUrl(ctx: Context, url: String) {
        start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(url)), "לא נמצא דפדפן")
    }

    fun navigate(ctx: Context, p: Poi) {
        val s = Sheet(ctx, "ניווט אל ${p.name}")
        val pal = Theme.p
        fun item(icon: String, label: String, go: () -> Unit) {
            val r = ctx.row(12)
            r.card(ctx, pal.surface2, 14, false)
            r.addView(ctx.iconView(icon, 22, pal.primary), lp(ctx.dp(22), ctx.dp(22)).margins(end = ctx.dp(12)))
            r.addView(ctx.tv(label, 15f, pal.text, 1), lp(0, WRAP, 1f))
            r.keyTarget()
            r.setOnClickListener { s.dismiss(); go() }
            s.content.addView(r, lp().margins(top = ctx.dp(8)))
        }
        val ll = "${p.lat},${p.lng}"
        item("navigation", "Waze") { start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("waze://?ll=$ll&navigate=yes")), "Waze אינה מותקנת") }
        item("map", "Google Maps") { start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$ll")), "Google Maps אינה מותקנת") }
        item("pin", "אפליקציית מפות אחרת") {
            start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("geo:$ll?q=$ll(${Uri.encode(p.name)})")), "לא נמצאה אפליקציית מפות")
        }
        s.show()
    }

    fun share(ctx: Context, p: Poi, city: String?, phone: String?) {
        val sb = StringBuilder(p.name)
        val cat = App.catName(p.catId)
        if (cat != null) sb.append("\n").append(cat)
        val addr = listOfNotNull(p.addr, city).joinToString(", ")
        if (addr.isNotEmpty()) sb.append("\n").append(addr)
        if (phone != null) sb.append("\n").append(phone)
        if (p.web != null) sb.append("\n").append(p.web)
        sb.append("\nhttps://maps.google.com/?q=").append(p.lat).append(",").append(p.lng)
        val i = Intent(Intent.ACTION_SEND)
        i.type = "text/plain"
        i.putExtra(Intent.EXTRA_SUBJECT, p.name)
        i.putExtra(Intent.EXTRA_TEXT, sb.toString())
        start(ctx, Intent.createChooser(i, "שיתוף"), "אין אפליקציה לשיתוף")
    }

    fun displayPhone(num: String): String = Phones.display(num)
}
