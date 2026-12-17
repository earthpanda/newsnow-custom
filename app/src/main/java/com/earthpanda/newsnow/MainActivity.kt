package com.earthpanda.newsnow

import android.content.Intent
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
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.earthpanda.newsnow.model.Feed
import com.earthpanda.newsnow.model.NewsItem
import kotlinx.coroutines.launch

class MainActivity : TvActivity() {
    private val model: MainViewModel by viewModels()
    private lateinit var current: Feed
    private lateinit var sources: LinearLayout
    private val sourceControls = mutableMapOf<Feed, TextView>()
    private lateinit var listTitle: TextView
    private lateinit var status: TextView
    private lateinit var listLoading: LoadingView
    private lateinit var refreshLoading: LoadingView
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
        val top = line().apply { centerItems(); pad(4, 4) }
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
        refreshLoading = LoadingView(this, compact = true)
        top.addView(refreshLoading, LinearLayout.LayoutParams(-2, -2).apply { marginStart = pt(8) })
        top.addView(button("刷新") { model.select(current, refresh = true) },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = pt(8) })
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
                KeyEvent.KEYCODE_DPAD_LEFT -> when {
                    reader.hasFocus() -> focusList() || sourceControls[current]?.requestFocus() == true
                    rows.hasFocus() -> sourceControls[current]?.requestFocus() == true
                    else -> false
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> when {
                    sources.hasFocus() -> {
                        focusList()
                        true
                    }
                    rows.hasFocus() -> focusReader()
                    else -> false
                }
                KeyEvent.KEYCODE_DPAD_UP -> scrollReader(View.FOCUS_UP)
                KeyEvent.KEYCODE_DPAD_DOWN -> scrollReader(View.FOCUS_DOWN)
                else -> false
            }
            if (handled) return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun focusList() = (rows.findViewById<View>(lastRowId) ?: rows.getChildAt(0))?.requestFocus() == true

    private fun focusReader() = sourcePage?.focusContent() == true || readerScroll.requestFocus()

    private fun scrollReader(direction: Int): Boolean {
        if (!readerScroll.hasFocus() || sourcePage != null) return false
        if (direction == View.FOCUS_DOWN && !readerScroll.canScrollVertically(1)) {
            sourceButton?.requestFocus()
        } else {
            readerScroll.requestFocus()
            readerScroll.scrollBy(0, pt(if (direction == View.FOCUS_DOWN) 140 else -140))
        }
        return true
    }

    private fun createSourceControls() {
        for (feed in model.sources) {
            val control = button(feed.label) {
                if (feed == current) focusList()
                else model.select(feed)
            }.apply {
                isFocusableInTouchMode = true
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                minimumHeight = pt(48)
            }
            sourceControls[feed] = control
            sources.addRow(control, 5)
        }
        highlightSource(current, true)
    }

    private fun highlightSource(feed: Feed, active: Boolean) {
        sourceControls[feed]?.apply {
            isActivated = active
            setTextColor(if (active) accent else ink)
        }
    }

    private fun renderList(state: FeedState) {
        val feed = state.feed ?: return
        val changed = feed != current
        if (changed) {
            highlightSource(current, false)
            current = feed
            highlightSource(feed, true)
            listTitle.text = feed.label
            lastRowId = View.NO_ID
            listScroll.scrollTo(0, 0)
        }

        val items = state.items
        listLoading.isVisible = state.loading && items.isNullOrEmpty()
        refreshLoading.isVisible = state.loading && !items.isNullOrEmpty()
        status.text = when {
            state.loading && items.isNullOrEmpty() -> ""
            state.error != null -> if (items.isNullOrEmpty()) "加载失败" else "${items.size} 条 · 上次结果"
            else -> "${items?.size ?: 0} 条"
        }

        if (changed || rendered !== items) {
            rendered = items
            replaceRows(items.orEmpty())
        }
    }

    private fun replaceRows(items: List<NewsItem>) {
        val focusedUrl = rows.findFocus()?.tag as? String
        val selectedUrl = model.reading.value.item?.url
        for (index in 0 until rows.childCount) {
            val row = rows.getChildAt(index) as? LinearLayout ?: continue
            (row.getChildAt(row.childCount - 1) as? ImageView)?.let(CardImageLoader::clear)
        }
        rows.removeAllViews()
        lastRowId = View.NO_ID
        var firstId = View.NO_ID
        for ((index, item) in items.withIndex()) {
            val row = itemView(item)
            row.id = View.generateViewId()
            row.tag = item.url
            row.isActivated = item.url == selectedUrl
            row.nextFocusRightId = readerScroll.id
            if (index == 0) firstId = row.id
            rows.addRow(row, 5)
            if (item.url == selectedUrl) lastRowId = row.id
            if (item.url == focusedUrl) row.requestFocus()
        }
        if (lastRowId == View.NO_ID) lastRowId = firstId
        if (items.isNotEmpty() && items.none { it.url == selectedUrl }) model.read(items.first())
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

    private fun itemView(item: NewsItem): View = line().apply {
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
        if (item.image.isNotBlank()) addView(cover(item.image, defer = true),
            LinearLayout.LayoutParams(pt(116), pt(65)).apply { marginStart = pt(9) })
        remoteControl {
            lastRowId = id
            model.read(item)
            focusReader()
        }
        setOnFocusChangeListener { _, selected ->
            if (selected) {
                lastRowId = id
                model.read(item)
            }
        }
    }

    private fun renderArticle(state: ReadingState) {
        releaseSourcePage()
        if (readerScroll.hasFocus()) readerScroll.requestFocus()
        article.removeAllViews()
        sourceButton = null
        readerScroll.scrollTo(0, 0)
        val item = state.item
        articleLoading.isVisible = item != null && state.body == null && !state.unavailable
        readerTitle.text = item?.title.orEmpty()
        readerSource.text = item?.let { listOf(it.source, it.time).filter(String::isNotBlank).joinToString("  ·  ") }.orEmpty()
        if (item == null) return
        for (i in 0 until rows.childCount) {
            rows.getChildAt(i).let { it.isActivated = it.tag == item.url }
        }
        val body = state.body
        if (body == null) {
            if (state.unavailable) article.addRow(label("当前没有可阅读的正文", 20, muted), 22)
            return
        }

        if (body.webUrl.isNotBlank()) {
            val page = SourcePageView(
                this, body.webUrl, requireContent = true,
                onReady = {
                    val readingFocused = readerScroll.hasFocus()
                    readerScroll.visibility = View.INVISIBLE
                    if (readingFocused) sourcePage?.focusContent()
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
            val slot = line()
            slot.addView(cover(image).apply { scaleType = ImageView.ScaleType.FIT_CENTER },
                LinearLayout.LayoutParams(-1, pt(375)))
            article.addRow(slot)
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
