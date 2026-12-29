package com.yinjue.music.ui.comment

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.yinjue.music.R
import com.yinjue.music.data.model.NcmComment
import com.yinjue.music.data.remote.NcmCommentApi
import com.yinjue.music.databinding.ActivityCommentBinding
import com.yinjue.music.databinding.ItemCommentBinding
import com.yinjue.music.util.ThemeStore
import kotlinx.coroutines.launch

/** 评论页：歌曲 / 歌单 / 电台节目共用，热门评论排前 */
class CommentActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCommentBinding
    private val adapter = CommentAdapter()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        runCatching { setTheme(ThemeStore.themeStyle(newBase)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeStore.themeStyle(this))
        super.onCreate(savedInstanceState)
        binding = ActivityCommentBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val targetName = intent.getStringExtra(EXTRA_TARGET) ?: NcmCommentApi.Target.MUSIC.name
        val target = runCatching { NcmCommentApi.Target.valueOf(targetName) }
            .getOrDefault(NcmCommentApi.Target.MUSIC)
        val id = intent.getStringExtra(EXTRA_ID).orEmpty()
        binding.tvTitle.text = intent.getStringExtra(EXTRA_TITLE)
            ?: getString(R.string.comment_title)

        binding.rvComments.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)
        binding.rvComments.adapter = adapter
        binding.btnBack.setOnClickListener { finish() }

        binding.pbLoading.visibility = View.VISIBLE
        lifecycleScope.launch {
            val list = runCatching { NcmCommentApi.load(this@CommentActivity, target, id) }
                .getOrDefault(emptyList())
            adapter.submit(list)
            binding.pbLoading.visibility = View.GONE
            binding.tvCount.text = getString(R.string.ncm_count, list.size)
            binding.tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private class CommentAdapter : RecyclerView.Adapter<CommentAdapter.VH>() {
        private var items: List<NcmComment> = emptyList()

        fun submit(list: List<NcmComment>) {
            items = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemCommentBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

        override fun getItemCount(): Int = items.size

        inner class VH(private val b: ItemCommentBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(c: NcmComment) {
                b.tvAuthor.text = c.author
                b.tvContent.text = c.content
                b.tvTime.text = c.timeText
                b.tvLikes.text = if (c.likedCount > 0) "♥ ${c.likedCount}" else ""
                b.tvHot.visibility = if (c.isHot) View.VISIBLE else View.GONE
                b.ivAvatar.imageTintList = null
                if (c.avatar.isNotBlank()) {
                    b.ivAvatar.load(c.avatar) {
                        crossfade(120)
                        placeholder(R.drawable.bg_cover)
                        error(R.drawable.bg_cover)
                    }
                } else {
                    b.ivAvatar.setImageResource(R.drawable.ic_music)
                }
            }
        }
    }

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TARGET = "target"

        fun open(context: Context, target: NcmCommentApi.Target, id: String, title: String) {
            if (id.isBlank()) return
            context.startActivity(Intent(context, CommentActivity::class.java).apply {
                putExtra(EXTRA_TARGET, target.name)
                putExtra(EXTRA_ID, id)
                putExtra(EXTRA_TITLE, title)
            })
        }
    }
}
