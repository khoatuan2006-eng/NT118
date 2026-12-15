package com.example.notecraft.ui.editor

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.text.input.TextFieldValue

internal data class Draft(val title: String, val content: TextFieldValue)

internal class EditHistory {
    private val past = mutableStateListOf<Draft>()
    private val future = mutableStateListOf<Draft>()
    private var group: String? = null
    private var lastEdit = 0L
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun separate() { group = null }

    fun record(before: Draft, typing: String? = null, now: Long = System.nanoTime() / 1_000_000) {
        if (typing == null || group != typing || now - lastEdit > 700) {
            past.add(before)
            while (past.size > 1 && (past.size > 80 || past.sumOf { it.content.text.length + it.title.length } > 2_000_000)) {
                past.removeAt(0)
            }
        }
        group = typing
        lastEdit = now
        future.clear()
    }

    fun move(current: Draft, redo: Boolean): Draft? {
        val from = if (redo) future else past
        if (from.isEmpty()) return null
        separate()
        (if (redo) past else future).add(current)
        return from.removeAt(from.lastIndex)
    }
}
