package il.nekudot.app

import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.AbsListView
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import il.nekudot.core.Filters
import il.nekudot.core.Geo
import il.nekudot.core.Hit
import il.nekudot.core.Poi
import il.nekudot.core.SearchResult
import il.nekudot.core.Sort
import il.nekudot.core.Suggestion

private fun dialDigits(display: String): String = display.filter { it.isDigit() || it == '+' || it == '*' }

/** one result row, shared by every list of businesses in the app */
private class PoiHolder(val act: MainActivity) {
    val root = FrameLayout(act)
    private val bubble = FrameLayout(act)
    private val icon = ImageView(act)
    private val name = act.tv("", 16f, Theme.p.text, 1, 2)
    private val meta = act.tv("", 13f, Theme.p.muted, 0, 1)
    private val addr = act.tv("", 13f, Theme.p.muted, 0, 1)
    private val ended = act.tv("", 13f, Theme.p.danger, 0, 3)
    private val call: FrameLayout
    private val heart = act.iconView("heart_fill", 14, Theme.p.danger)

    init {
        val p = Theme.p
        val card = act.row(12)
        card.card(act, p.surface, 18)
        icon.layoutParams = FrameLayout.LayoutParams(act.dp(24), act.dp(24), Gravity.CENTER)
        bubble.addView(icon)
        card.addView(bubble, lp(act.dp(48), act.dp(48)).margins(end = act.dp(12)))
        val textCol = act.col(0)
        val nameRow = act.row()
        nameRow.addView(name, lp(0, WRAP, 1f))
        nameRow.addView(heart, lp(act.dp(14), act.dp(14)).margins(start = act.dp(6)))
        textCol.addView(nameRow, lp())
        textCol.addView(meta, lp().margins(top = act.dp(3)))
        textCol.addView(addr, lp().margins(top = act.dp(2)))
        textCol.addView(ended, lp().margins(top = act.dp(2)))
        card.addView(textCol, lp(0, WRAP, 1f))
        call = act.circleButton("phone_call", 42, p.primarySoft, p.primary, "התקשרות") { }
        card.addView(call, lp(act.dp(42), act.dp(42)).margins(start = act.dp(8)))
        root.addView(card, FrameLayout.LayoutParams(MATCH, WRAP))
        root.setPadding(act.dp(12), act.dp(5), act.dp(12), act.dp(5))
    }

    fun bind(h: Hit, withDistance: Boolean) {
        val p: Poi = h.poi
        val color = App.colorOf(p.grpId)
        bubble.background = shape(Theme.soft(color), 0f, oval = true)
        icon.setImageDrawable(act.iconDrawable(App.iconOf(p.catId), color))
        name.text = p.name
        val cat = App.catName(p.catId) ?: ""
        val sb = StringBuilder(cat)
        val kosher = App.engine.kashrut.get(p)
        val day = il.nekudot.core.Kashrut.day()
        if (kosher != null && !kosher.expired(day)) sb.append(" · ").append(kosher.note(day))
        if (p.sub != null && p.sub != cat) sb.append(" · ").append(p.sub)
        if (withDistance && h.distM >= 0) sb.append(" · ").append(Geo.formatDistance(h.distM))
        meta.text = sb.toString()
        val a = listOfNotNull(p.addr, App.cityName(p.cityId)).joinToString(" · ")
        addr.text = a
        addr.visibility = if (a.isEmpty()) View.GONE else View.VISIBLE
        ended.visibility = if (kosher != null && kosher.expired(day)) View.VISIBLE else View.GONE
        if (kosher != null) ended.text = kosher.note(day)
        heart.visibility = if (App.user.isFav(p.uid)) View.VISIBLE else View.GONE
        val ph = p.phone1
        if (ph != null) {
            call.visibility = View.VISIBLE
            call.setOnClickListener { Actions.dial(act, dialDigits(ph)) }
        } else call.visibility = View.GONE
    }
}

