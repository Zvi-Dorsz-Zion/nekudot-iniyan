package il.nekudot.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.GestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import il.nekudot.core.Geo
import il.nekudot.core.LatLng
import il.nekudot.core.Poi

class MapPoint(val id: Int, val lat: Double, val lng: Double, val label: String, val color: Int)

/**
 * Offline "points map": businesses are drawn at their real coordinates (Web-Mercator projection) over a metric grid
 * with a scale bar. There is no street basemap because the app ships no map tiles - real navigation hands over to Waze / Google Maps.
 */
class PointsMapView(ctx: Context, private val interactive: Boolean) : View(ctx) {
    var points: List<MapPoint> = emptyList()
        set(v) { field = v; invalidate() }
    var user: LatLng? = null
        set(v) { field = v; invalidate() }
    var selectedId: Int = -1
        set(v) { field = v; invalidate() }
    var onPick: ((MapPoint) -> Unit)? = null
    var onClick: (() -> Unit)? = null

    private val d = ctx.resources.displayMetrics.density
    private var cx = 0.5
    private var cy = 0.5
    private var zoom = 14.0
    private var pending: (() -> Unit)? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init {
        tp.typeface = Fonts.medium
        tp.textSize = 12.5f * d
    }

    private fun ws() = 256.0 * Math.pow(2.0, zoom) * d
    private fun wx(lng: Double) = (lng + 180.0) / 360.0
    private fun wy(lat: Double): Double {
        val s = Math.sin(Math.toRadians(lat.coerceIn(-85.0, 85.0)))
        return 0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)
    }
    private fun latOf(y: Double) = Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * y))))
    private fun lngOf(x: Double) = x * 360.0 - 180.0
    private fun sx(lng: Double) = (wx(lng) - cx) * ws() + width / 2.0
    private fun sy(lat: Double) = (wy(lat) - cy) * ws() + height / 2.0

    fun centerOn(lat: Double, lng: Double, z: Double = zoom) {
        cx = wx(lng); cy = wy(lat); zoom = z.coerceIn(8.0, 19.0); invalidate()
    }

    /** centre on a business and zoom so that its closest neighbours are still visible */
    fun fit(lat: Double, lng: Double) {
        val run = {
            var far = 0.0
            for (p in points) {
                val dm = Geo.distanceM(lat, lng, p.lat, p.lng)
                if (dm <= 1500.0 && dm > far) far = dm
            }
            val minSide = Math.max(1, Math.min(width, height)) / d
            // metres per dp at zoom z = 40075017*cos(lat)/(256*2^z)
            val target = if (far <= 0.0) 16.0 else {
                val mPerDp = far / (minSide * 0.38)
                Math.log(40075017.0 * Math.cos(Math.toRadians(lat)) / (256.0 * mPerDp)) / Math.log(2.0)
            }
            centerOn(lat, lng, target.coerceIn(13.0, 17.0))
        }
        if (width > 0) run() else pending = run
    }

    fun fitAll() {
        val run = {
            if (points.isNotEmpty()) {
                var minLa = 90.0; var maxLa = -90.0; var minLo = 180.0; var maxLo = -180.0
                for (p in points) { minLa = Math.min(minLa, p.lat); maxLa = Math.max(maxLa, p.lat); minLo = Math.min(minLo, p.lng); maxLo = Math.max(maxLo, p.lng) }
                val wxSpan = Math.max(1e-7, wx(maxLo) - wx(minLo))
                val wySpan = Math.max(1e-7, wy(minLa) - wy(maxLa))
                val availW = Math.max(1.0, (width - 96 * d).toDouble())
                val availH = Math.max(1.0, (height - 140 * d).toDouble())
                val zx = Math.log(availW / (256.0 * d * wxSpan)) / Math.log(2.0)
                val zy = Math.log(availH / (256.0 * d * wySpan)) / Math.log(2.0)
                centerOn((minLa + maxLa) / 2, (minLo + maxLo) / 2, Math.min(Math.min(zx, zy), 17.0))
            }
        }
        if (width > 0) run() else pending = run
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w > 0) { pending?.invoke(); pending = null }
    }

    private fun zoomAt(x: Float, y: Float, dz: Double) {
        val w = width / 2.0
        val h = height / 2.0
        val s1 = ws()
        val fx = cx + (x - w) / s1
        val fy = cy + (y - h) / s1
        zoom = (zoom + dz).coerceIn(8.0, 19.0)
        val s2 = ws()
        cx = fx - (x - w) / s2
        cy = fy - (y - h) / s2
        invalidate()
    }

    fun zoomBy(dz: Double) = zoomAt(width / 2f, height / 2f, dz)

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            val s = ws()
            cx += dx / s
            cy += dy / s
            invalidate()
            return true
        }
        override fun onSingleTapUp(e: MotionEvent): Boolean { pick(e.x, e.y); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { zoomAt(e.x, e.y, 1.0); return true }
    })
    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomAt(detector.focusX, detector.focusY, Math.log(detector.scaleFactor.toDouble()) / Math.log(2.0))
            return true
        }
    })

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!interactive) {
            if (e.action == MotionEvent.ACTION_UP) onClick?.invoke()
            return true
        }
        parent?.requestDisallowInterceptTouchEvent(true)
        scaler.onTouchEvent(e)
        if (!scaler.isInProgress) gestures.onTouchEvent(e)
        return true
    }

    private fun pick(x: Float, y: Float) {
        var best: MapPoint? = null
        var bd = 34.0 * d
        for (p in points) {
            val dd = Math.hypot(sx(p.lng) - x, sy(p.lat) - y)
            if (dd < bd) { bd = dd; best = p }
        }
        if (best != null) { selectedId = best.id; onPick?.invoke(best) }
    }

    private fun niceStep(m: Double): Double {
        val steps = doubleArrayOf(10.0, 20.0, 50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0, 20000.0, 50000.0, 100000.0)
        for (s in steps) if (s >= m) return s
        return steps.last()
    }

    override fun onDraw(c: Canvas) {
        val p = Theme.p
        c.drawColor(p.surface2)
        val w = width.toFloat()
        val h = height.toFloat()
        val latC = latOf(cy)
        val mPerPx = 40075016.686 * Math.cos(Math.toRadians(latC)) / ws()
        // ---- metric grid
        val stepM = niceStep(95.0 * d * mPerPx)
        val dLat = stepM / 110574.0
        val dLng = stepM / (111320.0 * Math.cos(Math.toRadians(latC)))
        val topLat = latOf(cy - (h / 2.0) / ws())
        val botLat = latOf(cy + (h / 2.0) / ws())
        val leftLng = lngOf(cx - (w / 2.0) / ws())
        val rightLng = lngOf(cx + (w / 2.0) / ws())
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = blend(p.surface2, p.text, if (p.dark) 0.10f else 0.07f)
        var la = Math.floor(botLat / dLat) * dLat
        var n = 0
        while (la <= topLat + dLat && n++ < 80) { val y = sy(la).toFloat(); c.drawLine(0f, y, w, y, paint); la += dLat }
        var lo = Math.floor(leftLng / dLng) * dLng
        n = 0
        while (lo <= rightLng + dLng && n++ < 80) { val x = sx(lo).toFloat(); c.drawLine(x, 0f, x, h, paint); lo += dLng }
        // ---- business points (selected last)
        paint.style = Paint.Style.FILL
        var sel: MapPoint? = null
        val r = (if (points.size > 150) 5.0f else 7.0f) * d
        for (pt in points) {
            val x = sx(pt.lng).toFloat()
            val y = sy(pt.lat).toFloat()
            if (x < -20 || y < -20 || x > w + 20 || y > h + 20) continue
            if (pt.id == selectedId) { sel = pt; continue }
            paint.style = Paint.Style.FILL
            paint.color = p.surface
            c.drawCircle(x, y, r + 2 * d, paint)
            paint.color = pt.color
            c.drawCircle(x, y, r, paint)
        }
        // ---- user location
        val u = user
        if (u != null) {
            val x = sx(u.lng).toFloat()
            val y = sy(u.lat).toFloat()
            paint.style = Paint.Style.FILL
            paint.color = 0x332979FF
            c.drawCircle(x, y, 18 * d, paint)
            paint.color = Color.WHITE
            c.drawCircle(x, y, 8 * d, paint)
            paint.color = 0xFF2979FF.toInt()
            c.drawCircle(x, y, 5.5f * d, paint)
        }
        // ---- selected point + label
        if (sel != null) {
            val x = sx(sel.lng).toFloat()
            val y = sy(sel.lat).toFloat()
            paint.style = Paint.Style.FILL
            paint.color = p.surface
            c.drawCircle(x, y, 15 * d, paint)
            paint.color = sel.color
            c.drawCircle(x, y, 11 * d, paint)
            paint.color = Color.WHITE
            c.drawCircle(x, y, 4 * d, paint)
            val label = TextUtils.ellipsize(sel.label, tp, Math.min(w - 40 * d, 220 * d), TextUtils.TruncateAt.END).toString()
            val tw = tp.measureText(label)
            val bw = tw + 22 * d
            val bh = 30 * d
            var bx = x - bw / 2
            bx = Math.max(8 * d, Math.min(bx, w - bw - 8 * d))
            var by = y - 22 * d - bh
            if (by < 6 * d) by = y + 22 * d
            val rect = RectF(bx, by, bx + bw, by + bh)
            paint.color = p.surface
            c.drawRoundRect(rect, 12 * d, 12 * d, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.2f * d
            paint.color = p.outline
            c.drawRoundRect(rect, 12 * d, 12 * d, paint)
            tp.color = p.text
            c.drawText(label, bx + 11 * d, by + bh / 2 - (tp.descent() + tp.ascent()) / 2, tp)
        }
        // ---- scale bar
        val barM = niceStep(80.0 * d * mPerPx).let { if (it / mPerPx > 130 * d) it / 2 else it }
        val barPx = (barM / mPerPx).toFloat()
        val bx0 = 14 * d
        val by0 = h - 16 * d
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.2f * d
        paint.color = p.text
        path.reset()
        path.moveTo(bx0, by0 - 6 * d); path.lineTo(bx0, by0); path.lineTo(bx0 + barPx, by0); path.lineTo(bx0 + barPx, by0 - 6 * d)
        c.drawPath(path, paint)
        tp.color = p.text
        tp.textSize = 11.5f * d
        val lab = if (barM >= 1000) "${(barM / 1000).toInt()} ק״מ" else "${barM.toInt()} מ׳"
        c.drawText(lab, bx0 + 4 * d, by0 - 9 * d, tp)
        tp.textSize = 12.5f * d
    }
}

