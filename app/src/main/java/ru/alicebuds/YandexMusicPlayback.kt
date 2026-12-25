package ru.alicebuds

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.media.session.MediaSessionManager

object YandexMusicPlayback {
    private fun activeController(context: Context) = try {
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val listener = ComponentName(context, YandexMusicNotificationListener::class.java)
        manager.getActiveSessions(listener).firstOrNull { controller ->
            controller.packageName == "ru.yandex.music" &&
                controller.playbackState?.state == PlaybackState.STATE_PLAYING
        }
    } catch (_: SecurityException) {
        null
    } catch (_: Exception) {
        null
    }

    fun isPlaying(context: Context): Boolean = activeController(context) != null

    fun currentTrack(context: Context): String? {
        val metadata = activeController(context)?.metadata ?: return null
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim().orEmpty()
        if (title.isBlank() && artist.isBlank()) return null
        return listOf(title, artist).filter { it.isNotBlank() }.joinToString(" — ")
    }

    fun currentArtist(context: Context): String? {
        val metadata = activeController(context)?.metadata ?: return null
        return metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim()?.takeIf { it.isNotBlank() }
    }
}
