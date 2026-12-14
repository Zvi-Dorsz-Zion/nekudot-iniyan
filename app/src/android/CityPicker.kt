package il.nekudot.app

import android.app.Dialog
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.widget.*
import il.nekudot.core.Text

private data class Choice(val title: String, val count: Int, val id: Int = 0, val region: String? = null) {
    val key = Text.normalize(title).replace("קריית", "קרית")
}

fun MainActivity.cityList(selected: Int, region: String?, areas: Boolean, pick: (Int, String?) -> Unit): View {
    val p = Theme.p
    val root = col(0)
    root.setBackgroundColor(p.bg)
    root.setPadding(dp(14), dp(4), dp(14), dp(10))
    val input = EditText(this).apply {
        hint = "חיפוש יישוב"
        setTextColor(p.text)
        setHintTextColor(p.muted)
        setSingleLine(true)
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
    }
    root.addView(input, lp(MATCH, dp(50)))
    val cities = App.catalog.cities
    val all = mutableListOf(Choice("כל הערים", App.poiCount))
    if (areas) cities.groupBy { it.region }.forEach { (name, entries) ->
        if (name != null) all.add(Choice("אזור " + name, entries.sumOf { it.cnt }, region = name))
    }
    cities.sortedBy { it.name }.forEach { all.add(Choice(it.name, it.cnt, it.id)) }
    var rows: List<Choice> = all
    val list = ListView(this)
    val empty = tv("לא נמצא יישוב מתאים", 16f, p.muted)
    root.addView(empty, lp().margins(top = dp(8)))
    root.addView(list, lp(MATCH, 0, 1f))
    list.emptyView = empty
    val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val text = convertView as? TextView ?: tv("", 16f, p.text).apply {
                setPadding(dp(12), dp(14), dp(12), dp(14))
                minHeight = dp(52)
            }
            val c = rows[position]
            val on = c.id == selected && c.region == region
            text.text = (if (on) "✓  " else "") + c.title + "  ·  " + c.count
            text.setTextColor(if (on) p.primary else p.text)
            text.setBackgroundColor(if (on) p.primarySoft else p.surface)
            return text
        }
    }
    list.adapter = adapter
    list.setOnItemClickListener { _, _, i, _ -> rows.getOrNull(i)?.let { pick(it.id, it.region) } }
    input.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) {
            val key = Text.normalize(s.toString()).replace("קריית", "קרית")
            rows = if (key.isBlank()) all else all.filter { key in it.key }.sortedBy { !it.key.startsWith(key) }
            adapter.notifyDataSetChanged()
            list.setSelection(0)
        }
    })
    return root
}

fun MainActivity.showCities(selected: Int, region: String?, areas: Boolean, pick: (Int, String?) -> Unit) {
    val dialog = Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar)
    val box = col(0)
    box.layoutDirection = View.LAYOUT_DIRECTION_RTL
    box.setBackgroundColor(Theme.p.bg)
    val header = row(8)
    header.addView(tv(if (areas) "בחירת יישוב או אזור" else "בחירת יישוב", 18f, Theme.p.text, 2), lp(0, WRAP, 1f))
    header.addView(circleButton("close", 40, Theme.p.surface2, Theme.p.text, "סגירה") { dialog.dismiss() })
    box.addView(header)
    box.addView(cityList(selected, region, areas) { id, r -> dialog.dismiss(); pick(id, r) }, lp(MATCH, 0, 1f))
    dialog.setContentView(box)
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    dialog.show()
    dialog.window?.setLayout(MATCH, (resources.displayMetrics.heightPixels * 0.86f).toInt())
}