package com.earthpanda.newsnow

import android.app.Activity
import android.content.Context
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View

import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.roundToInt

internal val backdrop = Color.rgb(13, 13, 16)
internal val panel = Color.rgb(22, 22, 27)
internal val readingPanel = Color.rgb(18, 18, 22)
internal val divider = Color.rgb(45, 44, 51)
internal val accent = Color.rgb(241, 83, 96)
internal val ink = Color.rgb(243, 242, 245)
internal val muted = Color.rgb(167, 163, 174)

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
        setTextSize(TypedValue.COMPLEX_UNIT_PT, size.toFloat())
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
    val normal = if (selected) Color.rgb(62, 31, 39) else panel
    background = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), context.surface(Color.rgb(53, 29, 36), accent))
        addState(intArrayOf(android.R.attr.state_activated), context.surface(Color.rgb(54, 29, 37)))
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

internal fun Activity.cover(url: String, defer: Boolean = false) = ImageView(this).apply {
    background = surface(Color.rgb(32, 31, 37))
    clipToOutline = true
    scaleType = ImageView.ScaleType.CENTER_CROP
    CardImageLoader.prepare(this, url)
    if (!defer) CardImageLoader.loadPrepared(this)
}

internal fun LinearLayout.centerItems() { gravity = Gravity.CENTER_VERTICAL }
