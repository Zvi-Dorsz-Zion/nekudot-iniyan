package il.nekudot.app

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.view.View
import android.view.ViewOutlineProvider
import android.view.Window
import android.widget.ProgressBar

/** Keep post-KitKat classes out of the Dalvik verification path. */
internal object Compat {
    val modern = Build.VERSION.SDK_INT >= 21
    val dialogTheme = if (modern) android.R.style.Theme_Material_Dialog_NoActionBar
                      else android.R.style.Theme_Holo_Dialog_NoActionBar

    @Suppress("DEPRECATION")
    fun drawable(ctx: Context, id: Int, tint: Int): Drawable? {
        if (modern) return Api21.drawable(ctx, id, tint)
        return ctx.resources.getDrawable(id)?.mutate()?.apply {
            setColorFilter(tint, PorterDuff.Mode.SRC_IN)
        }
    }

    fun pressed(base: Drawable?, radius: Float, oval: Boolean): Drawable {
        val c = if (Theme.p.dark) 0x33FFFFFF else 0x1F000000
        if (modern) return Api21.ripple(base, radius, oval, c)
        val normal = base ?: ColorDrawable(Color.TRANSPARENT)
        val copy = normal.constantState?.newDrawable()?.mutate() ?: normal
        val down = LayerDrawable(arrayOf(copy, shape(c, radius, oval = oval)))
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), down)
            addState(intArrayOf(android.R.attr.state_focused), down)
            addState(intArrayOf(), normal)
        }
    }

    @Suppress("DEPRECATION")
    fun tintSpinner(bar: ProgressBar, color: Int) {
        if (modern) Api21.spinner(bar, color)
        else bar.indeterminateDrawable?.mutate()?.setColorFilter(color, PorterDuff.Mode.SRC_IN)
    }
}

@android.annotation.TargetApi(21)
internal object Api21 {
    fun drawable(ctx: Context, id: Int, tint: Int): Drawable? =
        ctx.getDrawable(id)?.mutate()?.apply { setTint(tint) }

    fun ripple(base: Drawable?, radius: Float, oval: Boolean, color: Int): Drawable =
        RippleDrawable(ColorStateList.valueOf(color), base, shape(Color.WHITE, radius, oval = oval))

    fun spinner(bar: ProgressBar, color: Int) {
        bar.indeterminateTintList = ColorStateList.valueOf(color)
    }

    fun clip(frame: View) {
        frame.clipToOutline = true
        frame.outlineProvider = ViewOutlineProvider.BACKGROUND
    }

    @Suppress("DEPRECATION")
    fun bars(window: Window, p: Palette) {
        window.statusBarColor = if (Build.VERSION.SDK_INT < 23 && !p.dark) Color.BLACK else p.bg
        window.navigationBarColor = if (Build.VERSION.SDK_INT < 26 && !p.dark) Color.BLACK else p.bg
        var flags = window.decorView.systemUiVisibility
        if (Build.VERSION.SDK_INT >= 23) {
            flags = if (p.dark) flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() else flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
        if (Build.VERSION.SDK_INT >= 26) {
            flags = if (p.dark) flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv() else flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        window.decorView.systemUiVisibility = flags
    }
}

@android.annotation.TargetApi(23)
internal object Api23 {
    fun request(act: Activity) {
        act.requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION,
            android.Manifest.permission.ACCESS_COARSE_LOCATION), Locator.REQ)
    }
}
