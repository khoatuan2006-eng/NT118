package com.example.notecraft

import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.*
import com.example.notecraft.data.sync.fingerprint
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.net.InetSocketAddress

class BackendContractTest {
    @Test fun androidAndNodeUseTheSameRevisionAndWireFormat() = runBlocking {
        val local = NoteEntity(
            id = "one", userId = "private", title = "Toán", content = "x² 🎓", category = "A",
            pinned = true, createdAt = 1700000000000, updatedAt = 1700000000001, reminderAt = 456,
        )
        assertEquals("6f635b354818062f9562343b48e8ac278eec7a3ba8184255f3c917b1d07ae229", local.fingerprint())
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = java.util.concurrent.LinkedBlockingQueue<List<String>>()
        http.createContext("/") { exchange ->
            val body = exchange.requestBody.bufferedReader().readText()
            requests.add(listOf(exchange.requestURI.toString(), exchange.requestHeaders.getFirst("Authorization"), body))
            val json = if (body.isEmpty()) {
                """{"items":[],"next":{"after":"one","seconds":123,"nanos":456},"readSeconds":125}"""
            } else {
                val note = JsonParser.parseString(body).asJsonObject["note"]
                """{"note":$note,"action":"WRITE"}"""
            }
            val bytes = json.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        http.start()
        try {
            val api = Retrofit.Builder().baseUrl("http://127.0.0.1:${http.address.port}/")
                .addConverterFactory(GsonConverterFactory.create()).build().create(BackendApi::class.java)
            val receipt = api.push("Bearer test", NoteChange(CloudNote(local), ""))
            assertEquals("WRITE", receipt.action)
            assertEquals(CloudNote(local), receipt.note)
            val (path, token, json) = requests.remove()
            assertEquals("/api/sync", path)
            assertEquals("Bearer test", token)
            assertFalse(json.contains("private") || json.contains("reminderAt") || json.contains("dirty"))
            val page = api.notes("Bearer test", 100, "one", 123, 456)
            assertEquals(125L, page.readSeconds)
            assertEquals(NoteCursor("one", 123, 456), page.next)
            assertEquals("/api/notes?since=100&after=one&seconds=123&nanos=456&limit=20", requests.remove()[0])
        } finally {
            http.stop(0)
        }
    }
}
