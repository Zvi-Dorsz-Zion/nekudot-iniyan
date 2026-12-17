package il.nekudot.app

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import il.nekudot.core.LatLng
import java.util.Locale

abstract class Screen {
    lateinit var act: MainActivity
    var view: View? = null
    abstract fun build(): View
    open fun onShown() {}
    /** return true when the back press was consumed */
    open fun onBack(): Boolean = false
    open fun onDestroy() {}
    open fun onLocation() {}
}

class Nav(private val host: FrameLayout, private val act: MainActivity) {
    private val stack = ArrayList<Screen>()
    val current: Screen? get() = stack.lastOrNull()
    val depth: Int get() = stack.size

    fun push(s: Screen, animate: Boolean = true) {
        s.act = act
        val v = s.build()
        s.view = v
        val prev = stack.lastOrNull()
        stack.add(s)
        host.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        if (animate && prev != null) {
            v.alpha = 0f
            v.translationX = -act.dp(36).toFloat()
            v.animate().alpha(1f).translationX(0f).setDuration(190).withEndAction { prev.view?.visibility = View.GONE }.start()
        } else {
            prev?.view?.visibility = View.GONE
        }
        s.onShown()
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        val s = stack.removeAt(stack.size - 1)
        val below = stack.last()
        below.view?.visibility = View.VISIBLE
        act.hideKeyboard()
        val v = s.view
        if (v != null) {
            v.animate().alpha(0f).translationX(-act.dp(36).toFloat()).setDuration(150).withEndAction {
                host.removeView(v)
                s.onDestroy()
            }.start()
        } else s.onDestroy()
        below.onShown()
        return true
    }

    /** re-create every screen (after a theme change); the screens keep their state */
    fun rebuildAll() {
        host.removeAllViews()
        for ((i, s) in stack.withIndex()) {
            val v = s.build()
            s.view = v
            host.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            if (i != stack.size - 1) v.visibility = View.GONE
        }
        stack.lastOrNull()?.onShown()
    }
}

class MainActivity : Activity() {
    lateinit var host: FrameLayout
    lateinit var nav: Nav
    private var booted = false

    override fun attachBaseContext(base: Context) {
        val he = Locale("he", "IL")
        Locale.setDefault(he)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(he)
        cfg.setLayoutDirection(he)
        super.attachBaseContext(base.createConfigurationContext(cfg))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        App.prepare(this)
        Fonts.load(this)
        host = FrameLayout(this)
        host.layoutDirection = View.LAYOUT_DIRECTION_RTL
        setContentView(host)
        nav = Nav(host, this)
        applyTheme()
        if (App.ready) { showHome() } else { showSplash(); boot() }
    }

    fun isDark(): Boolean = when (App.prefs.themeMode) {
        1 -> false
        2 -> true
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    @Suppress("DEPRECATION")
    fun applyTheme() {
        val dark = isDark()
        Theme.p = if (dark) Theme.night else Theme.light
        val p = Theme.p
        if (Compat.modern) Api21.bars(window, p)
        host.setBackgroundColor(p.bg)
    }

    fun setThemeMode(mode: Int) {
        App.prefs.themeMode = mode
        applyTheme()
        nav.rebuildAll()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (booted && App.prefs.themeMode == 0) {
            val wasDark = Theme.p.dark
            if (isDark() != wasDark) { applyTheme(); nav.rebuildAll() }
        }
    }

    private fun showSplash() {
        val p = Theme.p
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        val logo = FrameLayout(this)
        logo.background = shape(p.primary, dp(26).toFloat())
        logo.addView(iconView("pin", 38, p.onPrimary), FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))
        box.addView(logo, LinearLayout.LayoutParams(dp(84), dp(84)))
        box.addView(tv("נקודות עניין", 26f, p.text, 2), lp(WRAP, WRAP).margins(top = dp(18)))
        val status = tv("מכין את המאגר המקומי…", 14f, p.muted)
        status.tag = "status"
        box.addView(status, lp(WRAP, WRAP).margins(top = dp(10)))
        box.tag = "splash"
        host.addView(box, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun boot() {
        val status = host.findViewWithTag<TextView>("status")
        App.bg.execute {
            try {
                App.boot(this) { pct -> App.main.post { status?.text = "מתקין את המאגר המקומי… $pct%" } }
                App.main.post { showHome() }
            } catch (t: Throwable) {
                App.main.post { showBootError(t) }
            }
        }
    }

    private fun showBootError(t: Throwable) {
        val p = Theme.p
        host.removeAllViews()
        val box = col(24)
        box.gravity = Gravity.CENTER
        box.addView(tv("לא ניתן היה לטעון את המאגר", 20f, p.text, 2))
        box.addView(tv((t.message ?: t.javaClass.simpleName), 13f, p.muted, ltr = true), lp().margins(top = dp(10)))
        val retry = chip("נסה שוב", true) { host.removeAllViews(); showSplash(); boot() }
        box.addView(retry, lp(WRAP, WRAP).margins(top = dp(16)))
        host.addView(box, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun showHome() {
        host.removeAllViews()
        booted = true
        nav.push(HomeScreen(), animate = false)
        handleAssistant()
        if (Locator.has(this)) Locator.refresh(this) { nav.current?.onLocation() }
    }

    override fun onNewIntent(incoming: android.content.Intent) {
        super.onNewIntent(incoming)
        setIntent(incoming)
        if (booted) handleAssistant()
    }

    private fun handleAssistant() {
        if (intent.action != "il.ozerishi.action.OPEN_ITEM") return
        val uid = try { intent.getStringExtra("id")?.removePrefix("poi/")?.toLongOrNull() } catch (_: Exception) { null }
        intent.action = null
        App.bg.execute {
            val poi = try { uid?.let { App.engine.poisByUids(listOf(it))[it] } } catch (_: Exception) { null }
            App.main.post {
                if (!isFinishing && !isDestroyed) {
                    if (poi == null) Actions.toast(this, "העסק לא נמצא") else openPoi(poi.id)
                }
            }
        }
    }

    fun openPoi(id: Int) { nav.push(DetailScreen(id)) }

    fun hideKeyboard() {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow((currentFocus ?: host).windowToken, 0)
        } catch (t: Throwable) {}
    }

    fun showKeyboard(v: View) {
        try {
            v.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
        } catch (t: Throwable) {}
    }

    private var pendingLocation: ((LatLng?) -> Unit)? = null

    /** asks for the optional location permission (if needed) and delivers the position; the app works without it */
    fun withLocation(then: (LatLng?) -> Unit) {
        if (Locator.has(this)) {
            Locator.refresh(this) { then(it) }
        } else if (Build.VERSION.SDK_INT >= 23) {
            pendingLocation = then
            Api23.request(this)
        } else {
            Actions.toast(this, "אין הרשאת מיקום. אפשר לבחור יישוב ידנית")
            then(null)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != Locator.REQ) return
        val cb = pendingLocation
        pendingLocation = null
        if (grantResults.any { it == android.content.pm.PackageManager.PERMISSION_GRANTED }) {
            Locator.refresh(this) { l -> nav.current?.onLocation(); cb?.invoke(l) }
        } else {
            Actions.toast(this, "ללא הרשאת מיקום אפשר להמשיך להשתמש באפליקציה כרגיל")
            cb?.invoke(null)
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (nav.current?.onBack() == true) return
        if (!nav.pop()) super.onBackPressed()
    }
}
