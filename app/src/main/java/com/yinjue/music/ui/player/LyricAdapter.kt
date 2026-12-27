package com.yinjue.music.ui.player

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.yinjue.music.R
import com.yinjue.music.util.LyricLine
import com.yinjue.music.util.ThemeColors

/** 歌词列表：当前行高亮放大，颜色跟随当前主题；点任意一行通知外层切回唱片 */
class LyricAdapter(
    private val onLineClick: (() -> Unit)? = null
) : RecyclerView.Adapter<LyricAdapter.VH>() {

    private var lines: List<LyricLine> = emptyList()
    private var current = -1

    class VH(val text: TextView) : RecyclerView.ViewHolder(text)

    fun submit(list: List<LyricLine>) {
        lines = list
        current = -1
        notifyDataSetChanged()
    }

    fun currentIndex(): Int = current

    fun setCurrent(index: Int) {
        if (index == current) return
        val old = current
        current = index
        if (old in lines.indices) notifyItemChanged(old)
        if (index in lines.indices) notifyItemChanged(index)
    }

    override fun getItemCount(): Int = lines.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val tv = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_lyric, parent, false) as TextView
        return VH(tv)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val line = lines[position]
        val tv = holder.text
        tv.text = line.text

        val active = position == current
        tv.setTextColor(
            if (active) ThemeColors.textPrimary(tv.context) else ThemeColors.textDim(tv.context)
        )
        tv.textSize = if (active) 18f else 15f
        tv.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
        tv.setOnClickListener { onLineClick?.invoke() }
    }
}
