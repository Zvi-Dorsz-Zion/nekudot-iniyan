package il.nekudot.app

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import il.nekudot.core.Filters
import il.nekudot.core.Geo
import il.nekudot.core.Hit
import il.nekudot.core.Poi

/** top bar used by the simple list screens */
fun MainActivity.simpleTopBar(title: String, vararg actions: Triple<String, String, () -> Unit>): LinearLayout {
    val p = Theme.p
    val top = row()
    top.setPadding(dp(6), dp(8), dp(12), dp(4))
    top.addView(circleButton("arrow_right", 44, Color.TRANSPARENT, p.text, "חזרה") { nav.pop() })
    top.addView(tv(title, 19f, p.text, 2, 1), lp(0, WRAP, 1f).margins(start = dp(6)))
    for ((icon, desc, go) in actions) top.addView(circleButton(icon, 42, p.surface, p.text, desc) { go() }, lp(dp(42), dp(42)).margins(start = dp(6)))
    return top
}

fun MainActivity.confirm(title: String, message: String, action: String, onYes: () -> Unit) {
    val p = Theme.p
    val s = Sheet(this, title)
    s.content.addView(tv(message, 15f, p.muted), lp().margins(bottom = dp(16)))
    val r = row()
    val yes = chip(action, true) { s.dismiss(); onYes() }
    val no = chip("ביטול", false) { s.dismiss() }
    r.addView(yes, lp(WRAP, WRAP).margins(end = dp(10)))
    r.addView(no, lp(WRAP, WRAP))
    s.content.addView(r)
    s.show()
}

