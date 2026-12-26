package ru.alicebuds

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.media.session.MediaSessionManager
import android.os.Bundle

object YandexMusicPlayback {
    private fun activeController(context: Context): MediaController? = try {
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val listener = ComponentName(context, YandexMusicNotificationListener::class.java)
        manager.getActiveSessions(listener)
            .filter { it.packageName == "ru.yandex.music" }
            .sortedByDescending {
                when (it.playbackState?.state) {
                    PlaybackState.STATE_PLAYING -> 3
                    PlaybackState.STATE_BUFFERING -> 2
                    PlaybackState.STATE_PAUSED -> 1
                    else -> 0
                }
            }
            .firstOrNull()
    } catch (_: SecurityException) {
        null
    } catch (_: Exception) {
        null
    }

    fun hasActiveSession(context: Context): Boolean = activeController(context) != null

    fun isPlaying(context: Context): Boolean =
        activeController(context)?.playbackState?.state == PlaybackState.STATE_PLAYING

    fun play(context: Context): Boolean = send(context) { it.transportControls.play() }
    fun pause(context: Context): Boolean = send(context) { it.transportControls.pause() }
    fun next(context: Context): Boolean = send(context) { it.transportControls.skipToNext() }
    fun previous(context: Context): Boolean = send(context) { it.transportControls.skipToPrevious() }

    /**
     * Ask the currently active Yandex Music session to search and play a track.
     * This keeps the current foreground app (for example a game) on screen.
     * Returns false when no accessible Yandex media session exists.
     */
    fun playFromSearch(context: Context, query: String): Boolean {
        val controller = activeController(context) ?: return false
        return try {
            controller.transportControls.playFromSearch(query, Bundle())
            true
        } catch (_: Exception) {
            false
        }
    }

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

    private inline fun send(context: Context, action: (MediaController) -> Unit): Boolean {
        val controller = activeController(context) ?: return false
        return try {
            action(controller)
            true
        } catch (_: Exception) {
            false
        }
    }
}
