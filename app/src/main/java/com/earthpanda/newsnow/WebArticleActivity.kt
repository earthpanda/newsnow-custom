package com.earthpanda.newsnow

import android.os.Bundle
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import com.earthpanda.newsnow.model.NewsItem

class WebArticleActivity : TvActivity() {
    private var page: SourcePageView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val item = NewsItem.from(intent) ?: run { finish(); return }
        val container = column().apply { setBackgroundColor(backdrop); pad(20, 12) }
        val header = line().apply { centerItems() }
        val back = button("返回") { finish() }
        val sourceLabel = "来源网页 · " + item.source
        val status = label(sourceLabel, 15, accent)
        val sourcePage = SourcePageView(this, item.url, requireContent = false,
            onReady = { status.text = sourceLabel; page?.focusContent() },
            onFailure = { status.text = it + "，可重新加载" },
        )
        page = sourcePage
        header.addView(back)
        header.addView(status, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = pt(15) })
        header.addView(button("重新加载") {
            status.text = sourceLabel
            sourcePage.open()
        })
        container.addRow(header)
        container.addView(sourcePage, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = pt(10) })
        setContentView(container)
        back.requestFocus()
        sourcePage.open()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!sourcePage.goBack()) finish()
            }
        })
    }

    override fun onDestroy() {
        page?.close()
        page = null
        super.onDestroy()
    }
}
