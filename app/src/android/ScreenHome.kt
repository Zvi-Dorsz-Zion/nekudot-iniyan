package il.nekudot.app

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import il.nekudot.core.Filters
import il.nekudot.core.Sort

class HomeScreen : Screen() {
    private var favCount: TextView? = null
    private var cityChipHolder: LinearLayout? = null

    private fun baseFilters() = Filters(cityId = App.prefs.cityId)

    override fun build(): View {
        val a = act
        val p = Theme.p
        val scroll = ScrollView(a)
        scroll.setBackgroundColor(p.bg)
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        val col = a.col(0)
        val compact = a.resources.configuration.screenWidthDp < 320
        val inset = a.dp(if (compact) 7 else 16)
        col.setPadding(inset, a.dp(if (compact) 6 else 14), inset, a.dp(32))
        scroll.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))

        // ---- header
        val head = a.row()
        val logo = FrameLayout(a)
        logo.background = shape(p.primary, a.dp(14).toFloat())
        logo.addView(a.iconView("pin", 22, p.onPrimary), FrameLayout.LayoutParams(a.dp(22), a.dp(22), Gravity.CENTER))
        head.addView(logo, lp(a.dp(46), a.dp(46)).margins(end = a.dp(12)))
        val titles = a.col(0)
        titles.addView(a.tv("נקודות עניין", 22f, p.text, 2))
        titles.addView(a.tv("מדריך מקומי · עובד גם בלי אינטרנט", 12f, p.muted), lp().margins(top = a.dp(4)))
        head.addView(titles, lp(0, WRAP, 1f))
        head.addView(a.circleButton(if (p.dark) "sun" else "moon", 42, p.surface, p.text, "מעבר בין מצב בהיר לכהה") {
            a.setThemeMode(if (p.dark) 1 else 2)
        }, lp(a.dp(42), a.dp(42)).margins(end = a.dp(8)))
        head.addView(a.circleButton("sliders", 42, p.surface, p.text, "הגדרות ומידע") { a.nav.push(SettingsScreen()) })
        col.addView(head, lp())

        // ---- big search bar
        val bar = a.row()
        bar.card(a, p.surface, 29)
        bar.setPadding(inset, 0, inset, 0)
        bar.addView(a.iconView("search", 22, p.primary), lp(a.dp(22), a.dp(22)).margins(end = a.dp(12)))
        bar.addView(a.tv("חיפוש עסק, שירות, כתובת או טלפון…", 16f, p.muted, 0, 1), lp(0, WRAP, 1f))
        bar.keyTarget()
        bar.setOnClickListener { a.nav.push(SearchScreen(filters = baseFilters(), focus = true)) }
        col.addView(bar, lp(MATCH, a.dp(58)).margins(top = a.dp(22)))
        col.addView(a.tv("למשל: \"מקום לתקן טלפון\", \"חנות בגדים לגברים\", \"לחם\" או מספר טלפון", 12f, p.muted, 0, 2),
            lp().margins(top = a.dp(8), start = a.dp(6), end = a.dp(6)))

        // ---- city + near me
        val r2 = a.row()
        val holder = a.row()
        cityChipHolder = holder
        fillCityChip()
        r2.addView(holder, lp(0, WRAP, 1f).margins(end = a.dp(10)))
        val near = a.row()
        near.background = ripple(shape(p.primary, a.dp(23).toFloat()), a.dp(23).toFloat())
        near.setPadding(a.dp(16), 0, a.dp(18), 0)
        near.addView(a.iconView("locate", 20, p.onPrimary), lp(a.dp(20), a.dp(20)).margins(end = a.dp(8)))
        near.addView(a.tv("קרוב אליי", 15f, p.onPrimary, 1))
        near.isClickable = true
        near.keyTarget()
        near.setOnClickListener { nearMe() }
        r2.addView(near, lp(WRAP, a.dp(46)))
        col.addView(r2, lp().margins(top = a.dp(16)))

        // ---- quick access
        val quick = a.row()
        fun qCard(icon: String, label: String, color: Int, countView: Boolean, go: () -> Unit): TextView? {
            val c = a.col(if (compact) 4 else 10)
            c.gravity = Gravity.CENTER_HORIZONTAL
            c.card(a, p.surface, 18)
            val bubble = FrameLayout(a)
            bubble.background = shape(Theme.soft(color), 0f, oval = true)
            bubble.addView(a.iconView(icon, 20, color), FrameLayout.LayoutParams(a.dp(20), a.dp(20), Gravity.CENTER))
            c.addView(bubble, lp(a.dp(40), a.dp(40)))
            c.addView(a.tv(label, if (compact) 12f else 13f, p.text, 1, 2).also { it.gravity = Gravity.CENTER }, lp().margins(top = a.dp(8)))
            var cnt: TextView? = null
            if (countView) {
                cnt = a.tv("", 12f, p.muted)
                cnt.gravity = Gravity.CENTER
                c.addView(cnt, lp().margins(top = a.dp(2)))
            }
            c.keyTarget()
            c.setOnClickListener { go() }
            quick.addView(c, lp(0, WRAP, 1f).margins(end = a.dp(8)))
            return cnt
        }
        favCount = qCard("heart", "מועדפים", p.danger, true) { a.nav.push(ListScreen(ListScreen.FAVORITES)) }
        qCard("clock", "נצפו לאחרונה", p.accent, false) { a.nav.push(ListScreen(ListScreen.SEEN)) }
        qCard("history", "חיפושים אחרונים", p.primary, false) { a.nav.push(ListScreen(ListScreen.SEARCHES)) }
        (quick.getChildAt(quick.childCount - 1).layoutParams as LinearLayout.LayoutParams).marginEnd = 0
        col.addView(quick, lp().margins(top = a.dp(18)))

        // ---- categories
        col.addView(a.sectionTitle("קטגוריות", "הכל") { a.nav.push(CategoriesScreen(0)) }, lp().margins(top = a.dp(26), bottom = a.dp(10)))
        val groups = App.catalog.groups
        var i = 0
        while (i < groups.size) {
            val line = a.row()
            for (k in 0 until 3) {
                if (i + k < groups.size) {
                    val g = groups[i + k]
                    val color = App.colorOf(g.id)
                    val cell = a.col(if (compact) 4 else 10)
                    cell.gravity = Gravity.CENTER_HORIZONTAL
                    cell.card(a, p.surface, 18)
                    val bubble = FrameLayout(a)
                    bubble.background = shape(Theme.soft(color), 0f, oval = true)
                    bubble.addView(a.iconView(g.icon, 24, color), FrameLayout.LayoutParams(a.dp(24), a.dp(24), Gravity.CENTER))
                    cell.addView(bubble, lp(a.dp(48), a.dp(48)))
                    cell.addView(a.tv(g.name, 13f, p.text, 1, 2).also { it.gravity = Gravity.CENTER }, lp().margins(top = a.dp(8)))
                    cell.addView(a.tv("${g.cnt}", 11f, p.muted).also { it.gravity = Gravity.CENTER }, lp().margins(top = a.dp(2)))
                    cell.keyTarget()
                    cell.setOnClickListener { a.nav.push(CategoriesScreen(g.id)) }
                    line.addView(cell, lp(0, a.dp(124), 1f).margins(end = if (k < 2) a.dp(8) else 0))
                } else {
                    line.addView(View(a), lp(0, a.dp(124), 1f).margins(end = if (k < 2) a.dp(8) else 0))
                }
            }
            col.addView(line, lp().margins(bottom = a.dp(8)))
            i += 3
        }

        // ---- cities
        col.addView(a.sectionTitle("ערים", "כל הערים") { a.nav.push(CitiesScreen()) }, lp().margins(top = a.dp(18), bottom = a.dp(10)))
        val cityRow = a.row()
        for (c in App.catalog.cities.filter { it.tier <= 2 }.take(20)) {
            cityRow.addView(a.chip("${c.name} · ${c.cnt}", false, "pin") {
                a.nav.push(SearchScreen(filters = Filters(cityId = c.id)))
            }, lp(WRAP, WRAP).margins(end = a.dp(8)))
        }
        col.addView(a.hScroll(cityRow), lp())

        // ---- footer
        col.addView(a.tv("${App.poiCount} נקודות עניין ב־${App.catalog.cities.size} ערים · המאגר שמור בתוך האפליקציה: ללא שרת, ללא חשבון וללא איסוף מידע",
            12f, p.muted).also { it.gravity = Gravity.CENTER }, lp().margins(top = a.dp(28), start = a.dp(12), end = a.dp(12)))
        return scroll
    }

    private fun fillCityChip() {
        val a = act
        val h = cityChipHolder ?: return
        h.removeAllViews()
        val city = App.catalog.cityById[App.prefs.cityId]
        h.addView(a.chip(city?.name ?: "כל הערים", city != null, "pin") { pickCity() }, lp(WRAP, WRAP))
    }

    private fun pickCity() {
        val a = act
        a.showCities(App.prefs.cityId, null, false) { id, _ ->
            App.prefs.cityId = id
            fillCityChip()
        }
    }

    private fun nearMe() {
        val a = act
        a.withLocation { loc ->
            if (loc == null) Actions.toast(a, "לא הצלחנו לקבוע את המיקום. אפשר לבחור עיר או לחפש כרגיל")
            else a.nav.push(SearchScreen(filters = Filters(), sort = Sort.DISTANCE))
        }
    }

    override fun onShown() {
        val n = App.user.favCount()
        favCount?.text = if (n == 0) "אין עדיין" else "$n שמורים"
    }
}
