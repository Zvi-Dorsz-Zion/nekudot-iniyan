package il.nekudot.app

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

class Palette(
    val dark: Boolean, val bg: Int, val surface: Int, val surface2: Int, val text: Int, val muted: Int, val primary: Int,
    val onPrimary: Int, val primarySoft: Int, val accent: Int, val outline: Int, val danger: Int
)

object Theme {
    val light = Palette(
        false, 0xFFF6F4EF.toInt(), 0xFFFFFFFF.toInt(), 0xFFEDE9DF.toInt(), 0xFF1B2A2F.toInt(), 0xFF66777D.toInt(), 0xFF0B5D6B.toInt(),
        0xFFFFFFFF.toInt(), 0xFFD9EEF1.toInt(), 0xFFC8923B.toInt(), 0xFFE3DFD4.toInt(), 0xFFB3261E.toInt()
    )
    val night = Palette(
        true, 0xFF0E1416.toInt(), 0xFF162023.toInt(), 0xFF1F2D31.toInt(), 0xFFE8EEF0.toInt(), 0xFF93A4AA.toInt(), 0xFF5CC4D4.toInt(),
        0xFF00363D.toInt(), 0xFF173A41.toInt(), 0xFFE0B25C.toInt(), 0xFF2B3A3F.toInt(), 0xFFFFB4AB.toInt()
    )
    var p: Palette = light

    private val groupColors = intArrayOf(
        0xFFE4572E.toInt(), 0xFF7B6CF6.toInt(), 0xFFC8923B.toInt(), 0xFF2E86AB.toInt(), 0xFF2BA84A.toInt(), 0xFF5C6BC0.toInt(),
        0xFF8D6E63.toInt(), 0xFF546E7A.toInt(), 0xFFD81B60.toInt(), 0xFFFB8C00.toInt(), 0xFF0B8A9B.toInt(), 0xFF8D6E63.toInt(), 0xFF78909C.toInt()
    )

    fun groupColor(i: Int): Int = groupColors[((i % groupColors.size) + groupColors.size) % groupColors.size]

    /** light tinted background for an icon bubble of the given accent colour */
    fun soft(c: Int): Int = blend(c, p.surface, if (p.dark) 0.80f else 0.86f)
    fun accentFor(c: Int): Int = if (p.dark) blend(c, Color.WHITE, 0.25f) else c
}

fun blend(a: Int, b: Int, t: Float): Int {
    val r = (Color.red(a) * (1 - t) + Color.red(b) * t).toInt()
    val g = (Color.green(a) * (1 - t) + Color.green(b) * t).toInt()
    val bl = (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt()
    return Color.rgb(r, g, bl)
}

object Fonts {
    var regular: Typeface = Typeface.DEFAULT
    var medium: Typeface = Typeface.DEFAULT
    var bold: Typeface = Typeface.DEFAULT_BOLD

    fun load(ctx: Context) {
        try {
            regular = Typeface.createFromAsset(ctx.assets, "fonts/Rubik-Regular.ttf")
            medium = Typeface.createFromAsset(ctx.assets, "fonts/Rubik-Medium.ttf")
            bold = Typeface.createFromAsset(ctx.assets, "fonts/Rubik-Bold.ttf")
        } catch (t: Throwable) {
            regular = Typeface.DEFAULT
            medium = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            bold = Typeface.DEFAULT_BOLD
        }
    }
}

fun Context.dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dp(v: Int): Int = dp(v.toFloat())

fun shape(color: Int, radius: Float = 0f, stroke: Int = 0, strokeW: Int = 0, oval: Boolean = false): GradientDrawable {
    val g = GradientDrawable()
    if (oval) g.shape = GradientDrawable.OVAL
    g.setColor(color)
    g.cornerRadius = radius
    if (strokeW > 0) g.setStroke(strokeW, stroke)
    return g
}

fun ripple(base: Drawable?, radius: Float = 0f, oval: Boolean = false): Drawable {
    return Compat.pressed(base, radius, oval)
}

/** rounded, pressable surface */
fun View.card(ctx: Context, color: Int = Theme.p.surface, radiusDp: Int = 16, stroke: Boolean = true) {
    val r = ctx.dp(radiusDp).toFloat()
    background = ripple(shape(color, r, Theme.p.outline, if (stroke) 1 else 0), r)
}

fun Context.tv(text: CharSequence?, sp: Float = 14f, color: Int = Theme.p.text, style: Int = 0, lines: Int = 0, ltr: Boolean = false): TextView {
    val t = TextView(this)
    t.text = text
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    t.setTextColor(color)
    t.typeface = when (style) { 1 -> Fonts.medium; 2 -> Fonts.bold; else -> Fonts.regular }
    if (lines > 0) {
        t.maxLines = lines
        t.ellipsize = TextUtils.TruncateAt.END
    }
    t.includeFontPadding = false
    t.setLineSpacing(0f, 1.18f)
    t.textDirection = if (ltr) View.TEXT_DIRECTION_LTR else View.TEXT_DIRECTION_FIRST_STRONG_RTL
    t.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    return t
}

object Icons {
    private val ids = HashMap<String, Int>()
    fun id(ctx: Context, key: String): Int = ids.getOrPut(key) {
        val prefix = if (Compat.modern) "ic_" else "legacy_ic_"
        var i = ctx.resources.getIdentifier(prefix + key.replace('-', '_'), "drawable", ctx.packageName)
        if (i == 0) i = ctx.resources.getIdentifier(prefix + "pin", "drawable", ctx.packageName)
        i
    }
}

fun Context.iconDrawable(key: String, tint: Int): Drawable? {
    return try { Compat.drawable(this, Icons.id(this, key), tint) }
    catch (_: android.content.res.Resources.NotFoundException) { null }
}

fun Context.iconView(key: String, sizeDp: Int, tint: Int): ImageView {
    val iv = ImageView(this)
    iv.setImageDrawable(iconDrawable(key, tint))
    iv.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    iv.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    return iv
}

fun lp(w: Int = MATCH, h: Int = WRAP, weight: Float = 0f): LinearLayout.LayoutParams = LinearLayout.LayoutParams(w, h, weight)

fun LinearLayout.LayoutParams.margins(start: Int = 0, top: Int = 0, end: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
    marginStart = start
    marginEnd = end
    topMargin = top
    bottomMargin = bottom
    return this
}

fun Context.col(padDp: Int = 0): LinearLayout {
    val l = LinearLayout(this)
    l.orientation = LinearLayout.VERTICAL
    l.setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp))
    return l
}

