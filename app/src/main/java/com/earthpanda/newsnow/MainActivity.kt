package com.earthpanda.newsnow

import android.app.Dialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.PrecomputedText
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
import androidx.leanback.widget.VerticalGridView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import com.earthpanda.newsnow.homecontent.HomeNews
import com.earthpanda.newsnow.model.Feed
import com.earthpanda.newsnow.model.NewsItem
import com.earthpanda.newsnow.updater.AppUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : TvActivity() {
    private companion object {
        const val SELECTION_DELAY_MS = 500L
        const val UPDATE_REPOSITORY = "earthpanda/newsnow-custom"
    }

    private val model: MainViewModel by viewModels()
    private lateinit var current: Feed
    private lateinit var settingsControl: ImageView
    private lateinit var sources: VerticalGridView
    private lateinit var sourceAdapter: TvColumnAdapter<Feed, TextView>
    private lateinit var listTitle: TextView
    private lateinit var status: TextView
    private lateinit var listLoading: LoadingView
    private lateinit var listProgress: LoadingView
    private lateinit var rows: VerticalGridView
    private lateinit var articleAdapter: TvColumnAdapter<NewsItem, ArticleRow>
    private lateinit var reader: LinearLayout
    private lateinit var readerHost: FrameLayout
    private lateinit var articleLoading: LoadingView
    private lateinit var readerTitle: TextView
    private lateinit var readerSource: TextView
    private var sourcePage: SourcePageView? = null
    private lateinit var article: LinearLayout
    private lateinit var readerScroll: ScrollView
    private var sourceButton: View? = null
    private var lastRowUrl: String? = null
    private var pendingRowFocus: String? = null
    private var openingArticle: String? = null
    private var sourceSelection: Job? = null
    private var articleSelection: Job? = null
    private var highlightedSource: TextView? = null
    private var highlightedRow: View? = null
    private var renderedReading: ReadingState? = null
    private val thumbnailWork = Runnable { loadVisibleThumbnails() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch(Dispatchers.IO) { AppUpdater.cleanupInstalled(applicationContext) }
        val initial = model.state.value.feed
        if (initial == null) {
            setContentView(label("暂无已验证的正文来源", 26).apply { setBackgroundColor(backdrop); pad(34, 26) })
            return
        }
        current = savedInstanceState?.getString("feed")?.let { id -> model.sources.firstOrNull { it.id == id } } ?: initial

        val shell = line().apply {
            isBaselineAligned = false
            setBackgroundColor(backdrop)
            pad(28, 20)
        }
        settingsControl = ImageView(this).apply {
            contentDescription = getString(R.string.settings)
            setImageResource(R.drawable.ic_settings)
            imageTintList = ColorStateList.valueOf(ink)
            pad(8, 8)
            remoteControl { showSettings() }
        }
        val navigation = column().apply {
            addRow(line().apply {
                centerItems()
                addView(label(getString(R.string.app_name), 26, accent, true).apply { pad(8, 6) },
                    LinearLayout.LayoutParams(0, -2, 1f))
                addView(settingsControl, LinearLayout.LayoutParams(pt(44), pt(44)).apply { marginEnd = pt(3) })
            })
        }
        sourceAdapter = TvColumnAdapter(Feed::id, ::sourceControl, ::bindSource)
        sources = tvColumn(12).apply {
            setPadding(0, pt(3), pt(3), pt(8))
            adapter = sourceAdapter
        }
        navigation.addView(sources, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = pt(9) })
        shell.addView(navigation, LinearLayout.LayoutParams(0, -1, 11f).apply { marginEnd = pt(18) })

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

        articleAdapter = TvColumnAdapter(NewsItem::url, { ArticleRow(this) }, ::bindArticle, ArticleRow::recycle)
        rows = tvColumn(16).apply {
            setPadding(0, pt(8), 0, pt(9))
            adapter = articleAdapter
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    if (newState == RecyclerView.SCROLL_STATE_IDLE) scheduleThumbnails()
                    else removeCallbacks(thumbnailWork)
                }
            })
        }
        listLoading = LoadingView(this)
        val listHost = FrameLayout(this).apply {
            addView(rows, FrameLayout.LayoutParams(-1, -1))
            addView(listLoading, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        listing.addView(listHost, LinearLayout.LayoutParams(-1, 0, 1f))
        shell.addView(listing, LinearLayout.LayoutParams(0, -1, 20f).apply { marginEnd = pt(20) })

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
            isFocusable = false
        }
        articleLoading = LoadingView(this)
        readerHost = FrameLayout(this).apply {
            id = View.generateViewId()
            isFocusable = true
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            addView(readerScroll, FrameLayout.LayoutParams(-1, -1))
            addView(articleLoading, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        reader.addView(readerHost, LinearLayout.LayoutParams(-1, 0, 1f))
        shell.addView(reader, LinearLayout.LayoutParams(0, -1, 69f))
        setContentView(shell)
        val readerOutline = surface(Color.TRANSPARENT, accent)
        shell.viewTreeObserver.addOnGlobalFocusChangeListener { _, _ ->
            val outline = if (reader.hasFocus()) readerOutline else null
            if (reader.foreground !== outline) reader.foreground = outline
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

        sourceAdapter.submit(model.sources)
        if (!openContent(intent)) {
            focusSource()
            model.select(current)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                scheduleThumbnails()
                launch { model.state.collect(::renderList) }
                launch {
                    model.reading.collectLatest { reading ->
                        if (renderedReading == reading) return@collectLatest
                        renderedReading = null
                        renderArticle(reading)
                        renderedReading = reading
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::sources.isInitialized) openContent(intent)
    }

    private fun openContent(intent: Intent): Boolean {
        if (intent.action != Intent.ACTION_VIEW) return false
        val target = HomeNews.target(this, intent.getStringExtra(HomeNews.ACTION_EXTRA)) ?: return false
        sourceSelection?.cancel()
        articleSelection?.cancel()
        pendingRowFocus = null
        openingArticle = target.article?.url
        if (target.article == null) {
            sources.focusPosition(sourceAdapter.items.indexOf(target.feed))
        }
        model.select(target.feed, target = target.article)
        if (target.article != null) renderList(model.state.value)
        return true
    }

    override fun onStart() {
        super.onStart()
        AppUpdater.checkAndPrompt(this, lifecycleScope, UPDATE_REPOSITORY, interactive = false)
    }

    override fun onStop() {
        AppUpdater.cancelCheck(this)
        super.onStop()
    }

    private fun showSettings() {
        val dialog = Dialog(this)
        val check = button(getString(R.string.check_for_updates)) {
            AppUpdater.checkAndPrompt(this, lifecycleScope, UPDATE_REPOSITORY)
        }
        dialog.setContentView(column().apply {
            background = surface(readingPanel, divider)
            pad(26, 22)
            addRow(label(getString(R.string.settings), 26, ink, true))
            addRow(label(getString(R.string.current_version, AppUpdater.currentVersion(this@MainActivity)), 19, muted), 12)
            addRow(check, 20)
        })
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()
        dialog.window?.setLayout(pt(440), ViewGroup.LayoutParams.WRAP_CONTENT)
        check.requestFocus()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::current.isInitialized) outState.putString("feed", current.id)
        super.onSaveInstanceState(outState)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && ::reader.isInitialized) {
            if (openingArticle != null && event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) {
                openingArticle = null
                pendingRowFocus = null
            }
            val handled = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> focusPreviousPane()
                KeyEvent.KEYCODE_DPAD_RIGHT -> when {
                    sources.hasFocus() -> {
                        if (sourceSelection?.isActive != true) focusList()
                        true
                    }
                    rows.hasFocus() -> {
                        if (articleSelection?.isActive != true) focusReader()
                        true
                    }
                    else -> false
                }
                KeyEvent.KEYCODE_DPAD_UP -> moveVertically(-1)
                KeyEvent.KEYCODE_DPAD_DOWN -> moveVertically(1)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER ->
                    readerHost.isFocused && sourcePage?.focusContent() == true
                else -> false
            }
            if (handled) return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun focusList(): Boolean {
        val url = lastRowUrl ?: model.reading.value.item?.url
        val position = articleAdapter.items.indexOfFirst { it.url == url }.coerceAtLeast(0)
        return rows.focusPosition(position)
    }

    private fun focusSource(): Boolean {
        pendingRowFocus = null
        return sources.focusPosition(sourceAdapter.items.indexOf(current))
    }

    private fun focusReader(): Boolean {
        pendingRowFocus = null
        return readerHost.requestFocus()
    }

    private fun focusPreviousPane(): Boolean = when {
        reader.hasFocus() -> focusList() || focusSource()
        rows.hasFocus() -> focusSource()
        else -> false
    }

    private fun moveVertically(step: Int): Boolean {
        if (settingsControl.hasFocus()) {
            if (step > 0) sources.focusPosition(0)
            return true
        }
        if (reader.hasFocus()) {
            scrollReader(step)
            return true
        }
        val column = when {
            sources.hasFocus() -> sources
            rows.hasFocus() -> rows
            else -> return false
        }
        val holder = column.findFocus()?.let(column::findContainingViewHolder)
        val index = holder?.bindingAdapterPosition ?: column.selectedPosition
        val count = column.adapter?.itemCount ?: 0
        if (column === sources && index == 0 && step < 0) return settingsControl.requestFocus()
        return index + step !in 0 until count
    }

    private fun scrollReader(step: Int) {
        val distance = pt(step * 140)
        if (sourcePage?.scrollContent(distance) == true) return
        if (step > 0 && !readerScroll.canScrollVertically(1)) {
            sourceButton?.requestFocus()
        } else {
            focusReader()
            readerScroll.scrollBy(0, distance)
        }
    }

    private fun sourceControl() = button("") {}.apply {
        isFocusableInTouchMode = true
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        minimumHeight = pt(52)
    }

    private fun bindSource(control: TextView, feed: Feed) {
        control.tag = feed
        control.text = feed.label
        styleSource(control, sources.findFocus()?.let { it === control } ?: (feed == current))
        control.setOnClickListener {
            pendingRowFocus = null
            sourceSelection?.cancel()
            when {
                feed != current -> model.select(feed)
                model.state.value.error != null -> model.select(feed, refresh = true)
                else -> focusList()
            }
        }
        control.setOnFocusChangeListener { view, focused ->
            if (!focused || pendingRowFocus != null || openingArticle != null) return@setOnFocusChangeListener
            sourceSelection?.cancel()
            if (feed != current) sourceSelection = lifecycleScope.launch {
                delay(SELECTION_DELAY_MS)
                if (view.hasFocus() && view.tag == feed) model.select(feed)
            }
        }
    }

    private fun styleSource(control: TextView, active: Boolean) {
        control.isActivated = active
        control.setTextColor(if (active) accent else ink)
    }

    private fun highlightSource() {
        val selected = (sources.findFocus() as? TextView)
            ?: sources.findViewHolderForAdapterPosition(sourceAdapter.items.indexOf(current))?.itemView as? TextView
        if (highlightedSource === selected) return
        highlightedSource?.let { styleSource(it, false) }
        selected?.let { styleSource(it, true) }
        highlightedSource = selected
    }

    private fun highlightRow() {
        val selectedUrl = model.reading.value.item?.url
        val position = articleAdapter.items.indexOfFirst { it.url == selectedUrl }
        val selected = rows.findFocus()
            ?: if (position >= 0) rows.findViewHolderForAdapterPosition(position)?.itemView else null
        if (highlightedRow === selected) return
        highlightedRow?.isActivated = false
        selected?.isActivated = true
        highlightedRow = selected
        scheduleThumbnails()
    }

    private fun scheduleThumbnails() {
        rows.removeCallbacks(thumbnailWork)
        rows.postDelayed(thumbnailWork, 90)
    }

    private fun loadVisibleThumbnails() {
        if (!rows.isShown || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) ||
            rows.scrollState != RecyclerView.SCROLL_STATE_IDLE) return
        var started = 0
        for (index in 0 until rows.childCount) {
            val row = rows.getChildAt(index) as ArticleRow
            if (row.bottom <= rows.paddingTop || row.top >= rows.height - rows.paddingBottom) continue
            if (row.loadThumbnail() && ++started == 2) {
                rows.postOnAnimation(thumbnailWork)
                return
            }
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
            lastRowUrl = null
            pendingRowFocus = null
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

        val next = items.orEmpty()
        val focusedUrl = (rows.findFocus()?.tag as? NewsItem)?.url
        val targetUrl = openingArticle
        if (targetUrl != null) {
            lastRowUrl = targetUrl
            pendingRowFocus = targetUrl
        } else if (!changed && focusedUrl != null && next.isNotEmpty() && next.none { it.url == focusedUrl }) {
            val previousIndex = articleAdapter.items.indexOfFirst { it.url == focusedUrl }
            val replacement = next[previousIndex.coerceIn(0, next.lastIndex)].url
            articleSelection?.cancel()
            lastRowUrl = replacement
            pendingRowFocus = replacement
        }
        articleAdapter.submit(next)
        if (changed) rows.selectedPosition = 0
        pendingRowFocus?.let { url ->
            rows.post {
                val position = articleAdapter.items.indexOfFirst { it.url == url }
                rows.focusPosition(position) { pendingRowFocus == url && (openingArticle == url || !reader.hasFocus()) }
                if (openingArticle == url && (rows.findFocus()?.tag as? NewsItem)?.url == url) {
                    openingArticle = null
                    pendingRowFocus = null
                }
            }
        }
        highlightRow()
    }

    private fun bindArticle(row: ArticleRow, item: NewsItem) {
        row.bind(item)
        scheduleThumbnails()
        val highlighted = (rows.findFocus()?.tag as? NewsItem)?.url ?: model.reading.value.item?.url
        row.isActivated = item.url == highlighted
        row.setOnClickListener {
            articleSelection?.cancel()
            lastRowUrl = item.url
            model.read(item, retryUnavailable = true)
            focusReader()
        }
        row.setOnFocusChangeListener { view, focused ->
            if (!focused) return@setOnFocusChangeListener
            val pending = pendingRowFocus
            if (pending != null && pending != item.url) return@setOnFocusChangeListener
            if (openingArticle == item.url) openingArticle = null
            pendingRowFocus = null
            lastRowUrl = item.url
            articleSelection?.cancel()
            if (item.url != model.reading.value.item?.url) articleSelection = lifecycleScope.launch {
                delay(SELECTION_DELAY_MS)
                if (view.hasFocus() && view.tag == item) model.read(item)
            }
        }
    }

    private suspend fun renderArticle(state: ReadingState) {
        if (reader.hasFocus()) focusReader()
        releaseSourcePage()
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
        if (body.webUrl.isNotBlank()) {
            val page = SourcePageView(
                this, body.webUrl, requireContent = true,
                onReady = {
                    readerScroll.visibility = View.INVISIBLE
                },
                onFailure = { model.markUnavailable(item) },
            )
            sourcePage = page
            readerHost.addView(page, FrameLayout.LayoutParams(-1, -1))
            page.open()
            return
        }

        val content = label("", 24, readingInk).apply {
            setPadding(pt(36), 0, pt(36), 0)
            setLineSpacing(pt(9).toFloat(), 1.17f)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && body.text.length >= 500) {
            articleLoading.isVisible = true
            val metrics = content.textMetricsParams
            content.text = withContext(Dispatchers.Default) { PrecomputedText.create(body.text, metrics) }
            articleLoading.isVisible = false
        } else {
            content.text = body.text
        }
        val image = body.image.ifBlank { item.image }
        if (image.isNotBlank()) {
            val fallback = item.image.takeIf { it.isNotBlank() && it != image }
            article.addView(ArticleCoverView(this, image, fallback), LinearLayout.LayoutParams(-1, pt(375)))
        }
        article.addRow(content, 22)
        val openSource = button("打开来源网页") {
            startActivity(item.writeTo(Intent(this, WebArticleActivity::class.java)))
        }
        sourceButton = openSource
        article.addView(openSource, LinearLayout.LayoutParams(-2, -2).apply { topMargin = pt(25) })
    }

    override fun onDestroy() {
        if (::rows.isInitialized) rows.removeCallbacks(thumbnailWork)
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
