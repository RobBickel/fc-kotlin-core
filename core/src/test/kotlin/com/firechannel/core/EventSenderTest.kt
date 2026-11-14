package com.firechannel.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals

/** Mirrors fc-web-core test/sender.test.ts. Scheduling (every 10 s) is the app's job; flush() is synchronous. */
class EventSenderTest {
    private fun ev(n: Long) = QoeEvent("heartbeat", "sess-0001", "t", Platform.FIRETV, n, positionSec = n.toDouble(), engagement = Engagement.ACTIVE, lastInputMs = 0)
    private fun count(body: String) = Json.parseToJsonElement(body).jsonArray.size

    @Test fun `flush posts the queued batch`() = MockWebServer().use { server ->
        server.enqueue(MockResponse().setResponseCode(202))
        val s = EventSender(server.url("/v1/events").toString(), OkHttpClient())
        s.push(ev(1)); s.push(ev(2)); s.flush()
        val req = server.takeRequest()
        assertEquals("/v1/events", req.path); assertEquals(2, count(req.body.readUtf8()))
    }

    @Test fun `failed sends keep events, bounded, and retry`() = MockWebServer().use { server ->
        server.enqueue(MockResponse().setResponseCode(503)); server.enqueue(MockResponse().setResponseCode(202))
        val s = EventSender(server.url("/v1/events").toString(), OkHttpClient(), maxQueue = 200)
        repeat(300) { s.push(ev(it.toLong())) }
        s.flush(); s.flush()
        server.takeRequest()
        assertEquals(200, count(server.takeRequest().body.readUtf8()))
    }

    @Test fun `isFull signals when a batch should go now`() {
        val s = EventSender("http://unused", OkHttpClient(), maxBatch = 3)
        s.push(ev(1)); s.push(ev(2)); assertEquals(false, s.isFull)
        s.push(ev(3)); assertEquals(true, s.isFull)
    }
}
