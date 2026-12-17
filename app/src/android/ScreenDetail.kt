package il.nekudot.app

import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import il.nekudot.core.Filters
import il.nekudot.core.Geo
import il.nekudot.core.Hit
import il.nekudot.core.PhoneRow
import il.nekudot.core.Poi
import il.nekudot.core.Sort

fun kindLabel(kind: Int): String = when (kind) {
    1 -> "נייד"; 2 -> "קווי"; 3 -> "טלפון (07x)"; 4 -> "מספר שירות"; 5 -> "מספר קצר"; else -> "בינלאומי"
}

class DetailScreen(private val poiId: Int) : Screen() {
    private var poi: Poi? = null
    private var phones: List<PhoneRow> = emptyList()
    private var similar: List<Hit> = emptyList()
    private var failed = false
    private lateinit var body: LinearLayout

    override fun build(): View {
        val a = act
        val p = Theme.p
        val root = a.col(0)
        root.setBackgroundColor(p.bg)
        val top = a.row()
        top.setPadding(a.dp(6), a.dp(8), a.dp(12), a.dp(4))
        top.addView(a.circleButton("arrow_right", 44, Color.TRANSPARENT, p.text, "חזרה") { a.nav.pop() })
        top.addView(a.tv("פרטי העסק", 17f, p.text, 2), lp(0, WRAP, 1f).margins(start = a.dp(6)))
        root.addView(top)
        val scroll = ScrollView(a)
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        body = a.col(0)
        body.setPadding(a.dp(16), a.dp(6), a.dp(16), a.dp(36))
        scroll.addView(body, FrameLayout.LayoutParams(MATCH, WRAP))
        root.addView(scroll, lp(MATCH, 0, 1f))
        if (poi != null) render() else if (failed) renderFailed() else load()
        return root
    }

    private fun load() {
        App.bg.execute {
            try {
                val pp = App.engine.poi(poiId)
                if (pp == null) { App.main.post { failed = true; renderFailed() }; return@execute }
                val ph = App.engine.phones(poiId)
                val sim = App.engine.browse(Filters(catId = pp.catId), il.nekudot.core.LatLng(pp.lat, pp.lng), Sort.DISTANCE, 0, 7)
                    .filter { it.poi.id != pp.id }.take(5)
                App.user.markSeen(pp.uid)
                App.main.post { poi = pp; phones = ph; similar = sim; render() }
            } catch (t: Throwable) {
                App.main.post { failed = true; renderFailed() }
            }
        }
    }

    private fun renderFailed() {
        body.removeAllViews()
        body.addView(act.emptyState("info", "לא ניתן להציג את הפרטים", "הרשומה לא נמצאה במאגר"), lp().margins(top = act.dp(60)))
    }

    private fun card(title: String?): LinearLayout {
        val a = act
        val p = Theme.p
        val c = a.col(16)
        c.card(a, p.surface, 20)
        c.isClickable = false
        if (title != null) c.addView(a.tv(title, 14f, p.muted, 1), lp().margins(bottom = a.dp(6)))
        body.addView(c, lp().margins(top = a.dp(12)))
        return c
    }

