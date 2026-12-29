package com.yinjue.music.ui.ncm

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.yinjue.music.R
import com.yinjue.music.data.model.NcmHit
import com.yinjue.music.databinding.ItemNcmHitBinding

/** 通用内容列表适配器：热搜、专辑、歌手、歌单、榜单等共用 */
class NcmHitAdapter(
    private val onClick: (NcmHit) -> Unit
) : RecyclerView.Adapter<NcmHitAdapter.VH>() {

    private var items: List<NcmHit> = emptyList()

    fun submit(list: List<NcmHit>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemNcmHitBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

    override fun getItemCount(): Int = items.size

    inner class VH(private val b: ItemNcmHitBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(hit: NcmHit) {
            b.tvTitle.text = hit.title
            b.tvSub.text = hit.subtitle
            b.ivPic.imageTintList = null
            if (hit.pic.isNotBlank()) {
                b.ivPic.load(hit.pic) {
                    crossfade(150)
                    placeholder(R.drawable.bg_cover)
                    error(R.drawable.bg_cover)
                }
            } else {
                b.ivPic.setImageResource(R.drawable.ic_music)
            }
            b.root.setOnClickListener { onClick(hit) }
        }
    }
}
