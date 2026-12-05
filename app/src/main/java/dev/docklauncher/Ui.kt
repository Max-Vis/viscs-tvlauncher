package dev.docklauncher

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.TextView

/** Design units: the mockup is 1280 px wide; everything scales to the real screen width. */
object U {
    var scale = 1f
    fun init(ctx: Context) {
        val m = ctx.resources.displayMetrics
        scale = maxOf(m.widthPixels, m.heightPixels) / 1280f
    }
}

fun u(v: Number): Int = Math.round(v.toFloat() * U.scale)
fun uf(v: Number): Float = v.toFloat() * U.scale

object C {
    val text = Color.parseColor("#F3F4F7")
    val muted = Color.parseColor("#C4CAD6")
    val label = Color.parseColor("#D5D9E2")
    val dim = Color.parseColor("#9AA3B5")
    val glass = Color.parseColor("#8C0C0E14")      // rgba(12,14,20,0.55)
    val glassStrong = Color.parseColor("#9E0E1016") // rgba(14,16,22,0.62)
    val stroke = Color.parseColor("#2EFFFFFF")      // rgba(255,255,255,0.18)
    val strokeSoft = Color.parseColor("#1FFFFFFF")
    val menu = Color.parseColor("#EB101219")
    val tile = Color.parseColor("#1B2130")
}

fun rounded(color: Int, radius: Float, strokeColor: Int = 0, strokeW: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius
    if (strokeW > 0) setStroke(strokeW, strokeColor)
}

fun ring(radius: Float, color: Int, width: Int = u(3)) = GradientDrawable().apply {
    setColor(Color.TRANSPARENT)
    cornerRadius = radius
    setStroke(width, color)
}

fun View.clipRounded(radius: Float) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
    }
    clipToOutline = true
}

/**
 * D-pad focus effect: grow a little and draw a ring on [ringTarget] (defaults to the view itself).
 */
fun View.focusFx(radius: Float, ringColor: Int = C.text, grow: Float = 1.06f, ringTarget: View = this) {
    isFocusable = true
    isClickable = true
    val r = ring(radius, ringColor)
    setOnFocusChangeListener { v, has ->
        v.animate().scaleX(if (has) grow else 1f).scaleY(if (has) grow else 1f).setDuration(140).start()
        ringTarget.foreground = if (has) r else null
        v.translationZ = if (has) uf(6) else 0f
    }
}

fun TextView.style(sizeU: Number, color: Int, bold: Boolean = false, family: String = "sans-serif"): TextView {
    setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(sizeU))
    setTextColor(color)
    typeface = Typeface.create(family, if (bold) Typeface.BOLD else Typeface.NORMAL)
    includeFontPadding = false
    return this
}

fun TextView.oneLine(): TextView {
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    return this
}