class MapScreen(private val pois: List<Poi>, private val focus: Poi?, private val title: String) : Screen() {
    private lateinit var map: PointsMapView
    private lateinit var card: LinearLayout
    private val byId = HashMap<Int, Poi>()

    override fun build(): View {
        val a = act
        val p = Theme.p
        val root = a.col(0)
        root.setBackgroundColor(p.bg)
        root.addView(a.simpleTopBar(title, Triple("locate", "המיקום שלי") { goToMe() }))
        val frame = FrameLayout(a)
        map = PointsMapView(a, true)
        for (x in pois) byId[x.id] = x
        map.points = pois.map { MapPoint(it.id, it.lat, it.lng, it.name, App.colorOf(it.grpId)) }
        map.user = App.loc
        frame.addView(map, FrameLayout.LayoutParams(MATCH, MATCH))
        if (focus != null) { map.selectedId = focus.id; map.centerOn(focus.lat, focus.lng, 15.0) } else map.fitAll()

        val zoom = a.col(0)
        zoom.addView(a.circleButton("plus", 46, p.surface, p.text, "הגדלה") { map.zoomBy(1.0) }, lp(a.dp(46), a.dp(46)))
        zoom.addView(a.circleButton("minus", 46, p.surface, p.text, "הקטנה") { map.zoomBy(-1.0) }, lp(a.dp(46), a.dp(46)).margins(top = a.dp(10)))
        frame.addView(zoom, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.END or Gravity.CENTER_VERTICAL).also { it.marginEnd = a.dp(12) })