fun Context.row(padDp: Int = 0): LinearLayout {
    val l = LinearLayout(this)
    l.orientation = LinearLayout.HORIZONTAL
    l.gravity = Gravity.CENTER_VERTICAL
    l.setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp))
    return l
}

fun Context.spacer(hDp: Int): View {
    val v = View(this)
    v.layoutParams = LinearLayout.LayoutParams(MATCH, dp(hDp))
    return v
}

fun Context.divider(): View {
    val v = View(this)
    v.setBackgroundColor(Theme.p.outline)
    v.layoutParams = LinearLayout.LayoutParams(MATCH, 1)
    return v
}

fun Context.circleButton(icon: String, sizeDp: Int, bg: Int, tint: Int, desc: String, onClick: () -> Unit): FrameLayout {
    val f = FrameLayout(this)
    f.background = ripple(shape(bg, 0f, oval = true), 0f, oval = true)
    val iv = iconView(icon, (sizeDp * 0.5f).toInt(), tint)
    iv.layoutParams = FrameLayout.LayoutParams(dp((sizeDp * 0.5f).toInt()), dp((sizeDp * 0.5f).toInt()), Gravity.CENTER)
    f.addView(iv)
    f.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    f.contentDescription = desc
    f.isClickable = true
    f.keyTarget()
    f.setOnClickListener { onClick() }
    return f
}

fun Context.chip(label: String, selected: Boolean, icon: String? = null, onClick: (() -> Unit)? = null): LinearLayout {
    val p = Theme.p
    val l = row()
    l.setPadding(dp(12), dp(8), dp(12), dp(8))
    val r = dp(18).toFloat()
    val bg = if (selected) shape(p.primarySoft, r, p.primary, 2) else shape(p.surface, r, p.outline, 1)
    l.background = ripple(bg, r)
    val fg = if (selected) p.primary else p.text
    if (icon != null) l.addView(iconView(icon, 16, fg), lp(dp(16), dp(16)).margins(end = dp(6)))
    l.addView(tv(label, 13f, fg, if (selected) 1 else 0, 1))
    if (onClick != null) {
        l.isClickable = true
        l.keyTarget()
        l.setOnClickListener { onClick() }
    }
    return l
}

fun Context.sectionTitle(title: String, actionLabel: String? = null, onAction: (() -> Unit)? = null): LinearLayout {
    val r = row()
    r.addView(tv(title, 17f, Theme.p.text, 2), lp(0, WRAP, 1f))
    if (actionLabel != null) {
        val a = tv(actionLabel, 13f, Theme.p.primary, 1)
        a.setPadding(dp(8), dp(6), dp(8), dp(6))
        a.keyTarget()
        a.setOnClickListener { onAction?.invoke() }
        r.addView(a)
    }
    return r
}

