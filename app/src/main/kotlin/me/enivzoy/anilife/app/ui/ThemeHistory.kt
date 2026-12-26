package me.enivzoy.anilife.app.ui

import androidx.compose.runtime.mutableStateListOf

/** Editor-local snapshots only. A run of keystrokes shares a single undo step. */
internal class ThemeHistory(private val capacity: Int = 24) {
    private val past = mutableStateListOf<String>()
    private val future = mutableStateListOf<String>()
    private var typing = false
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun record(current: String, typingNow: Boolean = false) {
        if (!typing || !typingNow) {
            past.add(current)
            if (past.size > capacity) past.removeAt(0)
        }
        typing = typingNow
        future.clear()
    }

    fun endTyping() { typing = false }

    fun clear() {
        past.clear()
        future.clear()
        endTyping()
    }

    fun undo(current: String): String {
        if (!canUndo) return current
        endTyping()
        future.add(current)
        return past.removeAt(past.lastIndex)
    }

    fun redo(current: String): String {
        if (!canRedo) return current
        endTyping()
        past.add(current)
        return future.removeAt(future.lastIndex)
    }
}
