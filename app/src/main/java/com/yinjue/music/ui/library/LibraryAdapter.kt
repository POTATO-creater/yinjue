package com.yinjue.music.ui.library

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.yinjue.music.R
import com.yinjue.music.data.local.LocalTrack
import com.yinjue.music.databinding.ItemLibraryBinding
import com.yinjue.music.util.Format
import com.yinjue.music.util.ThemeColors

/**
 * 列表行数据：把「是否选中」「是否多选模式」一起塞进列表项，
 * 这样交给 DiffUtil 处理，不用 notifyDataSetChanged。
 */
data class LibRow(
    val track: LocalTrack,
    val checked: Boolean,
    val selectionMode: Boolean
)

class LibraryAdapter(
    private val onPlay: (LocalTrack, Int) -> Unit,
    private val onLongPress: (LocalTrack) -> Unit,
    private val onToggleSelect: (LocalTrack) -> Unit,
    private val onDelete: (LocalTrack) -> Unit
) : ListAdapter<LibRow, LibraryAdapter.VH>(DIFF) {

    inner class VH(val binding: ItemLibraryBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemLibraryBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val row = getItem(position)
        val track = row.track
        val b = holder.binding

        b.tvTitle.text = track.title
        b.tvSub.text = "${track.artist} · ${Format.size(track.audioSize)}"

        // 无损标 SQ，其余标 HQ
        val isSq = track.ext == "flac" || track.ext == "wav"
        b.tvTag.setText(if (isSq) R.string.tag_sq else R.string.tag_hq)
        b.tvTag.setBackgroundResource(
            if (isSq) R.drawable.bg_tag_sq else R.drawable.bg_tag_hq
        )
        b.tvTag.setTextColor(
            if (isSq) ThemeColors.gold(b.root.context) else ThemeColors.textSecondary(b.root.context)
        )

        b.ivLrc.visibility = if (track.hasLrc) View.VISIBLE else View.GONE

        if (track.picUrl.isNotBlank()) {
            b.ivCover.load(track.picUrl) { crossfade(150) }
        } else {
            b.ivCover.setImageDrawable(null)
        }

        // 多选状态
        b.checkWrap.visibility = if (row.selectionMode) View.VISIBLE else View.GONE
        b.checkWrap.setBackgroundResource(
            if (row.checked) R.drawable.bg_check_on else R.drawable.bg_check_off
        )
        b.ivCheck.visibility = if (row.checked) View.VISIBLE else View.GONE

        b.root.setOnClickListener {
            if (row.selectionMode) onToggleSelect(track) else onPlay(track, position)
        }
        b.root.setOnLongClickListener {
            onLongPress(track)
            true
        }
        b.btnMore.setOnClickListener {
            if (row.selectionMode) onToggleSelect(track) else onDelete(track)
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<LibRow>() {
            override fun areItemsTheSame(a: LibRow, b: LibRow) = a.track.audioPath == b.track.audioPath
            override fun areContentsTheSame(a: LibRow, b: LibRow) = a == b
        }
    }
}
