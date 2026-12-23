package com.example.notecraft

import com.example.notecraft.data.remote.NoteRoom
import com.example.notecraft.data.remote.NoteRooms
import com.example.notecraft.ui.notes.roomLabel
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteRoomTest {
    private fun room(name: String, isPrivate: Boolean = false) = NoteRoom("n1", name, name, isPrivate)

    @Test fun labelNamesTheRoomAndSaysWhenItIsStillPrivate() {
        assertEquals("Nhóm mạng", roomLabel(listOf(room("Nhóm mạng"))))
        assertEquals("Nhóm mạng +1", roomLabel(listOf(room("Nhóm mạng"), room("Giải tích"))))
        assertEquals("Nhóm mạng · riêng tư", roomLabel(listOf(room("Nhóm mạng", isPrivate = true))))
        // Có phòng xem được thì nêu phòng đó trước, không gọi cả ghi chú là riêng tư.
        assertEquals("Giải tích +1", roomLabel(listOf(room("Nhóm mạng", isPrivate = true), room("Giải tích"))))
    }

    @Test fun readsTheServerReply() {
        val json = """{"links":[{"noteId":"n1","spaceId":"s1","spaceName":"Nhóm mạng","isPrivate":true}]}"""
        assertEquals(listOf(NoteRoom("n1", "s1", "Nhóm mạng", true)), Gson().fromJson(json, NoteRooms::class.java).links)
    }
}
