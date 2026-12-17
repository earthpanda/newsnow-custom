package com.earthpanda.newsnow

import android.content.Context
import android.text.TextUtils
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.earthpanda.newsnow.model.NewsItem

internal class ArticleRow(context: Context) : LinearLayout(context) {
    private val time = context.label("", 13, muted).apply { maxLines = 1 }
    private val title = context.label("", 19, bold = true).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }
    private val thumbnail = ImageView(context).apply {
        background = context.surface(panel)
        clipToOutline = true
        scaleType = ImageView.ScaleType.CENTER_CROP
    }
    private var thumbnailUrl: String? = null
    private var imageRequested = false

    init {
        orientation = HORIZONTAL
        isBaselineAligned = false
        centerItems()
        pad(12, 9)
        minimumHeight = context.pt(90)
        val text = context.column().apply {
            addRow(time)
            addRow(title)
        }
        addView(text, LayoutParams(0, -2, 1f))
        addView(thumbnail, LayoutParams(context.pt(116), context.pt(65)).apply { marginStart = context.pt(9) })
        remoteControl {}
    }

    fun bind(item: NewsItem) {
        tag = item
        title.text = item.title
        time.text = item.time
        time.isVisible = item.time.isNotBlank()
        if (thumbnailUrl == item.image) return
        recycle()
        thumbnailUrl = item.image
        thumbnail.isVisible = item.image.isNotBlank()
    }

    fun loadThumbnail(): Boolean {
        val url = thumbnailUrl ?: return false
        if (!isAttachedToWindow || imageRequested || url.isBlank()) return false
        imageRequested = true
        CardImageLoader.load(thumbnail, url)
        return true
    }

    fun recycle() {
        if (imageRequested) CardImageLoader.clear(thumbnail)
        imageRequested = false
        thumbnailUrl = null
    }
}
