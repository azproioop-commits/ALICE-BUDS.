package ru.alicebuds

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque
import java.util.Locale

class YandexMusicLikeService : AccessibilityService() {
    override fun onServiceConnected() { super.onServiceConnected(); active = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { active = this }
    override fun onInterrupt() {}

    override fun onDestroy() {
        if (active === this) active = null
        super.onDestroy()
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    private fun clickVisibleLabel(vararg labels: String): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != "ru.yandex.music") return false
        val wanted = labels.map { it.lowercase(Locale.ROOT) }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val label = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
                .joinToString(" ").lowercase(Locale.ROOT).trim()
            if (node.isVisibleToUser && wanted.any { label == it || label.contains(it) }) {
                var clickable: AccessibilityNodeInfo? = node
                repeat(6) {
                    if (clickable?.isClickable == true) {
                        if (clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return true
                    }
                    clickable = clickable?.parent
                }
                if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
        }
        return false
    }

    private fun scheduleMyWaveNavigation() {
        mainHandler.postDelayed({
            if (rootInActiveWindow?.packageName?.toString() == "ru.yandex.music") {
                clickVisibleLabel("моя волна")
            }
        }, 1500L)
    }

    private fun scheduleLikedNavigation() {
        mainHandler.postDelayed({
            if (rootInActiveWindow?.packageName?.toString() != "ru.yandex.music") return@postDelayed
            val openedCollection = clickVisibleLabel("коллекция", "моя музыка")
            mainHandler.postDelayed({
                // Some Yandex Music versions expose the liked playlist directly,
                // others show it only after opening the Collection tab.
                clickVisibleLabel("мне нравится", "понравившиеся")
            }, if (openedCollection) 850L else 500L)
        }, 1100L)
    }

    private fun clickCurrentTrackLike(): String {
        val root = rootInActiveWindow ?: return "not_active"
        if (root.packageName?.toString() != "ru.yandex.music") return "not_active"
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val candidates = mutableListOf<AccessibilityNodeInfo>()
        val alreadyLiked = mutableListOf<AccessibilityNodeInfo>()
        val positive = listOf("поставить лайк", "добавить в понравившиеся", "добавить в любимые", "мне нравится", "нравится", "add to liked", "like track", "add to favorites")
        val negative = listOf("убрать из понравившихся", "убрать из любимых", "не нравится", "remove from liked", "unlike")
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val label = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
                .joinToString(" ").lowercase(Locale("ru"))
            if (negative.any { label.contains(it) }) alreadyLiked.add(node)
            else if (positive.any { label.contains(it) }) candidates.add(node)
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
        }
        if (alreadyLiked.isNotEmpty() && candidates.isEmpty()) return "already"
        val target = candidates.firstOrNull() ?: return "not_found"
        var clickable: AccessibilityNodeInfo? = target
        repeat(5) {
            if (clickable?.isClickable == true) return if (clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) "liked" else "not_found"
            clickable = clickable?.parent
        }
        return if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) "liked" else "not_found"
    }

    companion object {
        @Volatile private var active: YandexMusicLikeService? = null
        fun requestLike(): String = active?.clickCurrentTrackLike() ?: "disabled"

        fun openMyWave(context: Context): String {
            val launch = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("yandexmusic://radio/user/onyourwave?play=true"))
                .setPackage("ru.yandex.music")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return try {
                context.startActivity(launch)
                active?.scheduleMyWaveNavigation()
                "started"
            } catch (_: Exception) {
                val fallback = context.packageManager.getLaunchIntentForPackage("ru.yandex.music")
                    ?: return "missing"
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                context.startActivity(fallback)
                active?.scheduleMyWaveNavigation()
                "fallback"
            }
        }

        fun openLikedTracks(context: Context): String {
            val service = active ?: return "disabled"
            val launch = context.packageManager.getLaunchIntentForPackage("ru.yandex.music") ?: return "missing"
            return try {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                context.startActivity(launch)
                service.scheduleLikedNavigation()
                "started"
            } catch (_: Exception) {
                "missing"
            }
        }
    }
}
