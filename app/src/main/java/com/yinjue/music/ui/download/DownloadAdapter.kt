package com.yinjue.music.ui.download

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.yinjue.music.R
import com.yinjue.music.data.model.DownloadState
import com.yinjue.music.data.model.DownloadTask
import com.yinjue.music.databinding.ItemDownloadBinding
import com.yinjue.music.util.Format
import com.yinjue.music.util.ThemeColors

/** 下载任务列表 */
class DownloadAdapter(
    private val onAction: (DownloadTask) -> Unit,
    private val onClick: (DownloadTask) -> Unit
) : ListAdapter<DownloadTask, DownloadAdapter.VH>(DIFF) {

    inner class VH(val binding: ItemDownloadBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemDownloadBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val task = getItem(position)
        val b = holder.binding
        val ctx = b.root.context

        b.tvTitle.text = task.song.displayTitle
        b.tvAuthor.text = task.song.displayAuthor

        if (task.song.pic.isNotBlank()) {
            b.ivCover.load(task.song.pic) { crossfade(150) }
        } else {
            b.ivCover.setImageDrawable(null)
        }

        when (task.state) {
            DownloadState.DOWNLOADING -> {
                b.tvPct.text = "${task.progress}%"
                b.tvPct.setTextColor(ThemeColors.orange(ctx))
                b.pbItem.visibility = View.VISIBLE
                b.pbItem.progress = task.progress
                val speed = if (task.speed > 0) " · ${Format.speed(task.speed)}" else ""
                b.tvMeta.text = "${Format.size(task.downloaded)} / ${Format.size(task.total)}$speed"
                b.btnAction.setImageResource(R.drawable.ic_pause)
                b.btnAction.visibility = View.VISIBLE
            }

            DownloadState.QUEUED -> {
                b.tvPct.text = ctx.getString(R.string.state_waiting)
                b.tvPct.setTextColor(ThemeColors.textDim(ctx))
                b.pbItem.visibility = View.VISIBLE
                b.pbItem.progress = 0
                b.tvMeta.text = ctx.getString(R.string.state_queued)
                b.btnAction.setImageResource(R.drawable.ic_pause)
                b.btnAction.visibility = View.VISIBLE
            }

            DownloadState.PAUSED -> {
                b.tvPct.text = ctx.getString(R.string.state_paused)
                b.tvPct.setTextColor(ThemeColors.textSecondary(ctx))
                b.pbItem.visibility = View.VISIBLE
                b.pbItem.progress = task.progress
                b.tvMeta.text = "${Format.size(task.downloaded)} / ${Format.size(task.total)}"
                b.btnAction.setImageResource(R.drawable.ic_play)
                b.btnAction.visibility = View.VISIBLE
            }

            DownloadState.FAILED -> {
                b.tvPct.text = ctx.getString(R.string.state_failed)
                b.tvPct.setTextColor(ThemeColors.accent(ctx))
                b.pbItem.visibility = View.VISIBLE
                b.pbItem.progress = task.progress
                b.tvMeta.text = task.error ?: ctx.getString(R.string.state_failed)
                b.btnAction.setImageResource(R.drawable.ic_play)
                b.btnAction.visibility = View.VISIBLE
            }

            DownloadState.DONE -> {
                b.tvPct.text = ""
                b.pbItem.visibility = View.GONE
                val sizePart = if (task.total > 0) " · ${Format.size(task.total)}" else ""
                val lrcPart = if (task.lrcDone) " · LRC" else ""
                b.tvMeta.text = ctx.getString(R.string.downloaded) + sizePart + lrcPart
                b.btnAction.visibility = View.GONE
            }
        }

        b.btnAction.setOnClickListener { onAction(task) }
        b.root.setOnClickListener { onClick(task) }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<DownloadTask>() {
            override fun areItemsTheSame(a: DownloadTask, b: DownloadTask) = a.key == b.key
            override fun areContentsTheSame(a: DownloadTask, b: DownloadTask) = a == b
        }
    }
}
