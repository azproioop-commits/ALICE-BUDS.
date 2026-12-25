package ru.alicebuds

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.media.session.MediaSessionManager

object YandexMusicPlayback {
    fun isPlaying(context: Context): Boolean {
        return try {
            val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val listener = ComponentName(context, YandexMusicNotificationListener::class.java)
            manager.getActiveSessions(listener).any { controller ->
                controller.packageName == "ru.yandex.music" &&
                    controller.playbackState?.state == PlaybackState.STATE_PLAYING
            }
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }
}