/** icon bubble + title + count row (categories, cities) */
fun MainActivity.navRow(icon: String, color: Int, title: String, count: Int?, onClick: () -> Unit): View {
    val p = Theme.p
    val r = row(12)
    r.card(this, p.surface, 16)
    val b = FrameLayout(this)
    b.background = shape(Theme.soft(color), 0f, oval = true)
    b.addView(iconView(icon, 22, color), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
    r.addView(b, lp(dp(42), dp(42)).margins(end = dp(12)))
    r.addView(tv(title, 16f, p.text, 1, 2), lp(0, WRAP, 1f))
    if (count != null) r.addView(tv(count.toString(), 14f, p.muted), lp(WRAP, WRAP).margins(start = dp(8)))
    r.addView(iconView("chevron_left", 18, p.muted), lp(dp(18), dp(18)).margins(start = dp(8)))
    r.keyTarget()
    r.setOnClickListener { onClick() }
    return r
}

class ListScreen(private val kind: Int) : Screen() {
    companion object { const val FAVORITES = 0; const val SEEN = 1; const val SEARCHES = 2 }

    private val hits = ArrayList<Hit>()
    private val queries = ArrayList<String>()
    private var missing = 0
    private lateinit var holder: FrameLayout
    private lateinit var list: ListView
    private lateinit var note: android.widget.TextView
    private var empty: View? = null
    private lateinit var poiAdapter: PoiAdapter

    private fun title() = when (kind) { FAVORITES -> "המועדפים שלי"; SEEN -> "נצפו לאחרונה"; else -> "חיפושים אחרונים" }

    override fun build(): View {
        val a = act
        val p = Theme.p
        val root = a.col(0)
        root.setBackgroundColor(p.bg)
        root.addView(a.simpleTopBar(title(), Triple("trash", "ניקוי הרשימה") { clearAll() }))
        note = a.tv("", 13f, p.muted)
        note.setPadding(a.dp(18), a.dp(2), a.dp(18), a.dp(6))
        root.addView(note, lp())
        holder = FrameLayout(a)
        list = a.styledList()
        if (kind == SEARCHES) {
            list.adapter = QueryAdapter()
            list.setOnItemClickListener { _, _, pos, _ -> if (pos in queries.indices) { App.user.addSearch(queries[pos]); a.nav.push(SearchScreen(query = queries[pos])) } }
        } else {
            poiAdapter = PoiAdapter(a, hits, App.loc != null)
            list.adapter = poiAdapter
            list.setOnItemClickListener { _, _, pos, _ -> if (pos in hits.indices) a.openPoi(hits[pos].poi.id) }
        }
        holder.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(holder, lp(MATCH, 0, 1f))
        return root
    }

    override fun onShown() { reload() }

    private fun reload() {
        App.bg.execute {
            try {
                if (kind == SEARCHES) {
                    val q = App.user.recentSearches(40)
                    App.main.post { queries.clear(); queries.addAll(q); refresh() }
                } else {
                    val uids: List<Long> = if (kind == FAVORITES) App.user.favorites().map { it.uid } else App.user.recentSeen(40)
                    val pois = App.engine.poisByUids(uids)
                    val loc = App.loc
                    val out = ArrayList<Hit>()
                    for (u in uids) {
                        val p: Poi = pois[u] ?: continue
                        out.add(Hit(p, 0.0, if (loc != null) Geo.distanceM(loc.lat, loc.lng, p.lat, p.lng) else -1.0))
                    }
                    val miss = uids.size - out.size
                    App.main.post { hits.clear(); hits.addAll(out); missing = miss; refresh() }
                }
            } catch (t: Throwable) {
                App.main.post { refresh() }
            }
        }
    }

    private fun refresh() {
        val a = act
        empty?.let { holder.removeView(it) }
        empty = null
        (list.adapter as BaseAdapter).notifyDataSetChanged()
        val count = if (kind == SEARCHES) queries.size else hits.size
        note.text = if (count == 0) "" else "$count פריטים" + (if (missing > 0) " · $missing פריטים שמורים כבר אינם במאגר הנוכחי" else "")
        if (count == 0) {
            val e = when (kind) {
                FAVORITES -> a.emptyState("heart", "עדיין אין מועדפים", "בעמוד של כל עסק לוחצים על הלב כדי לשמור אותו כאן")
                SEEN -> a.emptyState("clock", "עדיין לא צפיתם בעסקים", "עסקים שתפתחו יופיעו כאן")
                else -> a.emptyState("history", "אין חיפושים אחרונים", "החיפושים שלכם יישמרו כאן, רק על המכשיר")
            }
            holder.addView(e, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
            empty = e
        }
    }

    private fun clearAll() {
        val a = act
        val (what, action) = when (kind) {
            FAVORITES -> Pair("כל המועדפים יימחקו מהמכשיר.", "מחיקת המועדפים")
            SEEN -> Pair("רשימת העסקים שנצפו תימחק מהמכשיר.", "מחיקת הרשימה")
            else -> Pair("היסטוריית החיפושים תימחק מהמכשיר.", "מחיקת ההיסטוריה")
        }
        a.confirm("לנקות את הרשימה?", what, action) {
            when (kind) { FAVORITES -> App.user.clearFavs(); SEEN -> App.user.clearSeen(); else -> App.user.clearSearches() }
            hits.clear(); queries.clear(); missing = 0
            refresh()
        }
    }

    private inner class QueryAdapter : BaseAdapter() {
        override fun getCount() = queries.size
        override fun getItem(position: Int) = queries[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val a = act
            val p = Theme.p
            val q = queries[position]
            val w = FrameLayout(a)
            w.setPadding(a.dp(12), a.dp(4), a.dp(12), a.dp(4))
            val r = a.row(12)
            r.card(a, p.surface, 16)
            r.addView(a.iconView("history", 20, p.muted), lp(a.dp(20), a.dp(20)).margins(end = a.dp(12)))
            r.addView(a.tv(q, 16f, p.text, 0, 1), lp(0, WRAP, 1f))
            r.addView(a.circleButton("close", 36, Color.TRANSPARENT, p.muted, "הסרה") {
                App.user.deleteSearch(q); queries.remove(q); refresh()
            })
            w.addView(r, FrameLayout.LayoutParams(MATCH, WRAP))
            // without this the small button takes the focus and ListView ignores taps on the row
            w.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            return w
        }
    }
}

class CategoriesScreen(private val groupId: Int) : Screen() {
    private var counts: Map<Int, Int>? = null
    private lateinit var body: LinearLayout

    override fun build(): View {
        val a = act
        val p = Theme.p
        val g = App.catalog.catById[groupId]
        val root = a.col(0)
        root.setBackgroundColor(p.bg)
        root.addView(a.simpleTopBar(g?.name ?: "כל הקטגוריות"))
        val scroll = ScrollView(a)
        scroll.isVerticalScrollBarEnabled = false
        body = a.col(0)
        body.setPadding(a.dp(14), a.dp(6), a.dp(14), a.dp(30))
        scroll.addView(body, FrameLayout.LayoutParams(MATCH, WRAP))
        root.addView(scroll, lp(MATCH, 0, 1f))
        render()
        return root
    }

    override fun onShown() {
        if (counts == null && App.prefs.cityId != 0) {
            val city = App.prefs.cityId
            App.bg.execute {
                val c = try { App.engine.categoryCounts(city) } catch (t: Throwable) { null }
                App.main.post { counts = c; render() }
            }
        }
    }

    private fun render() {
        val a = act
        val p = Theme.p
        body.removeAllViews()
        val city = App.catalog.cityById[App.prefs.cityId]
        if (city != null) body.addView(a.tv("מוצגים נתוני ${city.name} · אפשר לשנות עיר במסך הבית", 12f, p.muted), lp().margins(bottom = a.dp(8), start = a.dp(4)))
        val filters = Filters(cityId = App.prefs.cityId)
        fun cnt(id: Int, global: Int): Int = if (counts == null) global else counts?.get(id) ?: 0
        if (groupId == 0) {
            for (g in App.catalog.groups) {
                val total = if (counts == null) g.cnt else App.catalog.categoriesOf(g.id).sumOf { counts?.get(it.id) ?: 0 }
                body.addView(a.navRow(g.icon, App.colorOf(g.id), g.name, total) { a.nav.push(CategoriesScreen(g.id)) }, lp().margins(bottom = a.dp(8)))
            }
        } else {
            val g = App.catalog.catById[groupId] ?: return
            val color = App.colorOf(g.id)
            val total = App.catalog.categoriesOf(g.id).sumOf { cnt(it.id, it.cnt) }
            body.addView(a.navRow("grid", color, "כל ${g.name}", total) { a.nav.push(SearchScreen(filters = filters.copy(grpId = g.id))) }, lp().margins(bottom = a.dp(8)))
            for (c in App.catalog.categoriesOf(g.id)) {
                val n = cnt(c.id, c.cnt)
                if (city != null && counts != null && n == 0) continue
                body.addView(a.navRow(c.icon, color, c.name, n) { a.nav.push(SearchScreen(filters = filters.copy(catId = c.id))) }, lp().margins(bottom = a.dp(8)))
            }
        }
    }
}

class CitiesScreen : Screen() {
    override fun build(): View {
        val a = act
        val p = Theme.p
        val root = a.col(0)
        root.setBackgroundColor(p.bg)
        root.addView(a.simpleTopBar("ערים"))
        root.addView(a.cityList(-1, null, false) { id, _ ->
            a.nav.push(SearchScreen(filters = Filters(cityId = id)))
        }, lp(MATCH, 0, 1f))
        return root
    }
}

class SettingsScreen : Screen() {
    override fun build(): View {
        val a = act
        val p = Theme.p
        val root = a.col(0)
        root.setBackgroundColor(p.bg)
        root.addView(a.simpleTopBar("הגדרות ומידע"))
        val scroll = ScrollView(a)
        scroll.isVerticalScrollBarEnabled = false
        val body = a.col(0)
        body.setPadding(a.dp(16), a.dp(6), a.dp(16), a.dp(36))
        scroll.addView(body, FrameLayout.LayoutParams(MATCH, WRAP))
        root.addView(scroll, lp(MATCH, 0, 1f))

        fun card(title: String): LinearLayout {
            val c = a.col(16)
            c.card(a, p.surface, 20)
            c.addView(a.tv(title, 15f, p.text, 2), lp().margins(bottom = a.dp(8)))
            body.addView(c, lp().margins(top = a.dp(12)))
            return c
        }
        fun line(c: LinearLayout, k: String, v: String) {
            val r = a.row()
            r.setPadding(0, a.dp(5), 0, a.dp(5))
            r.addView(a.tv(k, 14f, p.muted), lp(0, WRAP, 1f))
            r.addView(a.tv(v, 14f, p.text, 1, 0, ltr = true), lp(WRAP, WRAP).margins(start = a.dp(10)))
            c.addView(r)
        }

        val look = card("מראה")
        val flow = FlowLayout(a)
        flow.hGap = a.dp(8)
        flow.vGap = a.dp(8)
        val mode = App.prefs.themeMode
        flow.addView(a.chip("לפי המערכת", mode == 0, "info") { a.setThemeMode(0) })
        flow.addView(a.chip("בהיר", mode == 1, "sun") { a.setThemeMode(1) })
        flow.addView(a.chip("כהה", mode == 2, "moon") { a.setThemeMode(2) })
        look.addView(flow)

        val data = card("המאגר שבתוך האפליקציה")
        line(data, "נקודות עניין", App.poiCount.toString())
        line(data, "ערים", App.catalog.cities.size.toString())
        line(data, "קטגוריות", App.catalog.cats.count { !it.isGroup }.toString())
        line(data, "תאריך בניית המאגר", App.builtAt)
        line(data, "גרסת מאגר", App.dbVersion)
        data.addView(a.tv("כל החיפוש, הסינון והמפה פועלים על המאגר המקומי, ללא חיבור לאינטרנט. רק ניווט (Waze / Google Maps), שיתוף ופתיחת אתר עסק עוברים לאפליקציות אחרות.", 13f, p.muted), lp().margins(top = a.dp(8)))

        val priv = card("פרטיות")
        priv.addView(a.tv("האפליקציה אינה דורשת הרשמה או חשבון, אינה מכילה הרשאת אינטרנט ואינה שולחת מידע לשום שרת. המועדפים וההיסטוריה נשמרים רק במכשיר שלכם. הרשאת מיקום היא אופציונלית – משמשת רק ל״קרוב אליי״ ולהצגת מרחק, ואינה נשמרת.", 14f, p.text))

        val my = card("הנתונים שלי")
        val f2 = FlowLayout(a)
        f2.hGap = a.dp(8)
        f2.vGap = a.dp(8)
        f2.addView(a.chip("מחיקת חיפושים אחרונים", false, "trash") { a.confirm("למחוק את היסטוריית החיפושים?", "הפעולה אינה הפיכה.", "מחיקה") { App.user.clearSearches(); Actions.toast(a, "ההיסטוריה נמחקה") } })
        f2.addView(a.chip("מחיקת נצפו לאחרונה", false, "trash") { a.confirm("למחוק את רשימת הנצפים?", "הפעולה אינה הפיכה.", "מחיקה") { App.user.clearSeen(); Actions.toast(a, "הרשימה נמחקה") } })
        f2.addView(a.chip("מחיקת מועדפים", false, "trash") { a.confirm("למחוק את כל המועדפים?", "הפעולה אינה הפיכה.", "מחיקה") { App.user.clearFavs(); Actions.toast(a, "המועדפים נמחקו") } })
        my.addView(f2)

        val src = card("מקורות המידע והרישיונות")
        src.addView(a.tv(App.sources, 13f, p.text, 0, 0, ltr = true))
        src.addView(a.tv(App.attribution, 13f, p.muted, 0, 0, ltr = true), lp().margins(top = a.dp(8)))
        src.addView(a.tv("הנתונים מקובצים ממקורות ציבוריים ופתוחים. חלק מהם מעודכנים פחות, ולכן ייתכנו פרטים שהשתנו. נתוני OpenStreetMap מופצים ברישיון ODbL; כל רשומה מציינת את המקורות ממנה נלקחה.", 13f, p.muted), lp().margins(top = a.dp(8)))
        val f3 = FlowLayout(a)
        f3.hGap = a.dp(8)
        f3.vGap = a.dp(8)
        f3.addView(a.chip("רישיון ODbL", false, "external") { Actions.openUrl(a, "https://opendatacommons.org/licenses/odbl/1-0/") })
        f3.addView(a.chip("זכויות OpenStreetMap", false, "external") { Actions.openUrl(a, "https://www.openstreetmap.org/copyright") })
        src.addView(f3, lp().margins(top = a.dp(10)))

        val about = card("אודות")
        val ver = try { a.packageManager.getPackageInfo(a.packageName, 0).versionName } catch (t: Throwable) { "1.0" }
        line(about, "גרסת האפליקציה", ver ?: "1.0")
        about.addView(a.tv("גופן: Rubik (רישיון OFL) · אייקונים: סט קווי מותאם", 12f, p.muted), lp().margins(top = a.dp(6)))
        return root
    }
}
