package com.yinjue.music.ui.search

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.yinjue.music.databinding.ItemSongBinding
import com.yinjue.music.data.model.Song

/** 搜索结果的列表适配器 */
class SongAdapter(
    private val onPlay: (Song) -> Unit,
    private val onDownload: (Song) -> Unit
) : ListAdapter<Song, SongAdapter.VH>(DIFF) {

    inner class VH(val binding: ItemSongBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemSongBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val song = getItem(position)
        val b = holder.binding

        b.tvIndex.text = String.format(java.util.Locale.US, "%02d", position + 1)
        b.tvTitle.text = song.displayTitle
        b.tvAuthor.text = song.displayAuthor

        if (song.pic.isNotBlank()) {
            b.ivCover.load(song.pic) {
                crossfade(150)
                placeholder(android.graphics.drawable.ColorDrawable(0x00000000))
                error(android.graphics.drawable.ColorDrawable(0x00000000))
            }
        } else {
            b.ivCover.setImageDrawable(null)
        }

        b.root.setOnClickListener { onPlay(song) }
        b.btnAction.setOnClickListener { onDownload(song) }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<Song>() {
            override fun areItemsTheSame(a: Song, b: Song) = a.key == b.key
            override fun areContentsTheSame(a: Song, b: Song) = a == b
        }
    }
}
