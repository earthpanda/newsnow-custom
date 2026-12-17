package com.earthpanda.newsnow

import android.content.Context
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View

import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.roundToInt

internal val backdrop = Color.rgb(26, 24, 25)
internal val panel = Color.rgb(39, 36, 39)
internal val readingPanel = Color.rgb(35, 32, 33)
internal val divider = Color.rgb(58, 51, 55)
internal val accent = Color.rgb(230, 118, 126)
internal val ink = Color.rgb(240, 231, 225)
internal val readingInk = Color.rgb(217, 209, 202)
internal val muted = Color.rgb(176, 164, 163)
internal const val TV_TEXT_ZOOM = 116

abstract class TvActivity : ComponentActivity() {
    override fun getResources(): Resources = super.getResources().also { res ->
        val metrics = res.displayMetrics
        if (metrics.widthPixels > 0) metrics.xdpi = metrics.widthPixels * 72f / 1920f
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}

internal fun Context.pt(value: Int) =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_PT, value.toFloat(), resources.displayMetrics).roundToInt()

internal fun Context.column() = LinearLayout(this).also { it.orientation = LinearLayout.VERTICAL }

internal fun Context.line() = LinearLayout(this).also { it.orientation = LinearLayout.HORIZONTAL }

internal fun View.pad(x: Int, y: Int) = setPadding(context.pt(x), context.pt(y), context.pt(x), context.pt(y))

internal fun Context.label(text: CharSequence, size: Int, color: Int = ink, bold: Boolean = false) =
    TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_PT, size * TV_TEXT_ZOOM / 100f)
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(pt(2).toFloat(), 1.08f)
    }

internal fun Context.surface(fill: Int, stroke: Int = fill) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = pt(11).toFloat()
    setStroke(pt(2), stroke)
}

internal fun View.remoteControl(selected: Boolean = false, action: () -> Unit) {
    val selectedFill = Color.rgb(56, 41, 45)
    val normal = if (selected) selectedFill else panel
    background = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), context.surface(Color.rgb(61, 43, 48), accent))
        addState(intArrayOf(android.R.attr.state_activated), context.surface(selectedFill))
        addState(intArrayOf(), context.surface(normal))
    }
    isFocusable = true
    isClickable = true
    setOnClickListener { action() }
}

internal fun Context.button(text: String, selected: Boolean = false, action: () -> Unit) =
    label(text, 17, if (selected) accent else ink, true).apply {
        gravity = Gravity.CENTER_VERTICAL
        pad(14, 9)
        remoteControl(selected, action)
        minimumHeight = pt(42)
    }

internal fun LinearLayout.addRow(view: View, gap: Int = 0) {
    addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.pt(gap) })
}

internal fun Context.scrolling(content: View) = ScrollView(this).apply {
    isFillViewport = true
    clipToPadding = false
    isVerticalScrollBarEnabled = true
    addView(content, android.widget.FrameLayout.LayoutParams(-1, -2))
}

internal fun LinearLayout.centerItems() { gravity = Gravity.CENTER_VERTICAL }
