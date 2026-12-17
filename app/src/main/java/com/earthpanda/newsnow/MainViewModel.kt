package com.earthpanda.newsnow

import android.app.Application
import java.util.concurrent.ConcurrentHashMap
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
import kotlinx.coroutines.flow.update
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
    private val repository = NewsRepository(application)
    val sources = repository.feeds
    private val history = mutableMapOf<String, List<NewsItem>>()
    private val unreadable = ConcurrentHashMap.newKeySet<String>()
    private val mutableState = MutableStateFlow(FeedState(sources.firstOrNull()))
    val state = mutableState.asStateFlow()
    private var request: Job? = null
    private var reader: Job? = null
    private val currentArticle = MutableStateFlow(ReadingState())
    val reading = currentArticle.asStateFlow()

    fun select(feed: Feed, refresh: Boolean = false) {
        if (!refresh && state.value.feed == feed && request?.isActive == true) return
        request?.cancel()
        if (state.value.feed != feed) {
            reader?.cancel()
            currentArticle.value = ReadingState()
        }
        val cached = history[feed.id]
        if (cached != null && !refresh) {
            mutableState.value = FeedState(feed, cached)
            return
        }

        mutableState.value = FeedState(feed, cached, loading = true)
        request = viewModelScope.launch {
            try {
                val items = withContext(Dispatchers.IO) {
                    repository.load(feed) { verified ->
                        mutableState.update { current ->
                            if (current.feed == feed) FeedState(feed, verified.filterNot { it.url in unreadable }, loading = true) else current
                        }
                    }
                }
                                val readable = items.filterNot { it.url in unreadable }
                history[feed.id] = readable
                mutableState.value = FeedState(feed, readable)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.value = FeedState(feed, cached, error = error.message ?: "来源加载失败")
            }
        }
    }

    fun read(item: NewsItem) {
        if (currentArticle.value.item?.url == item.url) return
        reader?.cancel()
        val cached = NewsRepository.cachedArticle(item.url)
        currentArticle.value = ReadingState(item, cached)
        if (cached != null) return
        reader = viewModelScope.launch {
            try {
                val article = withContext(Dispatchers.IO) { NewsRepository.article(item) }
                currentArticle.value = ReadingState(item, article)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentArticle.value = ReadingState(item, unavailable = true)
            }
        }
    }

    fun discardUnreadable(item: NewsItem) {
        if (currentArticle.value.item?.url != item.url) return
        unreadable.add(item.url)
        reader?.cancel()
        currentArticle.value = ReadingState()
        val current = mutableState.value
        val feed = current.feed ?: return
        val previous = current.items.orEmpty()
        val index = previous.indexOfFirst { it.url == item.url }
        val remaining = previous.filterNot { it.url == item.url }
        history[feed.id] = remaining
        mutableState.value = current.copy(items = remaining)
        if (remaining.isNotEmpty()) read(remaining[index.coerceIn(0, remaining.lastIndex)])
    }
}