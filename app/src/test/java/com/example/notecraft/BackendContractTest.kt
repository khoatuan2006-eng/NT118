package com.example.notecraft

import com.example.notecraft.data.local.FolderEntity
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.BackendApi
import com.example.notecraft.data.remote.SyncRequest
import com.example.notecraft.data.sync.toChange
import com.example.notecraft.data.sync.toFolder
import com.example.notecraft.data.sync.toNote
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.net.InetSocketAddress

/** JSON app gửi/nhận phải khớp schema của server (server/src/schemas/sync.schema.js, strictObject). */
class BackendContractTest {
    @Test fun syncWireFormatMatchesServerSchema() = runBlocking {
        val folder = FolderEntity(id = "f1", userId = "private", name = "Toán", colorHex = "#2E6B34", createdAt = 1, updatedAt = 2)
        val note = NoteEntity(
            id = "n1", userId = "private", title = "Toán", content = "x² 🎓", folderId = "f1",
            pinned = true, createdAt = 1700000000000, updatedAt = 1700000000001, reminderAt = 456, version = 3,
        )
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = java.util.concurrent.LinkedBlockingQueue<Triple<String, String?, String>>()
        http.createContext("/") { exchange ->
            requests.add(Triple(exchange.requestURI.toString(), exchange.requestHeaders.getFirst("Authorization"),
                exchange.requestBody.bufferedReader().readText()))
            val bytes = """{"results":[{"kind":"note","id":"n1","status":"conflict","version":4,"copyId":"c1"}],
                "pulled":[
                  {"kind":"folder","id":"f1","name":"Toán","colorHex":null,"createdAt":1,"updatedAt":2,"deleted":false,"version":1,"serverSeq":7},
                  {"kind":"note","id":"c1","folderId":null,"title":"Toán (bản xung đột)","content":"x","pinned":false,
                   "reminderAt":null,"createdAt":5,"updatedAt":6,"deleted":false,"purged":false,"conflictOf":"n1","version":1,"serverSeq":8}],
                "cursor":8,"hasMore":false,"serverTime":9}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        http.start()
        try {
            val api = Retrofit.Builder().baseUrl("http://127.0.0.1:${http.address.port}/")
                .addConverterFactory(GsonConverterFactory.create()).build().create(BackendApi::class.java)
            val response = api.sync("Bearer test", SyncRequest(5, listOf(folder.toChange(), note.toChange())))
            val (path, token, body) = requests.remove()
            assertEquals("/api/v1/sync", path)
            assertEquals("Bearer test", token)

            val json = JsonParser.parseString(body).asJsonObject
            assertEquals(setOf("since", "changes", "limit"), json.keySet())
            val (f, n) = json["changes"].asJsonArray.map { it.asJsonObject }
            assertEquals(setOf("kind", "id", "baseVersion", "deleted", "data"), f.keySet()) // thư mục không có "purged"
            assertEquals(setOf("name", "colorHex", "createdAt", "updatedAt"), f["data"].asJsonObject.keySet())
            assertEquals(setOf("kind", "id", "baseVersion", "deleted", "purged", "data"), n.keySet())
            assertEquals(3, n["baseVersion"].asInt)
            assertEquals(
                setOf("title", "content", "folderId", "pinned", "reminderAt", "createdAt", "updatedAt"),
                n["data"].asJsonObject.keySet(),
            )
            assertFalse("Không gửi uid/dirty lên server", body.contains("private") || body.contains("dirty"))

            assertEquals("conflict", response.results.single().status)
            assertEquals(8L, response.cursor)
            val pulledFolder = response.pulled[0].toFolder("me")
            assertEquals("Toán", pulledFolder.name)
            assertNull(pulledFolder.colorHex)
            assertFalse(pulledFolder.dirty)
            val copy = response.pulled[1].toNote("me")
            assertEquals("me", copy.userId)
            assertEquals(1L, copy.version)
            assertTrue(copy.title.contains("xung đột"))
        } finally {
            http.stop(0)
        }
    }

    @Test fun nullFieldsAreOmittedSoServerDefaultsApply() {
        val json = com.google.gson.Gson().toJson(NoteEntity(id = "n", title = "", content = "").toChange())
        val data = JsonParser.parseString(json).asJsonObject["data"].asJsonObject
        assertFalse(data.has("folderId"))
        assertFalse(data.has("reminderAt"))
    }
}
