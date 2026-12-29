package com.yinjue.music.ui.player

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.yinjue.music.R
import com.yinjue.music.util.LyricLine
import com.yinjue.music.util.ThemeColors

/** 歌词列表：当前行高亮放大并显示中文译文；点某一行把该行时间交给外层跳转 */
class LyricAdapter(
    private val onLineClick: ((LyricLine) -> Unit)? = null
) : RecyclerView.Adapter<LyricAdapter.VH>() {

    private var lines: List<LyricLine> = emptyList()
    private var current = -1

    class VH(val text: TextView, val trans: TextView) : RecyclerView.ViewHolder(text.parent as View)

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
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_lyric, parent, false)
        return VH(view.findViewById(R.id.tv_line), view.findViewById(R.id.tv_trans))
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val line = lines[position]
        val tv = holder.text
        tv.text = line.text

        val active = position == current
        val primary = ThemeColors.textPrimary(tv.context)
        val dim = ThemeColors.textDim(tv.context)
        tv.setTextColor(if (active) primary else dim)
        tv.textSize = if (active) 18f else 15f
        tv.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)

        holder.trans.text = line.translation
        holder.trans.visibility = if (line.translation.isBlank()) View.GONE else View.VISIBLE
        holder.trans.setTextColor(if (active) ThemeColors.textSecondary(tv.context) else dim)

        // 只消费歌词行自身的点击（跳转时间），不冒泡到 RV 的「空白处返回唱片」
        tv.isClickable = true
        tv.setOnClickListener { onLineClick?.invoke(line) }
        holder.itemView.isClickable = true
        holder.itemView.setOnClickListener { onLineClick?.invoke(line) }
    }
}
