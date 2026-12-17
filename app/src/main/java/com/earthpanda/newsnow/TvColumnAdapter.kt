package com.earthpanda.newsnow

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.leanback.widget.BaseGridView
import androidx.leanback.widget.VerticalGridView
import androidx.leanback.widget.ViewHolderTask
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView

internal fun Context.tvColumn(spacing: Int) = VerticalGridView(this).apply {
    setNumColumns(1)
    setVerticalSpacing(pt(spacing))
    setWindowAlignment(BaseGridView.WINDOW_ALIGN_BOTH_EDGE)
    setFocusScrollStrategy(BaseGridView.FOCUS_SCROLL_ALIGNED)
    setSmoothScrollMaxPendingMoves(3)
    setHasFixedSize(true)
    itemAnimator = null
    isVerticalScrollBarEnabled = false
    isHorizontalScrollBarEnabled = false
    clipToPadding = false
}

internal fun VerticalGridView.focusPosition(position: Int, shouldFocus: () -> Boolean = { true }): Boolean {
    if (!shouldFocus() || position !in 0 until (adapter?.itemCount ?: 0)) return false
    if (findViewHolderForAdapterPosition(position)?.itemView?.requestFocus() == true) return true
    setSelectedPosition(position, object : ViewHolderTask {
        override fun run(holder: RecyclerView.ViewHolder) {
            if (shouldFocus()) holder.itemView.requestFocus()
        }
    })
    return true
}

internal class TvColumnAdapter<T : Any, V : View>(
    private val key: (T) -> String,
    private val create: () -> V,
    private val bind: (V, T) -> Unit,
    private val recycle: (V) -> Unit = {},
) : RecyclerView.Adapter<TvColumnAdapter.Holder<V>>() {
    class Holder<V : View>(val view: V) : RecyclerView.ViewHolder(view)

    var items: List<T> = emptyList()
        private set

    fun submit(next: List<T>) {
        val previous = items
        if (previous == next) return
        val changes = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = previous.size
            override fun getNewListSize() = next.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int) =
                key(previous[oldItemPosition]) == key(next[newItemPosition])
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int) =
                previous[oldItemPosition] == next[newItemPosition]
        })
        items = next
        changes.dispatchUpdatesTo(this)
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(create().apply {
        layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    })

    override fun onBindViewHolder(holder: Holder<V>, position: Int) {
        bind(holder.view, items[position])
    }

    override fun onViewRecycled(holder: Holder<V>) {
        recycle(holder.view)
        super.onViewRecycled(holder)
    }
}