    private fun render() {
        val a = act
        val p = Theme.p
        val poi = this.poi ?: return
        body.removeAllViews()
        val cityName = App.cityName(poi.cityId)
        val catName = App.catName(poi.catId)
        val color = App.colorOf(poi.grpId)

        // ---- header
        val head = a.col(16)
        head.card(a, p.surface, 24)
        val line = a.row()
        val bubble = FrameLayout(a)
        bubble.background = shape(Theme.soft(color), 0f, oval = true)
        bubble.addView(a.iconView(App.iconOf(poi.catId), 30, color), FrameLayout.LayoutParams(a.dp(30), a.dp(30), Gravity.CENTER))
        line.addView(bubble, lp(a.dp(60), a.dp(60)).margins(end = a.dp(14)))
        val names = a.col(0)
        names.addView(a.tv(poi.name, 21f, p.text, 2, 3))
        if (poi.alt != null) names.addView(a.tv(poi.alt, 14f, p.muted, 0, 2), lp().margins(top = a.dp(4)))
        line.addView(names, lp(0, WRAP, 1f))
        head.addView(line)
        val flow = FlowLayout(a)
        flow.hGap = a.dp(8)
        flow.vGap = a.dp(8)
        if (catName != null) flow.addView(a.chip(catName, true, App.iconOf(poi.catId)) {
            a.nav.push(SearchScreen(filters = Filters(catId = poi.catId, cityId = poi.cityId)))
        })
        if (poi.sub != null && poi.sub != catName) flow.addView(a.chip(poi.sub, false))
        if (cityName != null) flow.addView(a.chip(cityName, false, "pin") { a.nav.push(SearchScreen(filters = Filters(cityId = poi.cityId))) })
        val loc = App.loc
        if (loc != null) flow.addView(a.chip(Geo.formatDistance(Geo.distanceM(loc.lat, loc.lng, poi.lat, poi.lng)) + " ממך", false, "locate"))
        head.addView(flow, lp().margins(top = a.dp(14)))
        body.addView(head, lp())

        // ---- actions
        val actions = a.row()
        fun action(icon: String, label: String, filled: Boolean, tint: Int?, go: (View) -> Unit): View {
            val c = a.col(0)
            c.gravity = Gravity.CENTER_HORIZONTAL
            val bg = if (filled) p.primary else p.surface
            val fg = if (filled) p.onPrimary else (tint ?: p.primary)
            val circle = FrameLayout(a)
            circle.background = ripple(shape(bg, 0f, p.outline, if (filled) 0 else 1, oval = true), 0f, oval = true)
            circle.addView(a.iconView(icon, 24, fg), FrameLayout.LayoutParams(a.dp(24), a.dp(24), Gravity.CENTER))
            circle.contentDescription = label
            circle.isClickable = true
            circle.keyTarget()
            circle.setOnClickListener { go(circle) }
            c.addView(circle, lp(a.dp(56), a.dp(56)))
            c.addView(a.tv(label, 12f, p.text, 1, 1).also { it.gravity = Gravity.CENTER }, lp().margins(top = a.dp(6)))
            actions.addView(c, lp(0, WRAP, 1f))
            return circle
        }
        if (phones.isNotEmpty()) action("phone_call", "התקשר", true, null) { callFlow() }
        action("navigation", "ניווט", phones.isEmpty(), null) { Actions.navigate(a, poi) }
        action("share", "שיתוף", false, null) { Actions.share(a, poi, cityName, phones.firstOrNull()?.disp) }
        val fav = App.user.isFav(poi.uid)
        val favBtn = action(if (fav) "heart_fill" else "heart", if (fav) "במועדפים" else "מועדף", false, p.danger) { }
        favBtn.keyTarget()
        favBtn.setOnClickListener {
            val now = App.user.toggleFav(poi, cityName, catName)
            Actions.toast(a, if (now) "נוסף למועדפים" else "הוסר מהמועדפים")
            render()
        }
        body.addView(actions, lp().margins(top = a.dp(16)))

        // ---- phones
        if (phones.isNotEmpty()) {
            val c = card(if (phones.size > 1) "מספרי טלפון" else "טלפון")
            for ((i, ph) in phones.withIndex()) {
                if (i > 0) c.addView(a.divider(), lp().margins(top = a.dp(4), bottom = a.dp(4)))
                val r = a.row()
                r.setPadding(0, a.dp(6), 0, a.dp(6))
                val t = a.col(0)
                t.addView(a.tv(ph.disp, 19f, p.text, 1, 1, ltr = true))
                t.addView(a.tv(kindLabel(ph.kind), 12f, p.muted), lp().margins(top = a.dp(3)))
                r.addView(t, lp(0, WRAP, 1f))
                r.addView(a.circleButton("copy", 40, p.surface2, p.text, "העתקת מספר") { Actions.copy(a, "המספר", ph.disp) }, lp(a.dp(40), a.dp(40)).margins(end = a.dp(8)))
                r.addView(a.circleButton("phone_call", 40, p.primary, p.onPrimary, "התקשרות למספר ${ph.disp}") { Actions.dial(a, ph.num) }, lp(a.dp(40), a.dp(40)))
                c.addView(r, lp())
            }
        }

        if (poi.grpId == 1) {
            val c = card("מידע על כשרות")
            val entry = App.engine.kashrut.get(poi)
            if (entry == null) {
                c.addView(a.tv("אין מידע על כשרות הסניף במאגר", 14f, p.muted))
            } else {
                val day = il.nekudot.core.Kashrut.day()
                for (record in entry.entries()) {
                    val date = il.nekudot.core.Kashrut.display(record.until)
                    val status = record.status(day) + if (date.isEmpty()) "" else " " + date
                    c.addView(a.tv(status, 15f, p.text, 1))
                    if (record.body.isNotEmpty()) c.addView(a.tv("כשרות מטעם " + record.body, 15f, p.text, 1))
                    if (record.description().isNotBlank()) c.addView(a.tv(record.description(), 16f, p.text, 1), lp().margins(top = a.dp(5)))
                    if (record.source.isNotBlank()) c.addView(a.tv("מקור · " + record.source + " · צילום מ־" +
                        il.nekudot.core.Kashrut.display(record.checked), 13f, p.muted), lp().margins(top = a.dp(5)))

                    if (record.url.isNotBlank()) c.addView(a.chip("למקור באינטרנט", false, "external") {
                        Actions.openUrl(a, record.url)
                    }, lp(WRAP, WRAP).margins(top = a.dp(6), bottom = a.dp(10)))
                    if (record.supplement != null) c.addView(a.divider())
                }
                c.addView(a.tv("כל תאריך מתייחס רק לרישום שלצידו. המידע אינו מתעדכן בזמן אמת. יש לבדוק את התעודה בסניף ואת היקף הכיסוי שלה.", 13f, p.muted), lp().margins(top = a.dp(6)))
            }
        }

        // ---- address
        run {
            val c = card("כתובת")
            val r = a.row()
            val t = a.col(0)
            if (poi.addr != null) {
                t.addView(a.tv(poi.addr, 17f, p.text, 1, 2))
                if (cityName != null) t.addView(a.tv(cityName, 14f, p.muted), lp().margins(top = a.dp(3)))
            } else {
                t.addView(a.tv(cityName ?: "", 17f, p.text, 1, 1))
                t.addView(a.tv("כתובת מדויקת לא זמינה במקורות · המיקום במפה לפי קואורדינטות", 13f, p.muted), lp().margins(top = a.dp(4)))
            }
            r.addView(t, lp(0, WRAP, 1f))
            if (poi.addr != null) {
                r.addView(a.circleButton("copy", 40, p.surface2, p.text, "העתקת כתובת") {
                    Actions.copy(a, "הכתובת", listOfNotNull(poi.addr, cityName).joinToString(", "))
                }, lp(a.dp(40), a.dp(40)).margins(end = a.dp(8)))
            }
            r.addView(a.circleButton("navigation", 40, p.primarySoft, p.primary, "ניווט") { Actions.navigate(a, poi) }, lp(a.dp(40), a.dp(40)))
            c.addView(r)
        }

        // ---- hours
        if (poi.hours != null) {
            val c = card("שעות פעילות")
            val r = a.row()
            r.addView(a.iconView("clock", 20, p.primary), lp(a.dp(20), a.dp(20)).margins(end = a.dp(10)))
            r.addView(a.tv(poi.hours, 15f, p.text, 0, 0, ltr = !il.nekudot.core.Text.hasHebrew(poi.hours)), lp(0, WRAP, 1f))
            c.addView(r)
        }

        // ---- website
        if (poi.web != null) {
            val c = card("אתר")
            val r = a.row()
            r.addView(a.iconView("globe", 20, p.primary), lp(a.dp(20), a.dp(20)).margins(end = a.dp(10)))
            val host = try { Uri.parse(poi.web).host ?: poi.web } catch (t: Throwable) { poi.web }
            r.addView(a.tv(host, 15f, p.primary, 1, 1, ltr = true), lp(0, WRAP, 1f))
            r.addView(a.circleButton("external", 40, p.surface2, p.text, "פתיחת האתר") { Actions.openUrl(a, poi.web) }, lp(a.dp(40), a.dp(40)))
            c.addView(r)
        }

        // ---- location (offline points map)
        run {
            val c = card("מיקום")
            val distance = a.tv("", 16f, p.text, 1)
            c.addView(distance, lp())
            fun updateLocation() {
                val here = App.loc
                distance.text = if (here == null) "אפשר לחשב מרחק וכיוון בעזרת מיקום המכשיר" else {
                    val data = FloatArray(2)
                    android.location.Location.distanceBetween(here.lat, here.lng, poi.lat, poi.lng, data)
                    val compass = listOf("צפון", "צפון־מזרח", "מזרח", "דרום־מזרח", "דרום", "דרום־מערב", "מערב", "צפון־מערב")
                    val direction = compass[((data[1] + 382.5f) / 45f).toInt() % 8]
                    if (data[0] < 15) "בסמוך למיקום שלך" else Geo.formatDistance(data[0].toDouble()) + " בקו אווירי · " + direction
                }
            }
            updateLocation()
            c.addView(a.chip("עדכון מרחק וכיוון", false, "locate") {
                a.withLocation { updateLocation() }
            }, lp(WRAP, WRAP).margins(top = a.dp(8)))
            if (similar.isNotEmpty()) c.addView(a.chip("הצגת עסקים סמוכים בתרשים", false, "map") {
                a.nav.push(MapScreen(listOf(poi) + similar.map { it.poi }, poi, poi.name))
            }, lp(WRAP, WRAP).margins(top = a.dp(8)))
        }

        // ---- provenance
        run {
            val c = card("מקור המידע")
            c.addView(a.tv(poi.src ?: "", 14f, p.text))
            val note = StringBuilder("המידע נאסף ממקורות ציבוריים ועלול להיות לא מעודכן – מומלץ לוודא מול העסק.")
            if (poi.cityInferred) note.append(" העיר נקבעה לפי המיקום הגיאוגרפי.")
            c.addView(a.tv(note.toString(), 12f, p.muted), lp().margins(top = a.dp(6)))
        }

        // ---- similar nearby
        if (similar.isNotEmpty()) {
            body.addView(a.sectionTitle("עוד ב${catName ?: "קטגוריה"} בקרבת מקום"), lp().margins(top = a.dp(22), bottom = a.dp(4)))
            for (h in similar) body.addView(a.poiRowView(h, true), lp().also { it.marginStart = -a.dp(12); it.marginEnd = -a.dp(12) })
        }
    }

    /** one number -> dial, several -> let the user choose */
    private fun callFlow() {
        val a = act
        if (phones.size == 1) { Actions.dial(a, phones[0].num); return }
        val s = Sheet(a, "לאיזה מספר להתקשר?")
        for (ph in phones) {
            val r = a.row(14)
            r.card(a, Theme.p.surface2, 14, false)
            r.addView(a.iconView("phone_call", 20, Theme.p.primary), lp(a.dp(20), a.dp(20)).margins(end = a.dp(12)))
            val t = a.col(0)
            t.addView(a.tv(ph.disp, 18f, Theme.p.text, 1, 1, ltr = true))
            t.addView(a.tv(kindLabel(ph.kind), 12f, Theme.p.muted))
            r.addView(t, lp(0, WRAP, 1f))
            r.keyTarget()
            r.setOnClickListener { s.dismiss(); Actions.dial(a, ph.num) }
            s.content.addView(r, lp().margins(top = a.dp(8)))
        }
        s.show()
    }
}
