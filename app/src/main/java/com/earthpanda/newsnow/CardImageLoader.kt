package com.earthpanda.newsnow

import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy

internal object CardImageLoader {
    fun prepare(view: ImageView, url: String) {
        view.tag = url
    }

    fun loadPrepared(view: ImageView) {
        val url = view.tag as? String ?: return
        view.tag = null
        Glide.with(view).load(url)
            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
            .dontTransform()
            .dontAnimate()
            .into(view)
    }

    fun clear(view: ImageView) {
        Glide.with(view).clear(view)
        view.tag = null
    }
}
