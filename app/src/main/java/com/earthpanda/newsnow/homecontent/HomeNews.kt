package com.earthpanda.newsnow.homecontent

import android.content.ComponentName
import android.content.Context
import com.earthpanda.newsnow.MainActivity
import com.earthpanda.newsnow.R
import com.earthpanda.newsnow.data.NewsRepository
import com.earthpanda.newsnow.model.Feed
import com.earthpanda.newsnow.model.NewsItem
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

internal object HomeNews {
    const val ACTION_EXTRA = "com.gentv.tv.home.ACTION_ID"
    private const val PREFS = "home_article_links"
    private val fixed = listOf(
        Triple("guokr", "果壳", R.drawable.home_guokr),
        Triple("geekpark", "极客公园", R.drawable.home_geekpark),
        Triple("dgtle", "数字尾巴", R.drawable.home_dgtle),
    )
    val headlines = listOf("netease-news" to "网易新闻", "tencent-hot" to "腾讯综合早报")

    data class Target(val feed: Feed, val article: NewsItem? = null)
    private data class Link(val feedId: String, val item: NewsItem)

    @Synchronized
    fun target(context: Context, action: String?): Target? {
        val repository = NewsRepository.shared(context)
        val link = action?.takeIf { it.startsWith("article:") }
            ?.removePrefix("article:")?.let { readLinks(context)[it] }
        val feedId = link?.feedId ?: action?.takeIf { it.startsWith("source:") }?.removePrefix("source:")
        val feed = repository.feeds.firstOrNull { it.id == feedId } ?: return null
        return Target(feed, link?.item)
    }

    @Synchronized
    fun snapshot(context: Context, grid: Boolean, current: Map<String, List<NewsItem>>): String {
        val launcher = ComponentName(context, MainActivity::class.java).flattenToShortString()
        val links = readLinks(context)
        var artworkPending = false
        // An ideographic space keeps an untitled card compatible with renderers that require a title.
        fun tile(id: String, title: String?, action: String) = JSONObject()
            .put("id", id).put("title", title?.safeTitle() ?: "\u3000").put("activity", launcher).put("actionId", action)

        val coverCards = fixed.mapIndexed { index, (id, label, art) ->
            tile(id, label, "source:$id")
                .put("image", "android.resource://${context.packageName}/$art")
                .put("showCaption", index > 0)
                .apply { if (index == 0) put("subtitle", "热门源") }
        }
        val groups = headlines.map { (id, label) ->
            val recent = if (id in current) current.getValue(id)
            else (0..2).mapNotNull { links["latest:$id:$it"]?.item }
            List(3) { index ->
                val item = recent.getOrNull(index)
                val slot = "$id-${index + 1}"
                val latest = "latest:$id:$index"
                if (item == null) {
                    links.remove(latest)
                    return@List tile(slot, null, "source:$id").put("group", label).put("imageAsBackground", true)
                }
                val key = "$id-${digest(item.url)}"
                val link = Link(id, item)
                links.remove(key)
                links[key] = link
                links[latest] = link
                tile(slot, item.title, "article:$key").put("group", label).put("imageAsBackground", true).apply {
                    val image = NewsArtwork.uri(context, item.image)
                    if (image != null) {
                        put("image", image)
                    } else if (NewsArtwork.pending(context, item.image)) {
                        artworkPending = true
                        NewsArtwork.prepare(context, item.image)
                    }
                }
            }
        }
        val keep = links.entries.filterNot { it.key.startsWith("latest:") }.takeLast(36) +
            links.entries.filter { it.key.startsWith("latest:") }
        val saved = JSONArray()
        for ((key, link) in keep) {
            val item = link.item
            saved.put(JSONObject().put("key", key).put("feed", link.feedId)
                .put("source", item.source).put("title", item.title).put("url", item.url)
                .put("time", item.time).put("image", item.image)
                .put("summary", item.summary.take(2000)).put("fullText", item.fullText.take(12000)))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("links", saved.toString()).apply()
        val tiles = if (grid) coverCards + groups.flatten() else coverCards + listOf(
            groups[0][0], groups[1][0], groups[0][1],
        )
        return JSONObject().put("protocolMajor", 1).put("snapshotId", digest(tiles.toString()))
            .put("template", if (grid) "media_grid" else "media_row")
            .put("title", context.getString(R.string.app_name)).put("privacy", "public")
            .put("ttlSeconds", if (current.size == headlines.size && !artworkPending) 45 else 8)
            .put("items", JSONArray(tiles)).toString()
    }

    private fun readLinks(context: Context): LinkedHashMap<String, Link> {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("links", "[]")
        val entries = runCatching { JSONArray(saved) }.getOrElse { JSONArray() }
        return linkedMapOf<String, Link>().apply {
            for (index in 0 until entries.length()) {
                val row = entries.optJSONObject(index) ?: continue
                put(row.getString("key"), Link(row.getString("feed"), NewsItem(
                    row.getString("source"), row.getString("title"), row.getString("url"),
                    row.getString("time"), row.getString("image"), row.optString("summary"), row.optString("fullText"),
                )))
            }
        }
    }

    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private fun String.safeTitle(): String = filter { !it.isISOControl() && it !in '\u202a'..'\u202e' && it !in '\u2066'..'\u2069' }
        .trim().take(80).ifBlank { "查看资讯" }
}
