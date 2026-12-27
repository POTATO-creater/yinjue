package com.yinjue.music.ui.playlist

import android.content.Context
import android.content.DialogInterface
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yinjue.music.R
import com.yinjue.music.data.model.MyPlaylist
import com.yinjue.music.data.model.PlaylistLoadResult
import com.yinjue.music.data.repo.MusicRepository
import com.yinjue.music.util.PlaylistId
import kotlinx.coroutines.launch

/**
 * 「输入网易云歌单 ID 设为我的歌单」的共用弹窗。
 *
 * 「我的」页和歌单详情页都调它，把「ID 提取 → 联网校验 → 区分 404/网络错 → 保存」
 * 收在一处，避免两处复制同一套逻辑。校验在协程里跑，不阻塞主线程。
 */
object PlaylistPicker {

    fun show(
        context: Context,
        owner: LifecycleOwner,
        onSaved: (MyPlaylist) -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        val pad = (16 * density).toInt()

        val input = EditText(context).apply {
            hint = context.getString(R.string.playlist_dialog_hint)
            isSingleLine = true
            textSize = 14f
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(context, R.color.text_dim))
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        val wrapper = FrameLayout(context).apply {
            setPadding(pad / 2, pad / 4, pad / 2, 0)
            addView(input)
        }

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.playlist_dialog_title)
            .setMessage(R.string.playlist_dialog_tip)
            .setView(wrapper)
            .setPositiveButton(R.string.action_save, null)
            .setNegativeButton(R.string.action_cancel, null)
            .create()

        dialog.setOnShowListener {
            val ok = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
            ok.setOnClickListener {
                val id = PlaylistId.extract(input.text?.toString().orEmpty())
                if (id == null) {
                    Toast.makeText(context, R.string.playlist_invalid_id, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                ok.isEnabled = false
                ok.setText(R.string.playlist_loading)
                owner.lifecycleScope.launch {
                    val result = runCatching { MusicRepository.playlist(id) }
                        .getOrDefault(PlaylistLoadResult.NetworkError)
                    when (result) {
                        is PlaylistLoadResult.Ok -> {
                            MusicRepository.saveMyPlaylist(result.playlist)
                            dialog.dismiss()
                            Toast.makeText(
                                context,
                                context.getString(
                                    R.string.playlist_saved,
                                    result.playlist.displayName,
                                    result.playlist.songs.size
                                ),
                                Toast.LENGTH_LONG
                            ).show()
                            onSaved(result.playlist)
                        }
                        PlaylistLoadResult.NotFound -> {
                            ok.isEnabled = true
                            ok.setText(R.string.action_save)
                            Toast.makeText(
                                context, R.string.playlist_not_found, Toast.LENGTH_LONG
                            ).show()
                        }
                        PlaylistLoadResult.NetworkError -> {
                            ok.isEnabled = true
                            ok.setText(R.string.action_save)
                            Toast.makeText(
                                context, R.string.playlist_network_error, Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
        }
        dialog.show()
    }
}
