package com.earthpanda.newsnow.model

import android.content.Intent

data class Feed(val id: String, val label: String)

data class NewsItem(
    val source: String,
    val title: String,
    val url: String,
    val time: String,
    val image: String,
    val summary: String = "",
    val fullText: String = "",
) {
    fun writeTo(intent: Intent): Intent = intent
        .putExtra("source", source)
        .putExtra("title", title)
        .putExtra("url", url)
        .putExtra("time", time)
        .putExtra("image", image)

    companion object {
        fun from(intent: Intent): NewsItem? {
            val url = intent.getStringExtra("url") ?: return null
            val title = intent.getStringExtra("title") ?: return null
            return NewsItem(
                intent.getStringExtra("source").orEmpty(), title, url,
                intent.getStringExtra("time").orEmpty(), intent.getStringExtra("image").orEmpty(),
            )
        }
    }
}