/** Wraps children into rows (RTL aware). */
class FlowLayout(ctx: Context) : ViewGroup(ctx) {
    var hGap = 0
    var vGap = 0

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val maxW = MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            c.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val cw = c.measuredWidth
            val ch = c.measuredHeight
            if (x > 0 && x + cw > maxW) { y += rowH + vGap; x = 0; rowH = 0 }
            x += cw + hGap
            rowH = Math.max(rowH, ch)
        }
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), y + rowH + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        val maxW = width - paddingLeft - paddingRight
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        var x = 0
        var y = 0
        var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            val cw = c.measuredWidth
            val ch = c.measuredHeight
            if (x > 0 && x + cw > maxW) { y += rowH + vGap; x = 0; rowH = 0 }
            val left = if (rtl) width - paddingRight - x - cw else paddingLeft + x
            c.layout(left, paddingTop + y, left + cw, paddingTop + y + ch)
            x += cw + hGap
            rowH = Math.max(rowH, ch)
        }
    }
}

/** caps the height of its single child (used by bottom sheets) */
class MaxHeightFrame(ctx: Context, private val maxPx: Int) : FrameLayout(ctx) {
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val h = MeasureSpec.getSize(heightSpec)
        val cap = if (h > 0) Math.min(h, maxPx) else maxPx
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
    }
}

/** modal bottom sheet with a title and scrollable content */
class Sheet(private val ctx: Context, title: String) : Dialog(ctx, Compat.dialogTheme) {
    val content: LinearLayout = ctx.col(0)

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val p = Theme.p
        val r = ctx.dp(24).toFloat()
        val sheet = ctx.col(0)
        sheet.background = shape(p.surface, 0f).also { it.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        val handle = View(ctx)
        handle.background = shape(p.outline, ctx.dp(2).toFloat())
        sheet.addView(handle, lp(ctx.dp(36), ctx.dp(4)).also { it.gravity = Gravity.CENTER_HORIZONTAL; it.topMargin = ctx.dp(8) })
        val head = ctx.row()
        head.setPadding(ctx.dp(20), ctx.dp(12), ctx.dp(12), ctx.dp(8))
        head.addView(ctx.tv(title, 18f, p.text, 2), lp(0, WRAP, 1f))
        head.addView(ctx.circleButton("close", 36, p.surface2, p.text, "סגירה") { dismiss() })
        sheet.addView(head)
        val scroll = ScrollView(ctx)
        content.setPadding(ctx.dp(20), ctx.dp(4), ctx.dp(20), ctx.dp(20))
        scroll.addView(content, FrameLayout.LayoutParams(MATCH, WRAP))
        sheet.addView(scroll, lp(MATCH, WRAP))
        val frame = MaxHeightFrame(ctx, (ctx.resources.displayMetrics.heightPixels * 0.86f).toInt())
        frame.addView(sheet, FrameLayout.LayoutParams(MATCH, WRAP))
        frame.layoutDirection = View.LAYOUT_DIRECTION_RTL
        setContentView(frame)
        window?.let {
            it.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            it.setGravity(Gravity.BOTTOM)
            it.setLayout(MATCH, WRAP)
            it.setDimAmount(0.5f)
        }
        setCanceledOnTouchOutside(true)
    }

    fun label(text: String): TextView {
        val t = ctx.tv(text, 13f, Theme.p.muted, 1)
        content.addView(t, lp().margins(top = ctx.dp(14), bottom = ctx.dp(8)))
        return t
    }

    fun flow(): FlowLayout {
        val f = FlowLayout(ctx)
        f.hGap = ctx.dp(8)
        f.vGap = ctx.dp(8)
        content.addView(f, lp())
        return f
    }
}

fun Context.hScroll(inner: LinearLayout): HorizontalScrollView {
    val h = HorizontalScrollView(this)
    h.isHorizontalScrollBarEnabled = false
    h.overScrollMode = View.OVER_SCROLL_NEVER
    h.addView(inner, FrameLayout.LayoutParams(WRAP, WRAP))
    return h
}

fun View.keyTarget() {
    isFocusable = true
    val normal = background
    val pad = intArrayOf(paddingLeft,paddingTop,paddingRight,paddingBottom)
    background = android.graphics.drawable.StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused),
            android.graphics.drawable.LayerDrawable(arrayOf(
                normal?.constantState?.newDrawable()?.mutate() ?: android.graphics.drawable.ColorDrawable(0),
                shape(0x224488FF, context.dp(9).toFloat(), if (Theme.p.dark) 0xFFFFCC55.toInt() else 0xFF2262D3.toInt(), context.dp(3)))))
        addState(intArrayOf(), normal ?: android.graphics.drawable.ColorDrawable(0))
    }
    setPadding(pad[0],pad[1],pad[2],pad[3])
}
