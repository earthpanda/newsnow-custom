package com.earthpanda.newsnow

import android.content.Context
import android.view.Gravity
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.view.isVisible
import com.earthpanda.newsnow.data.NewsRepository

internal class SourcePageView(
    context: Context,
    private val url: String,
    private val requireContent: Boolean,
    private val onReady: () -> Unit,
    private val onFailure: (String) -> Unit,
) : FrameLayout(context) {
    private var pending = false
    private val timeout = Runnable {
        if (pending) fail("来源网页加载超时或没有可显示的内容")
    }
    private val checkContent = Runnable { validateVisibleContent() }
    private val loading = LoadingView(context)
    private val web = WebView(context).apply {
        setBackgroundColor(readingPanel)
        alpha = 0f
        isFocusable = false
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setSupportMultipleWindows(false)
        settings.mediaPlaybackRequiresUserGesture = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.textZoom = TV_TEXT_ZOOM
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                !NewsRepository.isWebUrl(request.url.toString())

            override fun onPageCommitVisible(view: WebView, url: String) {
                if (!pending) return
                if (requireContent) validateVisibleContent() else show()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && pending) fail("来源网页暂时无法打开")
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, error: WebResourceResponse) {
                if (request.isForMainFrame && pending) fail("来源网页返回 HTTP " + error.statusCode)
            }
        }
    }

    init {
        addView(web, LayoutParams(-1, -1))
        addView(loading, LayoutParams(-2, -2, Gravity.CENTER))
    }

    fun open() {
        if (!NewsRepository.isWebUrl(url)) {
            fail("来源没有可用网页")
            return
        }
        removeCallbacks(timeout)
        removeCallbacks(checkContent)
        pending = true
        loading.isVisible = true
        postDelayed(timeout, 10_000)
        web.alpha = 0f
        web.isFocusable = false
        web.loadUrl(url)
    }

    fun focusContent(): Boolean = web.isFocusable && web.requestFocus()

    fun scrollContent(distance: Int): Boolean {
        if (!web.isFocusable) return false
        web.scrollBy(0, distance)
        return true
    }

    fun goBack(): Boolean {
        if (!web.canGoBack()) return false
        web.goBack()
        return true
    }

    fun close() {
        pending = false
        loading.isVisible = false
        removeCallbacks(timeout)
        removeCallbacks(checkContent)
        web.stopLoading()
        removeView(web)
        web.destroy()
    }

    private fun validateVisibleContent() {
        if (!pending) return
        web.evaluateJavascript(CONTENT_CHECK) { result ->
            if (pending) {
                if (result == "true") show()
                else postDelayed(checkContent, 500)
            }
        }
    }

    private fun show() {
        pending = false
        loading.isVisible = false
        removeCallbacks(timeout)
        removeCallbacks(checkContent)
        web.alpha = 1f
        web.isFocusable = true
        onReady()
    }

    private fun fail(message: String) {
        pending = false
        loading.isVisible = false
        removeCallbacks(timeout)
        removeCallbacks(checkContent)
        web.stopLoading()
        onFailure(message)
    }

    companion object {
        private val CONTENT_CHECK = """
            (function () {
              const visible = el => {
                const box = el.getBoundingClientRect();
                const style = getComputedStyle(el);
                return box.width > 0 && box.height > 0 && style.display !== 'none' && style.visibility !== 'hidden';
              };
              const body = document.body;
              if (!body) return false;
              const gate = /(打开|下载|前往|请在)\s*[\u3400-\u9fff]{0,10}\s*(App|客户端)\s*(内)?\s*(看|观看|浏览|阅读|查看)?\s*(完整|全部|全文)|请登录.{0,8}(查看|阅读)|subscribe to continue reading/i;
              const text = body.innerText.trim();
              if (gate.test(text)) return false;
              const paragraphs = Array.from(body.querySelectorAll('p, [itemprop=articleBody]'))
                .filter(el => visible(el) && !el.closest('header, footer, nav, aside'))
                .map(el => el.innerText.trim()).filter(line => line.length >= 25);
              if (paragraphs.join(' ').length >= 120) return true;
              const cards = Array.from(body.querySelectorAll('main a[href], [role=main] a[href], article a[href]'))
                .filter(el => visible(el) && el.querySelector('img, video') && el.innerText.trim().length >= 12);
              return cards.length >= 2 || Array.from(body.querySelectorAll('video')).some(el => visible(el) && el.readyState >= 2);
            })()
        """.trimIndent()
    }
}