class PoiAdapter(private val act: MainActivity, var items: List<Hit>, var withDistance: Boolean = true) : BaseAdapter() {
    override fun getCount() = items.size
    override fun getItem(position: Int) = items[position]
    override fun getItemId(position: Int) = items[position].poi.id.toLong()
    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val h: PoiHolder
        val v: View
        if (convertView == null) {
            h = PoiHolder(act)
            v = h.root
            // Keep ListView selection on the row. The phone button still handles direct taps.
            v.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            v.tag = h
        } else {
            v = convertView
            h = v.tag as PoiHolder
        }
        h.bind(items[position], withDistance)
        return v
    }
}

/** a single result row as a standalone view (used outside ListViews) */
fun MainActivity.poiRowView(h: Hit, withDistance: Boolean): View {
    val holder = PoiHolder(this)
    holder.bind(h, withDistance)
    holder.root.setOnClickListener { openPoi(h.poi.id) }
    return holder.root
}

fun MainActivity.styledList(): ListView {
    val l = ListView(this)
    l.divider = null
    l.dividerHeight = 0
    l.setDrawSelectorOnTop(true)
    l.selector = shape(0x224488FF, dp(9).toFloat(), if (Theme.p.dark) 0xFFFFCC55.toInt() else 0xFF2262D3.toInt(), dp(3))
    l.overScrollMode = View.OVER_SCROLL_NEVER
    l.isVerticalScrollBarEnabled = false
    l.clipToPadding = false
    l.setPadding(0, dp(4), 0, dp(96))
    l.cacheColorHint = Color.TRANSPARENT
    return l
}

fun MainActivity.emptyState(icon: String, title: String, hint: String?): LinearLayout {
    val p = Theme.p
    val c = col(24)
    c.gravity = Gravity.CENTER
    c.addView(iconView(icon, 44, p.muted), lp(dp(44), dp(44)))
    c.addView(tv(title, 17f, p.text, 2).also { it.gravity = Gravity.CENTER }, lp().margins(top = dp(14)))
    if (hint != null) c.addView(tv(hint, 14f, p.muted).also { it.gravity = Gravity.CENTER }, lp().margins(top = dp(6)))
    return c
}

/** a row inside a bottom sheet: label, optional count, check mark when selected */
fun MainActivity.optionRow(s: Sheet, label: String, count: Int?, selected: Boolean, icon: String? = null, onClick: () -> Unit) {
    val p = Theme.p
    val r = row(12)
    r.card(this, if (selected) p.primarySoft else p.surface2, 14, false)
    if (icon != null) r.addView(iconView(icon, 20, if (selected) p.primary else p.muted), lp(dp(20), dp(20)).margins(end = dp(10)))
    r.addView(tv(label, 15f, if (selected) p.primary else p.text, if (selected) 1 else 0), lp(0, WRAP, 1f))
    if (count != null) r.addView(tv(count.toString(), 13f, p.muted), lp(WRAP, WRAP).margins(start = dp(8)))
    if (selected) r.addView(iconView("check", 18, p.primary), lp(dp(18), dp(18)).margins(start = dp(8)))
    r.keyTarget()
    r.setOnClickListener { s.dismiss(); onClick() }
    s.content.addView(r, lp().margins(top = dp(6)))
}

