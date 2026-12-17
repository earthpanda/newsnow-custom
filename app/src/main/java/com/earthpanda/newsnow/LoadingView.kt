package com.earthpanda.newsnow

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView

internal class LoadingView(context: Context, compact: Boolean = false) : FrameLayout(context) {
    private val icon = ImageView(context).apply {
        setImageResource(R.drawable.loading_ring)
        imageTintList = ColorStateList.valueOf(accent)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val spin = ObjectAnimator.ofFloat(icon, View.ROTATION, 0f, 360f).apply {
        duration = 800
        interpolator = LinearInterpolator()
        repeatCount = ValueAnimator.INFINITE
    }

    init {
        val size = context.pt(if (compact) 18 else 32)
        if (!compact) {
            background = context.surface(panel, divider)
            pad(24, 24)
        }
        addView(icon, LayoutParams(size, size, Gravity.CENTER))
        contentDescription = context.getString(R.string.loading)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        visibility = GONE
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) {
            if (!spin.isStarted) spin.start()
        } else {
            stopAnimation()
        }
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }

    private fun stopAnimation() {
        spin.cancel()
        icon.rotation = 0f
    }
}
