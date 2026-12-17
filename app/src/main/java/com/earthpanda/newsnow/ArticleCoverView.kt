package com.earthpanda.newsnow

import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target

internal class ArticleCoverView(context: Context, private val url: String, private val fallbackUrl: String?) : FrameLayout(context) {
    private data class Fade(val bounds: RectF, val shader: LinearGradient)

    private val imageRequests = Glide.with(context)
    private val farBackdrop = EdgeBackdrop(context, 32)
    private val nearBackdrop = EdgeBackdrop(context, 8)
    private val picture = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    }
    private val pictureBounds = RectF()
    private val pictureFades = mutableListOf<Fade>()
    private val backdropFades = mutableListOf<Fade>()
    private var ratio = 0f

    init {
        setBackground(context.surface(readingPanel))
        clipToOutline = true
        addView(farBackdrop, LayoutParams(-1, -1))
        addView(nearBackdrop, LayoutParams(-1, -1))
        addView(picture, LayoutParams(-1, -1))
        visibility = View.GONE
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val request = coverRequest(url)
        fallbackUrl?.let { request.error(coverRequest(it)) }
        request.into(picture)
    }

    private fun coverRequest(source: String) = imageRequests.load(source)
        .override(context.pt(1240), context.pt(375)).dontTransform().dontAnimate()
        .listener(object : RequestListener<Drawable> {
            override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Drawable>, isFirstResource: Boolean) = false

            override fun onResourceReady(
                resource: Drawable, model: Any, target: Target<Drawable>?, dataSource: DataSource, isFirstResource: Boolean,
            ): Boolean {
                val height = resource.intrinsicHeight
                ratio = if (height > 0) resource.intrinsicWidth.toFloat() / height else 0f
                farBackdrop.setSource(resource)
                nearBackdrop.setSource(resource)
                visibility = View.VISIBLE
                updateFade()
                return false
            }
        })

    override fun onDetachedFromWindow() {
        farBackdrop.setSource(null)
        nearBackdrop.setSource(null)
        imageRequests.clear(picture)
        visibility = View.GONE
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateFade()
    }

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        val fades = when (child) {
            picture -> pictureFades
            nearBackdrop -> backdropFades
            else -> return super.drawChild(canvas, child, drawingTime)
        }
        if (fades.isEmpty()) return super.drawChild(canvas, child, drawingTime)
        val layer = if (child === picture) canvas.saveLayer(pictureBounds, null)
        else canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        val drew = super.drawChild(canvas, child, drawingTime)
        for (fade in fades) {
            fadePaint.shader = fade.shader
            canvas.drawRect(fade.bounds, fadePaint)
        }
        canvas.restoreToCount(layer)
        return drew
    }

    private fun updateFade() {
        pictureFades.clear()
        backdropFades.clear()
        if (ratio > 0f && width > 0 && height > 0) {
            val imageWidth = minOf(height * ratio, width.toFloat())
            val imageHeight = minOf(width / ratio, height.toFloat())
            val left = (width - imageWidth) / 2f
            val top = (height - imageHeight) / 2f
            pictureBounds.set(left, top, width - left, height - top)
            val feather = minOf(context.pt(24).toFloat(), minOf(imageWidth, imageHeight) * 0.08f)
            if (left > 1f && feather > 1f) {
                pictureFades += horizontalFade(left, left + feather, leading = true)
                pictureFades += horizontalFade(pictureBounds.right - feather, pictureBounds.right, leading = false)
                backdropFades += horizontalFade(0f, left, leading = true)
                backdropFades += horizontalFade(pictureBounds.right, width.toFloat(), leading = false)
            }
            if (top > 1f && feather > 1f) {
                pictureFades += verticalFade(top, top + feather, leading = true)
                pictureFades += verticalFade(pictureBounds.bottom - feather, pictureBounds.bottom, leading = false)
                backdropFades += verticalFade(0f, top, leading = true)
                backdropFades += verticalFade(pictureBounds.bottom, height.toFloat(), leading = false)
            }
        }
        invalidate()
    }

    private fun horizontalFade(start: Float, end: Float, leading: Boolean) = Fade(
        RectF(start, 0f, end, height.toFloat()), gradient(start, 0f, end, 0f, leading),
    )

    private fun verticalFade(start: Float, end: Float, leading: Boolean) = Fade(
        RectF(0f, start, width.toFloat(), end), gradient(0f, start, 0f, end, leading),
    )

    private fun gradient(x0: Float, y0: Float, x1: Float, y1: Float, leading: Boolean): LinearGradient {
        val startAlpha = if (leading) Color.BLACK else Color.TRANSPARENT
        val endAlpha = if (leading) Color.TRANSPARENT else Color.BLACK
        return LinearGradient(x0, y0, x1, y1, startAlpha, endAlpha, Shader.TileMode.CLAMP)
    }

    private class EdgeBackdrop(context: Context, blur: Int) : ImageView(context) {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val transform = Matrix()
        private var bitmapWidth = 0
        private var bitmapHeight = 0

        init {
            scaleType = ScaleType.CENTER_CROP
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val radius = context.pt(blur).toFloat()
                setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
            }
        }

        fun setSource(source: Drawable?) {
            val bitmap = (source as? BitmapDrawable)?.bitmap
            bitmapWidth = bitmap?.width ?: 0
            bitmapHeight = bitmap?.height ?: 0
            paint.shader = bitmap?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            setImageDrawable(if (bitmap == null) source?.constantState?.newDrawable(resources) else null)
            updateTransform()
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            updateTransform()
        }

        override fun onDraw(canvas: Canvas) {
            if (paint.shader == null) super.onDraw(canvas)
            else canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }

        private fun updateTransform() {
            if (bitmapWidth == 0 || bitmapHeight == 0 || width == 0 || height == 0) return
            val scale = minOf(width.toFloat() / bitmapWidth, height.toFloat() / bitmapHeight)
            transform.setScale(scale, scale)
            transform.postTranslate((width - bitmapWidth * scale) / 2f, (height - bitmapHeight * scale) / 2f)
            paint.shader?.setLocalMatrix(transform)
        }
    }
}