        card = a.col(14)
        card.card(a, p.surface, 20)
        card.visibility = View.GONE
        frame.addView(card, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).also {
            it.leftMargin = a.dp(12); it.rightMargin = a.dp(12); it.bottomMargin = a.dp(14)
        })
        map.onPick = { pt -> byId[pt.id]?.let { showCard(it) } }
        if (focus != null) showCard(focus)
        root.addView(frame, lp(MATCH, 0, 1f))
        return root
    }

    private fun showCard(poi: Poi) {
        val a = act
        val p = Theme.p
        card.removeAllViews()
        card.visibility = View.VISIBLE
        card.addView(a.tv(poi.name, 17f, p.text, 2, 2))
        val meta = listOfNotNull(App.catName(poi.catId), App.cityName(poi.cityId)).joinToString(" · ")
        card.addView(a.tv(meta, 13f, p.muted, 0, 1), lp().margins(top = a.dp(3)))
        val loc = App.loc
        if (loc != null) card.addView(a.tv(Geo.formatDistance(Geo.distanceM(loc.lat, loc.lng, poi.lat, poi.lng)) + " ממך", 13f, p.primary, 1), lp().margins(top = a.dp(3)))
        val r = a.row()
        r.addView(a.chip("פרטים", true, "info") { a.openPoi(poi.id) }, lp(WRAP, WRAP).margins(end = a.dp(8)))
        r.addView(a.chip("ניווט", false, "navigation") { Actions.navigate(a, poi) })
        card.addView(r, lp().margins(top = a.dp(10)))
    }

    private fun goToMe() {
        val a = act
        a.withLocation { l ->
            if (l == null) Actions.toast(a, "המיקום אינו זמין כרגע") else { map.user = l; map.centerOn(l.lat, l.lng, 15.0) }
        }
    }
}