class SearchScreen(
    private var query: String = "",
    private var filters: Filters = Filters(),
    private var sort: Sort = Sort.RELEVANCE,
    private val focus: Boolean = false
) : Screen() {
    private lateinit var input: EditText
    private lateinit var clearBtn: View
    private lateinit var chips: LinearLayout
    private lateinit var info: TextView
    private lateinit var list: ListView
    private lateinit var panel: ListView
    private lateinit var holder: FrameLayout
    private lateinit var adapter: PoiAdapter
    private lateinit var mapBtn: View
    private var empty: View? = null
    private var spinner: ProgressBar? = null
    private val items = ArrayList<Hit>()
    private var generation = 0
    private var browseMode = false
    private var endReached = false
    private var loadingMore = false
    private var suppressWatcher = false
    private var panelOpen = false
    private var total = 0
    private val sugItems = ArrayList<Suggestion>()
    private val recents = ArrayList<String>()
    private val pageSize = 40
    private val typing = Runnable { requestSuggestions() }

    private fun effectiveSort(): Sort = if (sort == Sort.DISTANCE && App.loc == null) Sort.RELEVANCE else sort

    override fun build(): View {
        val a = act
        val p = Theme.p
        panelOpen = false
        empty = null
        spinner = null
        val rootCol = a.col(0)
        rootCol.setBackgroundColor(p.bg)

        val top = a.row()
        top.setPadding(a.dp(6), a.dp(8), a.dp(12), a.dp(4))
        top.addView(a.circleButton("arrow_right", 44, Color.TRANSPARENT, p.text, "חזרה") { a.nav.pop() })
        val field = a.row()
        field.card(a, p.surface, 26)
        field.setPadding(a.dp(14), 0, a.dp(6), 0)
        field.addView(a.iconView("search", 20, p.muted), lp(a.dp(20), a.dp(20)).margins(end = a.dp(10)))
        input = EditText(a)
        input.background = null
        input.hint = "שם עסק, שירות, כתובת או טלפון"
        input.setHintTextColor(p.muted)
        input.setTextColor(p.text)
        input.typeface = Fonts.regular
        input.textSize = 16f
        input.setSingleLine()
        input.imeOptions = EditorInfo.IME_ACTION_SEARCH
        input.inputType = InputType.TYPE_CLASS_TEXT
        input.textDirection = View.TEXT_DIRECTION_FIRST_STRONG_RTL
        input.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        input.setPadding(0, 0, 0, 0)
        input.setText(query)
        input.setSelection(input.text.length)
        field.addView(input, lp(0, a.dp(50), 1f))
        clearBtn = a.circleButton("close", 36, Color.TRANSPARENT, p.muted, "ניקוי") { input.setText(""); a.showKeyboard(input) }
        clearBtn.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
        field.addView(clearBtn)
        top.addView(field, lp(0, a.dp(52), 1f).margins(start = a.dp(2)))
        rootCol.addView(top)

        chips = a.row()
        chips.setPadding(a.dp(12), a.dp(6), a.dp(12), a.dp(6))
        rootCol.addView(a.hScroll(chips), lp())
        info = a.tv("", 13f, p.muted)
        info.setPadding(a.dp(18), a.dp(2), a.dp(18), a.dp(4))
        rootCol.addView(info, lp())

        holder = FrameLayout(a)
        adapter = PoiAdapter(a, items)
        list = a.styledList()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ -> if (pos in items.indices) a.openPoi(items[pos].poi.id) }
        list.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(v: AbsListView?, scrollState: Int) {
                if (scrollState == AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) a.hideKeyboard()
            }
            override fun onScroll(v: AbsListView?, first: Int, visible: Int, totalCount: Int) {
                if (browseMode && !endReached && !loadingMore && totalCount > 0 && first + visible >= totalCount - 6) loadMore()
            }
        })
        holder.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))

        panel = a.styledList()
        panel.setBackgroundColor(p.bg)
        panel.adapter = SugAdapter()
        panel.setOnItemClickListener { _, _, pos, _ -> if (pos in sugItems.indices) onSuggestion(sugItems[pos]) }
        panel.visibility = View.GONE
        holder.addView(panel, FrameLayout.LayoutParams(MATCH, MATCH))

        val mb = a.chip("הצג במפה", false, "map") { openMap() }
        mb.background = ripple(shape(p.primary, a.dp(22).toFloat()), a.dp(22).toFloat())
        mb.setPadding(a.dp(18), a.dp(11), a.dp(18), a.dp(11))
        (mb.getChildAt(0) as? ImageView)?.setImageDrawable(a.iconDrawable("map", p.onPrimary))
        (mb.getChildAt(1) as? TextView)?.setTextColor(p.onPrimary)
        mapBtn = mb
        mapBtn.visibility = View.GONE
        holder.addView(mapBtn, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).also { it.bottomMargin = a.dp(18) })
        rootCol.addView(holder, lp(MATCH, 0, 1f))

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (suppressWatcher) return
                clearBtn.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                openPanel()
                App.main.removeCallbacks(typing)
                App.main.postDelayed(typing, 90)
            }
        })
        input.setOnKeyListener { _, code, event ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) submit(input.text.toString())
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (event.action == KeyEvent.ACTION_DOWN && panelOpen && panel.count > 0) {
                        panel.requestFocus()
                        panel.setSelection(0)
                        true
                    } else false
                }
                else -> false
            }
        }
        input.setOnEditorActionListener { _, id, e ->
            if (id == EditorInfo.IME_ACTION_SEARCH || (e != null && e.keyCode == KeyEvent.KEYCODE_ENTER && e.action == KeyEvent.ACTION_DOWN)) {
                submit(input.text.toString()); true
            } else false
        }
        input.setOnClickListener { if (!panelOpen) { openPanel(); requestSuggestions() } }
        renderChips()
        return rootCol
    }

    override fun onShown() {
        if (items.isEmpty() && !panelOpen) {
            if (focus && query.isEmpty()) {
                openPanel(); requestSuggestions(); input.postDelayed({ act.showKeyboard(input) }, 220)
            } else runSearch()
        } else if (items.isNotEmpty()) adapter.notifyDataSetChanged()
    }

    override fun onBack(): Boolean {
        if (panelOpen && (items.isNotEmpty() || query.isNotEmpty() || !filters.isEmpty)) { act.hideKeyboard(); closePanel(); return true }
        return false
    }

    override fun onLocation() { renderChips(); if (!panelOpen && sort == Sort.DISTANCE) runSearch() }

    // ------------------------------------------------------------------------------------ suggestions panel
    private fun openPanel() {
        if (panelOpen) return
        panelOpen = true
        panel.visibility = View.VISIBLE
        mapBtn.visibility = View.GONE
    }

    private fun closePanel() {
        panelOpen = false
        panel.visibility = View.GONE
        mapBtn.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun requestSuggestions() {
        val text = input.text.toString()
        val f = filters
        if (!panelOpen) return
        if (text.trim().isEmpty()) {
            ++generation
            sugItems.clear()
            recents.clear()
            recents.addAll(App.user.recentSearches(8))
            for (r in recents) sugItems.add(Suggestion(r, 10, 0, null))
            val popular = App.catalog.cats.filter { !it.isGroup }.sortedByDescending { it.cnt }.take(6)
            for (c in popular) sugItems.add(Suggestion(c.name, 1, 0, null))
            (panel.adapter as BaseAdapter).notifyDataSetChanged()
            return
        }
        val gen = ++generation
        App.bg.execute {
            val res = try { App.engine.suggest(text, f, loc = App.loc) } catch (t: Throwable) { emptyList() }
            App.main.post {
                if (gen == generation && panelOpen) {
                    sugItems.clear()
                    sugItems.add(Suggestion(text.trim(), 11, 0, "חיפוש בכל התוצאות המתאימות"))
                    sugItems.addAll(res)
                    (panel.adapter as BaseAdapter).notifyDataSetChanged()
                }
            }
        }
    }

    private fun onSuggestion(s: Suggestion) {
        when (s.kind) {
            0 -> { act.hideKeyboard(); act.openPoi(s.poiId) }
            2 -> {
                val c = App.catalog.cityByName[s.text]
                if (c != null) { setText(""); filters = filters.copy(cityId = c.id); submit("", record = false) } else submit(s.text)
            }
            1 -> {
                val cat = App.catalog.catByName[s.text]
                val grp = App.catalog.groups.firstOrNull { it.name == s.text }
                when {
                    cat != null -> { setText(""); filters = filters.copy(catId = cat.id, grpId = 0, sub = null); submit("", record = false) }
                    grp != null -> { setText(""); filters = filters.copy(grpId = grp.id, catId = 0, sub = null); submit("", record = false) }
                    else -> { setText(s.text); submit(s.text) }
                }
            }
            else -> { setText(s.text); submit(s.text) }
        }
    }

    private fun setText(t: String) {
        suppressWatcher = true
        input.setText(t)
        input.setSelection(input.text.length)
        clearBtn.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE
        suppressWatcher = false
    }

    private inner class SugAdapter : BaseAdapter() {
        override fun getCount() = sugItems.size
        override fun getItem(position: Int) = sugItems[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val a = act
            val p = Theme.p
            val s = sugItems[position]
            val r = a.row()
            r.setPadding(a.dp(18), a.dp(11), a.dp(10), a.dp(11))
            val ic = when (s.kind) { 10 -> "history"; 2 -> "pin"; 1 -> "grid"; 3 -> "search"; else -> "search" }
            r.addView(a.iconView(ic, 20, p.muted), lp(a.dp(20), a.dp(20)).margins(end = a.dp(14)))
            val c = a.col(0)
            c.addView(a.tv(s.text, 16f, p.text, 0, 1), lp())
            if (!s.detail.isNullOrEmpty()) c.addView(a.tv(s.detail, 12f, p.muted, 0, 1), lp().margins(top = a.dp(2)))
            r.addView(c, lp(0, WRAP, 1f))
            if (s.kind == 10) {
                r.addView(a.circleButton("close", 34, Color.TRANSPARENT, p.muted, "הסרה מההיסטוריה") {
                    App.user.deleteSearch(s.text); sugItems.remove(s); notifyDataSetChanged()
                })
            }
            // without this the small button takes the focus and ListView ignores taps on the row
            r.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            return r
        }
    }

    // ------------------------------------------------------------------------------------ running searches
    private fun submit(q: String, record: Boolean = true) {
        App.main.removeCallbacks(typing)
        query = q.trim()
        setText(query)
        act.hideKeyboard()
        closePanel()
        if (record && query.isNotEmpty()) App.user.addSearch(query)
        runSearch()
    }

    private fun showLoading(on: Boolean) {
        if (on) {
            if (spinner == null) {
                val pb = ProgressBar(act)
                Compat.tintSpinner(pb, Theme.p.primary)
                holder.addView(pb, FrameLayout.LayoutParams(act.dp(36), act.dp(36), Gravity.CENTER))
                spinner = pb
            }
            spinner?.visibility = View.VISIBLE
        } else spinner?.visibility = View.GONE
    }

    private fun clearEmpty() { empty?.let { holder.removeView(it) }; empty = null }

    private fun runSearch() {
        val gen = ++generation
        val q = query
        val f = filters
        val s = effectiveSort()
        val loc = App.loc
        info.text = ""
        clearEmpty()
        showLoading(true)
        loadingMore = false
        App.bg.execute {
            try {
                if (q.isBlank()) {
                    val hits = App.engine.browse(f, loc, s, 0, pageSize)
                    val n = App.engine.count(f, loc)
                    App.main.post { if (gen == generation) showBrowse(hits, n) }
                } else {
                    val r = App.engine.search(q, f, loc, s)
                    App.main.post { if (gen == generation) showSearch(r) }
                }
            } catch (t: Throwable) {
                App.main.post { if (gen == generation) showError(t) }
            }
        }
        renderChips()
    }

    private fun loadMore() {
        loadingMore = true
        val gen = generation
        val f = filters
        val s = effectiveSort()
        val loc = App.loc
        val offset = items.size
        App.bg.execute {
            val hits = try { App.engine.browse(f, loc, s, offset, pageSize) } catch (t: Throwable) { emptyList() }
            App.main.post {
                if (gen == generation) {
                    items.addAll(hits)
                    if (hits.size < pageSize) endReached = true
                    adapter.notifyDataSetChanged()
                    loadingMore = false
                }
            }
        }
    }

    private fun replaceItems(hits: List<Hit>) {
        items.clear()
        items.addAll(hits)
        adapter.withDistance = App.loc != null
        adapter.notifyDataSetChanged()
        list.setSelection(0)
        if (!list.isInTouchMode && items.isNotEmpty()) list.requestFocus()
    }

    private fun showBrowse(hits: List<Hit>, n: Int) {
        showLoading(false)
        browseMode = true
        endReached = hits.size < pageSize
        total = n
        replaceItems(hits)
        info.text = if (n == 0) "" else if (effectiveSort() == Sort.DISTANCE && filters.radiusKm == 0.0 && App.loc != null) "ממוינים לפי המרחק ממך" + describeFilters()
                    else "$n נקודות עניין" + describeFilters()
        afterResults()
    }

    private fun showSearch(r: SearchResult) {
        showLoading(false)
        browseMode = false
        endReached = true
        total = r.hits.size
        replaceItems(r.hits)
        val sb = StringBuilder()
        if (r.hits.isNotEmpty()) sb.append(if (r.limited) "${r.hits.size}+ תוצאות" else "${r.hits.size} תוצאות")
        val ip = r.interpretation
        if (ip.cityName != null && filters.cityId == 0) sb.append(" · ב").append(ip.cityName)
        if (ip.nearMe) sb.append(" · לפי מרחק")
        if (ip.phone != null) sb.append(" · חיפוש לפי מספר טלפון")
        if (ip.fuzzy) sb.append(" · כולל תוצאות לפי כתיב דומה")
        if (ip.needsLocation) sb.append(" · להצגת הקרובים אליכם יש להפעיל מיקום")
        val applied = App.engine.kosherOf(query, filters).second
        if (applied.active) sb.append(" · ").append(applied.summary()).append(" · הכיסוי חלקי")
        info.text = sb.toString().removePrefix(" · ")
        afterResults()
    }

    private fun describeFilters(): String {
        val parts = ArrayList<String>()
        if (filters.kosher.active) parts.add(filters.kosher.summary())
        App.catalog.cityById[filters.cityId]?.let { parts.add(it.name) } ?: filters.region?.let { parts.add("אזור $it") }
        if (filters.sub != null) parts.add(filters.sub!!) else if (filters.catId != 0) App.catName(filters.catId)?.let { parts.add(it) }
        else if (filters.grpId != 0) App.catName(filters.grpId)?.let { parts.add(it) }
        if (filters.radiusKm > 0) parts.add("עד ${filters.radiusKm.toInt()} ק״מ")
        return if (parts.isEmpty()) "" else " · " + parts.joinToString(" · ")
    }

    private fun afterResults() {
        clearEmpty()
        if (items.isEmpty()) {
            val (plain, applied) = App.engine.kosherOf(query, filters)
            val e = act.emptyState("search", if (applied.active) "אין במאגר מידע כשרות שמתאים לחיפוש" else "לא נמצאו תוצאות", if (applied.active) "מידע כשרות קיים רק לחלק מהעסקים. אפשר לראות את כל העסקים ולברר מולם" else "נסו מילה אחרת, בדקו את הכתיב או הסירו מסננים")
            if (applied.active) e.addView(act.chip("הצגת כל העסקים, ללא סינון כשרות", true) {
                filters = filters.copy(kosher = il.nekudot.core.KosherFilter())
                setText(plain)
                submit(plain, record = false)
            }, lp(WRAP, WRAP).margins(top = act.dp(16)))
            if (!filters.isEmpty) {
                e.addView(act.chip("נקה את כל המסננים", true) { filters = Filters(); runSearch() }, lp(WRAP, WRAP).margins(top = act.dp(16)))
            }
            holder.addView(e, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
            empty = e
        }
        if (!panelOpen) mapBtn.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun showError(t: Throwable) {
        showLoading(false)
        clearEmpty()
        val e = act.emptyState("info", "משהו השתבש", t.message ?: t.javaClass.simpleName)
        holder.addView(e, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
        empty = e
    }

    private fun openMap() {
        val pts = items.map { it.poi }
        if (pts.isNotEmpty()) act.nav.push(MapScreen(pts, null, "תוצאות החיפוש"))
    }

    // ------------------------------------------------------------------------------------ filter chips + sheets
    private fun renderChips() {
        val a = act
        chips.removeAllViews()
        fun add(v: View) { chips.addView(v, lp(WRAP, WRAP).margins(end = a.dp(8))) }
        val city = App.catalog.cityById[filters.cityId]
        val cityLabel = city?.name ?: filters.region?.let { "אזור $it" } ?: "כל הערים"
        add(a.chip(cityLabel, city != null || filters.region != null, "pin") { pickCity() })
        val catLabel = filters.sub ?: App.catName(filters.catId) ?: App.catName(filters.grpId) ?: "כל הקטגוריות"
        add(a.chip(catLabel, filters.catId != 0 || filters.grpId != 0, "grid") { pickGroup() })
        val sortLabel = when (sort) { Sort.RELEVANCE -> "רלוונטיות"; Sort.DISTANCE -> "מרחק"; Sort.NAME -> "שם" }
        add(a.chip("מיון: $sortLabel", sort != Sort.RELEVANCE, "sort") { pickSort() })
        add(a.chip("כשרות", filters.kosher.active) { kosherFilters() })
        val extras = (if (filters.hasPhone) 1 else 0) + (if (filters.radiusKm > 0) 1 else 0) + (if (filters.sub != null) 1 else 0)
        add(a.chip(if (extras > 0) "סינון ($extras)" else "סינון נוסף", extras > 0, "sliders") { moreFilters() })
        if (!filters.isEmpty) add(a.chip("נקה", false, "close") { filters = Filters(); runSearch() })
    }

    private fun apply(f: Filters = filters, s: Sort = sort) {
        filters = f
        sort = s
        submit(input.text.toString(), record = false)
    }

    private fun pickCity() {
        val a = act
        a.showCities(filters.cityId, filters.region, true) { id, region ->
            apply(filters.copy(cityId = id, region = region))
        }
    }

    private fun pickGroup() {
        val a = act
        val s = Sheet(a, "קטגוריה")
        a.optionRow(s, "כל הקטגוריות", null, filters.catId == 0 && filters.grpId == 0, "grid") { apply(filters.copy(catId = 0, grpId = 0, sub = null)) }
        for (g in App.catalog.groups) {
            a.optionRow(s, g.name, g.cnt, filters.grpId == g.id || App.catalog.catById[filters.catId]?.parentId == g.id, g.icon) { pickCategory(g.id) }
        }
        s.show()
    }

    private fun pickCategory(groupId: Int) {
        val a = act
        val g = App.catalog.catById[groupId] ?: return
        val s = Sheet(a, g.name)
        a.optionRow(s, "כל ${g.name}", g.cnt, filters.grpId == groupId && filters.catId == 0, "check") { apply(filters.copy(grpId = groupId, catId = 0, sub = null)) }
        for (c in App.catalog.categoriesOf(groupId)) {
            a.optionRow(s, c.name, c.cnt, filters.catId == c.id, c.icon) { apply(filters.copy(catId = c.id, grpId = 0, sub = null)) }
        }
        s.show()
    }

    private fun pickSort() {
        val a = act
        val s = Sheet(a, "מיון תוצאות")
        a.optionRow(s, "לפי רלוונטיות", null, sort == Sort.RELEVANCE, "star") { apply(s = Sort.RELEVANCE) }
        a.optionRow(s, if (App.loc == null) "לפי מרחק (דורש מיקום)" else "לפי מרחק ממני", null, sort == Sort.DISTANCE, "locate") {
            if (App.loc != null) apply(s = Sort.DISTANCE) else a.withLocation { l ->
                if (l != null) apply(s = Sort.DISTANCE) else Actions.toast(a, "המיקום אינו זמין כרגע")
            }
        }
        a.optionRow(s, "לפי שם (א-ת)", null, sort == Sort.NAME, "list") { apply(s = Sort.NAME) }
        s.show()
    }

    private fun kosherFilters() {
        val a = act
        val sheet = Sheet(a, "סינון כשרות")
        val f = filters.kosher
        fun choose(value: il.nekudot.core.KosherFilter) {
            sheet.dismiss()
            apply(filters.copy(kosher = value))
        }
        sheet.label("הכיסוי חלקי. יש לבדוק את התעודה בסניף. סינון לפי תאריך מבוסס על נתוני המקור ושעון המכשיר.")
        val options = sheet.flow()
        options.addView(a.chip("תעודה עם תוקף שטרם חלף", f.dated) { choose(f.copy(dated = !f.dated, orExpired = false)) })
        options.addView(a.chip("ניקוי מסנני כשרות", false) { choose(il.nekudot.core.KosherFilter()) })
        sheet.label("רמת כשרות")
        val levels = sheet.flow()
        for (x in listOf("רגיל","מהדרין")) levels.addView(a.chip(x, f.level == x) {
            choose(f.copy(level = if (f.level == x) "" else x))
        })

        val types = sheet.flow()
        for (x in listOf("בשרי","חלבי","פרווה")) types.addView(a.chip(x, f.type == x) {
            choose(f.copy(type = if (f.type == x) "" else x))
        })
        sheet.label("כשרות מטעם · לפי דיווח המקור, ללא תאריך תוקף")
        val bodies = sheet.flow()
        for (x in App.engine.kashrut.bodies) {
            bodies.addView(a.chip(x, f.body == x) { choose(f.copy(body = if (f.body == x) "" else x)) })
        }
        sheet.label("מקור המידע · בלי סינון תאריך נכללים גם רישומים ללא תאריך תוקף")
        val sources = sheet.flow()
        for (x in App.engine.kashrut.sources) sources.addView(a.chip(x, f.source == x) {
            choose(f.copy(source = if (f.source == x) "" else x))
        })
        sheet.show()
    }

    private fun moreFilters() {
        val a = act
        val p = Theme.p
        val s = Sheet(a, "סינון נוסף")
        s.label("אפשרויות")
        s.flow().addView(a.chip("סינון כשרות", filters.kosher.active) { s.dismiss(); kosherFilters() })
        val f1 = s.flow()
        f1.addView(a.chip("רק עם טלפון", filters.hasPhone, "phone_call") { s.dismiss(); apply(filters.copy(hasPhone = !filters.hasPhone)) })
        s.label("מרחק ממני")
        val f2 = s.flow()
        if (App.loc == null) {
            f2.addView(a.chip("הפעלת מיקום לסינון לפי מרחק", false, "locate") {
                s.dismiss(); a.withLocation { l -> if (l != null) { renderChips(); moreFilters() } else Actions.toast(a, "המיקום אינו זמין כרגע") }
            })
        } else {
            f2.addView(a.chip("ללא הגבלה", filters.radiusKm == 0.0) { s.dismiss(); apply(filters.copy(radiusKm = 0.0)) })
            for (km in doubleArrayOf(1.0, 2.0, 5.0, 10.0)) {
                f2.addView(a.chip("עד ${km.toInt()} ק״מ", filters.radiusKm == km) { s.dismiss(); apply(filters.copy(radiusKm = km)) })
            }
        }
        if (filters.catId != 0) {
            s.label("תת־קטגוריה")
            val f3 = s.flow()
            val ph = a.tv("טוען…", 13f, p.muted)
            f3.addView(ph)
            val cat = filters.catId
            val city = filters.cityId
            App.bg.execute {
                val subs = try { App.engine.subCategories(cat, city) } catch (t: Throwable) { emptyList() }
                App.main.post {
                    f3.removeAllViews()
                    if (subs.isEmpty()) f3.addView(a.tv("אין תתי־קטגוריות לקטגוריה זו", 13f, p.muted))
                    else {
                        f3.addView(a.chip("הכל", filters.sub == null) { s.dismiss(); apply(filters.copy(sub = null)) })
                        for ((name, n) in subs) f3.addView(a.chip("$name ($n)", filters.sub == name) { s.dismiss(); apply(filters.copy(sub = name)) })
                    }
                }
            }
        }
        s.show()
    }
}
