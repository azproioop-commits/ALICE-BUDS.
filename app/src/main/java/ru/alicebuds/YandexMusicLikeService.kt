package ru.alicebuds

import android.accessibilityservice.AccessibilityService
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
    }
}
