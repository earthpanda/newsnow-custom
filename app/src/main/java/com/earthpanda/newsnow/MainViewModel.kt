package com.earthpanda.newsnow

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.earthpanda.newsnow.data.ArticleBody
import com.earthpanda.newsnow.data.NewsRepository
import com.earthpanda.newsnow.model.Feed
import com.earthpanda.newsnow.model.NewsItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class FeedState(
    val feed: Feed?,
    val items: List<NewsItem>? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

data class ReadingState(
    val item: NewsItem? = null,
    val body: ArticleBody? = null,
    val unavailable: Boolean = false,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = NewsRepository.shared(application)
    val sources = repository.feeds
    private val mutableState = MutableStateFlow(FeedState(sources.firstOrNull()))
    val state = mutableState.asStateFlow()
    private var request: Job? = null
    private var reader: Job? = null
    private var linkedArticle: NewsItem? = null
    private val currentArticle = MutableStateFlow(ReadingState())
    val reading = currentArticle.asStateFlow()

    fun select(feed: Feed, refresh: Boolean = false, target: NewsItem? = null) {
        if (target == null && !refresh && state.value.feed == feed && request?.isActive == true) return
        request?.cancel()
        if (target != null || state.value.feed != feed) linkedArticle = target
        if (state.value.feed != feed) {
            reader?.cancel()
            currentArticle.value = ReadingState()
        }
        val cached = repository.cached(feed)
        if (target != null) read(target)
        if (cached != null && !refresh) {
            showItems(feed, visibleItems(cached))
            return
        }

        val visible = visibleItems(cached.orEmpty())
        mutableState.value = FeedState(feed, visible.takeIf { it.isNotEmpty() }, loading = true)
        request = viewModelScope.launch {
            try {
                val items = repository.load(feed, if (refresh) 0 else Long.MAX_VALUE)
                showItems(feed, visibleItems(items))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.value = FeedState(feed, visible.takeIf { it.isNotEmpty() }, error = error.message ?: "来源加载失败")
            }
        }
    }

    private fun visibleItems(items: List<NewsItem>): List<NewsItem> {
        val listed = items.sortedByDescending { it.image.isNotBlank() }.take(16)
        val linked = linkedArticle ?: return listed
        return if (listed.any { it.url == linked.url }) listed else listOf(linked) + listed.take(15)
    }

    private fun showItems(feed: Feed, items: List<NewsItem>) {
        mutableState.value = FeedState(feed, items, error = if (items.isEmpty()) "暂无可读条目" else null)
        if (items.none { it.url == reading.value.item?.url }) items.firstOrNull()?.let { read(it) }
    }

    fun read(item: NewsItem, retryUnavailable: Boolean = false) {
        val current = currentArticle.value
        if (current.item?.url == item.url && !(retryUnavailable && current.unavailable)) return
        reader?.cancel()
        val cached = NewsRepository.cachedArticle(item.url)
        currentArticle.value = ReadingState(item, cached)
        if (cached != null) return
        reader = viewModelScope.launch {
            val article = try {
                withContext(Dispatchers.IO) { NewsRepository.article(item) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            currentArticle.value = ReadingState(item, article, unavailable = article == null)
        }
    }

    fun markUnavailable(item: NewsItem) {
        if (currentArticle.value.item?.url != item.url) return
        currentArticle.value = ReadingState(item, unavailable = true)
    }
}
