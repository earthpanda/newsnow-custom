package com.earthpanda.newsnow.data

import android.content.Context
import android.util.LruCache
import android.os.SystemClock
import com.earthpanda.newsnow.model.Feed
import com.earthpanda.newsnow.model.NewsItem
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

data class ArticleBody(val text: String, val image: String, val webUrl: String = "")

class NewsRepository private constructor(context: Context) {
    private val definitions = context.assets.open("readable-sources.json").bufferedReader().use {
        val array = JSONArray(it.readText())
        (0 until array.length()).map(array::getJSONObject)
    }
    val feeds = definitions.map { entry ->
        Feed(entry.getString("id"), entry.getString("name"))
    }
    private data class CachedFeed(val items: List<NewsItem>, val loadedAt: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cacheLock = Any()
    private val cache = mutableMapOf<String, CachedFeed>()
    private val inFlight = mutableMapOf<String, Deferred<List<NewsItem>>>()

    fun cached(feed: Feed): List<NewsItem>? = synchronized(cacheLock) { cache[feed.id]?.items }

    suspend fun load(feed: Feed, maxAgeMillis: Long): List<NewsItem> {
        val request = synchronized(cacheLock) {
            val cached = cache[feed.id]
            if (cached != null && SystemClock.elapsedRealtime() - cached.loadedAt < maxAgeMillis) return cached.items
            inFlight[feed.id] ?: scope.async(start = CoroutineStart.LAZY) {
                try {
                    fetch(feed).also { items ->
                        synchronized(cacheLock) { cache[feed.id] = CachedFeed(items, SystemClock.elapsedRealtime()) }
                    }
                } finally {
                    synchronized(cacheLock) { inFlight.remove(feed.id) }
                }
            }.also { inFlight[feed.id] = it }
        }
        return request.await()
    }

    private fun fetch(feed: Feed): List<NewsItem> {
        val definition = definitions.firstOrNull { it.getString("id") == feed.id }
            ?: error("来源未配置")
        val list = PublicSources.read(definition)
        check(list.rows().isNotEmpty()) { list.problem().ifBlank { "来源没有返回条目" } }

        return list.rows()
            .map { row -> NewsItem(feed.label, row.title(), row.url(), formattedTime(row.time()), row.image(), row.summary(), row.fullText()) }
    }

    private fun formattedTime(raw: String): String {
        val number = raw.toLongOrNull()
        if (number != null && number >= 1_000_000_000) {
            val millis = if (number < 100_000_000_000) number * 1_000 else number
            return writeDate(Date(millis))
        }
        if (raw.length >= 20 && raw.contains(',') && raw.contains(':')) {
            val date = runCatching { SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).parse(raw) }.getOrNull()
            if (date != null) return writeDate(date)
        }
        return raw.replace('T', ' ').take(16)
    }

    private fun writeDate(date: Date) = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).apply {
        timeZone = TimeZone.getTimeZone("Asia/Shanghai")
    }.format(date)

    companion object {
        private var instance: NewsRepository? = null

        @Synchronized
        fun shared(context: Context): NewsRepository =
            instance ?: NewsRepository(context.applicationContext).also { instance = it }

        private val bodies = LruCache<String, ArticleBody>(128)

        fun cachedArticle(url: String): ArticleBody? = bodies.get(url)

        fun article(item: NewsItem): ArticleBody? {
            bodies.get(item.url)?.let { return it }
            val row = PublicSources.Row(item.title, item.url, item.time, item.image, item.summary, item.fullText)
            val detail = PublicSources.detail(row)
            val body = readingBody(detail, item.url, item.image) ?: return null
            return body.also { bodies.put(item.url, it) }
        }

        private fun readingBody(detail: PublicSources.Detail, url: String, thumbnail: String): ArticleBody? =
            when {
                detail.kind() == "正文" -> ArticleBody(detail.text(), detail.image())
                detail.reason() == "详情未找到可读正文" && isWebUrl(url) -> ArticleBody("", thumbnail, url)
                else -> null
            }

        fun isWebUrl(url: String): Boolean = runCatching {
            val parsed = URI.create(url)
            parsed.scheme == "https" && !parsed.host.isNullOrBlank()
        }.getOrDefault(false)
    }
}
