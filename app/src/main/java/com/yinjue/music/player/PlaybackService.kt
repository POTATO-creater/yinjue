package com.yinjue.music.player

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * 播放服务（Media3）。
 *
 * 用官方的 MediaSessionService 而不是自己写 Service，好处是：
 * 通知栏、锁屏控制、耳机按键、蓝牙切歌这些系统能力全都自动接上，
 * 代码量反而更少。
 */
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()

        // 服务与 App 同进程：这里抛异常会连带把界面一起崩掉（看起来就是「闪退」）。
        // 所以包一层保护——播放能力坏了只是不能听歌，不该让整个 App 打不开。
        try {
            val player = ExoPlayer.Builder(this)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .setUsage(C.USAGE_MEDIA)
                        .build(),
                    /* handleAudioFocus = */ true
                )
                .setHandleAudioBecomingNoisy(true)
                .build()

            mediaSession = MediaSession.Builder(this, player).build()
        } catch (t: Throwable) {
            mediaSession = null
            stopSelf()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        // 不在播放就把服务关掉，避免常驻内存
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
