package com.earthpanda.newsnow

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.earthpanda.newsnow.data.NewsRepository
import com.earthpanda.newsnow.model.Feed
import com.earthpanda.newsnow.model.NewsItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : TvActivity() {
    private companion object {
        const val SELECTION_DELAY_MS = 500L
    }

    private val model: MainViewModel by viewModels()
    private lateinit var current: Feed
    private lateinit var sources: LinearLayout
    private val sourceControls = mutableMapOf<Feed, TextView>()
    private lateinit var listTitle: TextView
    private lateinit var status: TextView
    private lateinit var listLoading: LoadingView
    private lateinit var listProgress: LoadingView
    private lateinit var rows: LinearLayout
    private lateinit var listScroll: ScrollView
    private lateinit var reader: LinearLayout
    private lateinit var readerHost: FrameLayout
    private lateinit var articleLoading: LoadingView
    private lateinit var readerTitle: TextView
    private lateinit var readerSource: TextView
    private var sourcePage: SourcePageView? = null
    private lateinit var article: LinearLayout
    private lateinit var readerScroll: ScrollView
    private var sourceButton: View? = null
    private var rendered: List<NewsItem>? = null
    private var lastRowId = View.NO_ID
    private var sourceSelection: Job? = null
    private var articleSelection: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initial = model.state.value.feed
        if (initial == null) {
            setContentView(label("暂无已验证的正文来源", 26).apply { setBackgroundColor(backdrop); pad(34, 26) })
            return
        }
        current = savedInstanceState?.getString("feed")?.let { id -> model.sources.firstOrNull { it.id == id } } ?: initial

        val shell = line().apply { setBackgroundColor(backdrop); pad(28, 20) }
        val navigation = column().apply {
            addRow(label(getString(R.string.app_name), 26, accent, true).apply { pad(8, 6) })
        }
        sources = column().apply { setPadding(0, pt(3), pt(3), pt(8)) }
        navigation.addView(scrolling(sources), LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = pt(9) })
        shell.addView(navigation, LinearLayout.LayoutParams(0, -1, 12f).apply { marginEnd = pt(18) })

        val listing = column()
        val top = line().apply { centerItems(); pad(4, 4); minimumHeight = pt(50) }
        listTitle = label(current.label, 22, ink, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        top.addView(listTitle, LinearLayout.LayoutParams(0, -2, 1f))
        status = label("", 15, muted).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        top.addView(status, LinearLayout.LayoutParams(-2, -2).apply { marginStart = pt(8) })
        listProgress = LoadingView(this, compact = true)
        top.addView(listProgress, LinearLayout.LayoutParams(-2, -2).apply { marginStart = pt(8) })
        listing.addRow(top)
        listing.addView(View(this).apply { setBackgroundColor(divider) },
            LinearLayout.LayoutParams(-1, pt(1)).apply { topMargin = pt(8) })

        rows = column().apply { setPadding(0, pt(8), 0, pt(9)) }
        listScroll = scrolling(rows).apply { setOnScrollChangeListener { _, _, _, _, _ -> loadVisibleCovers() } }
        listLoading = LoadingView(this)
        val listHost = FrameLayout(this).apply {
            addView(listScroll, FrameLayout.LayoutParams(-1, -1))
            addView(listLoading, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        listing.addView(listHost, LinearLayout.LayoutParams(-1, 0, 1f))
        shell.addView(listing, LinearLayout.LayoutParams(0, -1, 22f).apply { marginEnd = pt(20) })

        reader = column().apply { background = surface(readingPanel, divider); clipToOutline = true }
        val header = column().apply { pad(20, 10) }
        readerSource = label("", 15, accent, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        header.addRow(readerSource)
        readerTitle = label("", 27, ink, true).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END }
        header.addRow(readerTitle, 4)
        reader.addRow(header)
        reader.addView(View(this).apply { setBackgroundColor(divider) }, LinearLayout.LayoutParams(-1, pt(1)))

        article = column().apply { setPadding(pt(20), pt(10), pt(20), pt(22)) }
        readerScroll = scrolling(article).apply {
            id = View.generateViewId()
            isFocusable = true
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }
        articleLoading = LoadingView(this)
        readerHost = FrameLayout(this).apply {
            addView(readerScroll, FrameLayout.LayoutParams(-1, -1))
            addView(articleLoading, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        reader.addView(readerHost, LinearLayout.LayoutParams(-1, 0, 1f))
        shell.addView(reader, LinearLayout.LayoutParams(0, -1, 66f))
        setContentView(shell)
        val readerOutline = surface(Color.TRANSPARENT, accent)
        shell.viewTreeObserver.addOnGlobalFocusChangeListener { _, _ ->
            reader.foreground = if (reader.hasFocus()) readerOutline else null
            highlightSource()
            highlightRow()
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (focusPreviousPane()) return
                isEnabled = false
                try {
                    onBackPressedDispatcher.onBackPressed()
                } finally {
                    isEnabled = true
                }
            }
        })

        createSourceControls()
        sourceControls[current]?.requestFocus()
        model.select(current)
        lifecycleScope.launch { model.state.collect(::renderList) }
        lifecycleScope.launch { model.reading.collect(::renderArticle) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::current.isInitialized) outState.putString("feed", current.id)
        super.onSaveInstanceState(outState)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && ::reader.isInitialized) {
            val handled = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> focusPreviousPane()
                KeyEvent.KEYCODE_DPAD_RIGHT -> when {
                    sources.hasFocus() -> {
                        if (sourceSelection?.isActive != true) focusList()
                        true
                    }
                    listScroll.hasFocus() -> {
                        if (articleSelection?.isActive != true) focusReader()
                        true
                    }
                    else -> false
                }
                KeyEvent.KEYCODE_DPAD_UP -> moveVertically(-1)
                KeyEvent.KEYCODE_DPAD_DOWN -> moveVertically(1)
                else -> false
            }
            if (handled) return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun focusList() = (rows.findViewById<View>(lastRowId) ?: rows.getChildAt(0))?.requestFocus() == true

    private fun focusReader() = sourcePage?.focusContent() == true || readerScroll.requestFocus()

    private fun focusPreviousPane(): Boolean = when {
        reader.hasFocus() -> focusList() || sourceControls[current]?.requestFocus() == true
        listScroll.hasFocus() -> sourceControls[current]?.requestFocus() == true
        else -> false
    }

    private fun moveVertically(step: Int): Boolean {
        if (reader.hasFocus()) {
            scrollReader(step)
            return true
        }
        val column = when {
            sources.hasFocus() -> sources
            listScroll.hasFocus() -> rows
            else -> return false
        }
        val index = column.indexOfChild(column.findFocus())
        if (index < 0) column.getChildAt(0)?.requestFocus()
        else column.getChildAt(index + step)?.requestFocus()
        return true
    }

    private fun scrollReader(step: Int) {
        val distance = pt(step * 140)
        if (sourcePage?.scrollContent(distance) == true) return
        if (step > 0 && !readerScroll.canScrollVertically(1)) {
            sourceButton?.requestFocus()
        } else {
            readerScroll.requestFocus()
            readerScroll.scrollBy(0, distance)
        }
    }

    private fun createSourceControls() {
        for (feed in model.sources) {
            val control = button(feed.label) {
                sourceSelection?.cancel()
                when {
                    feed != current -> model.select(feed)
                    model.state.value.error != null -> model.select(feed, refresh = true)
                    else -> focusList()
                }
            }.apply {
                isFocusableInTouchMode = true
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                minimumHeight = pt(48)
                setOnFocusChangeListener { view, focused ->
                    if (!focused) return@setOnFocusChangeListener
                    sourceSelection?.cancel()
                    if (feed != current) sourceSelection = lifecycleScope.launch {
                        delay(SELECTION_DELAY_MS)
                        if (view.hasFocus()) model.select(feed)
                    }
                }
            }
            sourceControls[feed] = control
            sources.addRow(control, 5)
        }
        highlightSource()
    }

    private fun highlightSource() {
        val highlighted = sources.findFocus() ?: sourceControls[current]
        for (control in sourceControls.values) {
            val active = control == highlighted
            control.isActivated = active
            control.setTextColor(if (active) accent else ink)
        }
    }

    private fun highlightRow() {
        val highlighted = (rows.findFocus()?.tag as? NewsItem)?.url ?: model.reading.value.item?.url
        for (index in 0 until rows.childCount) {
            rows.getChildAt(index).let { it.isActivated = (it.tag as? NewsItem)?.url == highlighted }
        }
    }

    private fun renderList(state: FeedState) {
        val feed = state.feed ?: return
        val changed = feed != current
        if (changed) {
            current = feed
            highlightSource()
            listTitle.text = feed.label
            articleSelection?.cancel()
            lastRowId = View.NO_ID
            listScroll.scrollTo(0, 0)
        }

        val items = state.items
        listLoading.isVisible = state.loading && items.isNullOrEmpty()
        listProgress.isVisible = state.loading && !items.isNullOrEmpty()
        status.isVisible = state.error != null
        if (state.error != null) status.text = when {
            items == null -> "加载失败"
            items.isEmpty() -> "暂无可读条目"
            else -> "上次结果"
        }

        if (changed || rendered !== items) {
            rendered = items
            updateRows(items.orEmpty())
        }
    }

    private fun updateRows(items: List<NewsItem>) {
        val hadListFocus = listScroll.hasFocus()
        val focusedUrl = (rows.findFocus()?.tag as? NewsItem)?.url
        val selectedUrl = model.reading.value.item?.url
        val incoming = items.associateBy(NewsItem::url)
        val existing = mutableMapOf<String, LinearLayout>()
        for (index in rows.childCount - 1 downTo 0) {
            val row = rows.getChildAt(index) as? LinearLayout ?: continue
            val previous = row.tag as NewsItem
            if (incoming[previous.url] == previous) {
                existing[previous.url] = row
            } else {
                (row.getChildAt(row.childCount - 1) as? ImageView)?.let(CardImageLoader::clear)
                rows.removeViewAt(index)
            }
        }
        lastRowId = View.NO_ID
        var originalRow: View? = null
        for ((index, item) in items.withIndex()) {
            val row = existing[item.url] ?: itemView(item)
            if (rows.getChildAt(index) !== row) {
                if (row.parent === rows) rows.removeView(row)
                rows.addView(row, index, LinearLayout.LayoutParams(-1, -2).apply { topMargin = pt(5) })
            }
            if (item.url == selectedUrl) lastRowId = row.id
            if (item.url == focusedUrl) originalRow = row
        }
        if (lastRowId == View.NO_ID) lastRowId = rows.getChildAt(0)?.id ?: View.NO_ID
        if (hadListFocus) (originalRow ?: rows.findViewById<View>(lastRowId) ?: listScroll).requestFocus()
        highlightRow()
        rows.post { loadVisibleCovers() }
    }

    private fun loadVisibleCovers() {
        val top = listScroll.scrollY - pt(100)
        val bottom = listScroll.scrollY + listScroll.height + pt(170)
        for (index in 0 until rows.childCount) {
            val row = rows.getChildAt(index) as? LinearLayout ?: continue
            if (row.bottom <= top || row.top >= bottom) continue
            val image = row.getChildAt(row.childCount - 1) as? ImageView ?: continue
            CardImageLoader.loadPrepared(image)
        }
    }

    private fun itemView(item: NewsItem): LinearLayout = line().apply {
        id = View.generateViewId()
        tag = item
        nextFocusRightId = readerScroll.id
        centerItems()
        pad(12, 7)
        minimumHeight = pt(75)
        val body = column()
        val metadata = listOf(item.source, item.time).filter(String::isNotBlank).joinToString("  ·  ")
        body.addRow(label(metadata, 13, muted, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        body.addRow(label(item.title, 19, ink, true).apply {
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        })
        addView(body, LinearLayout.LayoutParams(0, -2, 1f))
        val image = item.image.ifBlank { NewsRepository.cachedArticle(item.url)?.image.orEmpty() }
        if (image.isNotBlank()) addThumbnail(this, image, defer = true)
        remoteControl {
            articleSelection?.cancel()
            lastRowId = id
            model.read(item)
            focusReader()
        }
        setOnFocusChangeListener { _, selected ->
            if (selected) {
                lastRowId = id
                articleSelection?.cancel()
                if (item.url != model.reading.value.item?.url) articleSelection = lifecycleScope.launch {
                    delay(SELECTION_DELAY_MS)
                    if (hasFocus()) model.read(item)
                }
            }
        }
    }

    private fun addThumbnail(row: LinearLayout, url: String, defer: Boolean) {
        row.addView(cover(url, defer), LinearLayout.LayoutParams(pt(116), pt(65)).apply { marginStart = pt(9) })
    }

    private fun fillSelectedThumbnail(item: NewsItem, url: String) {
        if (item.image.isNotBlank() || url.isBlank()) return
        for (index in 0 until rows.childCount) {
            val row = rows.getChildAt(index) as LinearLayout
            if ((row.tag as NewsItem).url != item.url) continue
            if (row.getChildAt(row.childCount - 1) !is ImageView) addThumbnail(row, url, defer = false)
            return
        }
    }

    private fun renderArticle(state: ReadingState) {
        val hadReaderFocus = reader.hasFocus()
        releaseSourcePage()
        if (hadReaderFocus) readerScroll.requestFocus()
        article.removeAllViews()
        sourceButton = null
        readerScroll.scrollTo(0, 0)
        val item = state.item
        articleLoading.isVisible = item != null && state.body == null && !state.unavailable
        readerTitle.text = item?.title.orEmpty()
        readerSource.text = item?.let { listOf(it.source, it.time).filter(String::isNotBlank).joinToString("  ·  ") }.orEmpty()
        if (item == null) return
        highlightRow()
        val body = state.body
        if (body == null) {
            if (state.unavailable) article.addRow(label("当前没有可阅读的正文", 20, muted), 22)
            return
        }
        fillSelectedThumbnail(item, body.image)

        if (body.webUrl.isNotBlank()) {
            val page = SourcePageView(
                this, body.webUrl, requireContent = true,
                onReady = {
                    if (readerScroll.hasFocus()) sourcePage?.focusContent()
                    readerScroll.visibility = View.INVISIBLE
                },
                onFailure = { model.discardUnreadable(item) },
            )
            sourcePage = page
            readerHost.addView(page, FrameLayout.LayoutParams(-1, -1))
            page.open()
            return
        }

        val image = body.image.ifBlank { item.image }
        if (image.isNotBlank()) {
            article.addView(ArticleCoverView(this, image), LinearLayout.LayoutParams(-1, pt(375)))
        }
        article.addRow(label(body.text, 23).apply {
            setLineSpacing(pt(8).toFloat(), 1.15f)
        }, 22)
        val openSource = button("打开来源网页") {
            startActivity(item.writeTo(Intent(this, WebArticleActivity::class.java)))
        }
        sourceButton = openSource
        article.addView(openSource, LinearLayout.LayoutParams(-2, -2).apply { topMargin = pt(25) })
    }

    override fun onDestroy() {
        if (sourcePage != null) releaseSourcePage()
        super.onDestroy()
    }

    private fun releaseSourcePage() {
        sourcePage?.let { page ->
            sourcePage = null
            readerHost.removeView(page)
            page.close()
        }
        readerScroll.visibility = View.VISIBLE
    }
}
