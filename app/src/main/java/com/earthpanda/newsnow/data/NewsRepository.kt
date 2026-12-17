package com.earthpanda.newsnow.data

import android.content.Context
import android.util.LruCache
import com.earthpanda.newsnow.model.Feed
import com.earthpanda.newsnow.model.NewsItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ArticleBody(val text: String, val image: String, val webUrl: String = "")

class NewsRepository(context: Context) {
    private val definitions = context.assets.open("readable-sources.json").bufferedReader().use {
        val array = JSONArray(it.readText())
        (0 until array.length()).map(array::getJSONObject)
    }
    val feeds = definitions.map { entry ->
        Feed(entry.getString("id"), entry.getString("name"))
    }

    suspend fun load(feed: Feed, onProgress: (List<NewsItem>) -> Unit): List<NewsItem> {
        val definition = definitions.firstOrNull { it.getString("id") == feed.id }
            ?: error("来源未配置")
        val list = PublicSources.read(definition)
        check(list.rows().isNotEmpty()) { list.problem().ifBlank { "来源没有返回条目" } }

        val verified = mutableListOf<NewsItem>()
        for (batch in list.rows().take(16).chunked(4)) {
            val available = coroutineScope {
                batch.map { row ->
                    async(Dispatchers.IO) { verify(row, feed.label) }
                }.awaitAll().filterNotNull()
            }
            if (available.isNotEmpty()) {
                verified.addAll(available)
                onProgress(verified.toList())
            }
        }
        check(verified.isNotEmpty()) { "本次没有取到可阅读的正文" }
        return verified
    }

    private fun verify(row: PublicSources.Row, source: String): NewsItem? {
        val cached = bodies.get(row.url())
        val body = if (cached != null) cached else {
            val read = PublicSources.detail(row)
            readingBody(read, row.url(), row.image())?.also { bodies.put(row.url(), it) } ?: return null
        }
        return NewsItem(source, row.title(), row.url(), formattedTime(row.time()), body.image)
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
        private val bodies = LruCache<String, ArticleBody>(128)

        fun cachedArticle(url: String): ArticleBody? = bodies.get(url)

        fun article(item: NewsItem): ArticleBody {
            bodies.get(item.url)?.let { return it }
            val row = PublicSources.Row(item.title, item.url, item.time, item.image, "", "")
            val detail = PublicSources.detail(row)
            val body = readingBody(detail, item.url, item.image) ?: error("来源没能返回可阅读的内容")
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
