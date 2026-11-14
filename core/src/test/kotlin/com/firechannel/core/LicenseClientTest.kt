package com.firechannel.core

import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals

/** Mirrors fc-web-core test/license.test.ts. Timing (every 5 min) is the app's job; this tests what is sent. */
class LicenseClientTest {
    private var now = 0L
    private val errors = mutableListOf<String>()
    private val qoe = QoeSession("frog-prince", Platform.FIRETV, "ftv-12345678", clock = { now }, send = { it.errorCode?.let(errors::add) })
    private fun json(body: String) = Json.parseToJsonElement(body).jsonObject

    @Test fun `renew sends played seconds, position and engagement with the token`() = MockWebServer().use { server ->
        server.enqueue(MockResponse().setBody("""{"sessionId":"ftv-12345678","expiresAt":"x"}"""))
        val client = LicenseClient(server.url("/v1/license/clearkey").toString(), "tok-123", qoe, OkHttpClient())
        qoe.playRequested(); qoe.firstFrame(); now += 300_000
        client.renew(positionSec = 299.5)
        val req = server.takeRequest()
        assertEquals("/v1/license/renew", req.path)
        assertEquals("Bearer tok-123", req.getHeader("Authorization"))
        val b = json(req.body.readUtf8())
        assertEquals(300.0, b["playedSec"]!!.jsonPrimitive.double); assertEquals(299.5, b["positionSec"]!!.jsonPrimitive.double)
        assertEquals("active", b["engagement"]!!.jsonPrimitive.content)
    }

    @Test fun `release sends the end reason once`() = MockWebServer().use { server ->
        server.enqueue(MockResponse().setResponseCode(204))
        val client = LicenseClient(server.url("/v1/license/clearkey").toString(), "tok", qoe, OkHttpClient())
        qoe.playRequested(); qoe.firstFrame(); now += 42_000
        client.release(EndReason.COMPLETED, 42.0); client.release(EndReason.BACK, 42.0)
        assertEquals(1, server.requestCount)
        val b = json(server.takeRequest().body.readUtf8())
        assertEquals("completed", b["endReason"]!!.jsonPrimitive.content); assertEquals(42.0, b["playedSec"]!!.jsonPrimitive.double)
    }

    @Test fun `a failed renewal is reported as a QoE error`() = MockWebServer().use { server ->
        server.enqueue(MockResponse().setResponseCode(404))
        val client = LicenseClient(server.url("/v1/license/clearkey").toString(), "tok", qoe, OkHttpClient())
        qoe.playRequested(); client.renew(0.0)
        assertEquals(listOf("LICENSE_RENEW_404"), errors)
    }

    @Test fun `dev entitlement comes from the DRM server's dev endpoint`() = MockWebServer().use { server ->
        server.enqueue(MockResponse().setBody("""{"token":"tok-xyz"}"""))
        val token = requestDevEntitlement(server.url("/v1/license/clearkey").toString(), "frog-prince", "ftv-12345678", OkHttpClient())
        assertEquals("tok-xyz", token)
        val req = server.takeRequest()
        assertEquals("/dev/v1/entitlements", req.path)
        assertEquals("frog-prince", json(req.body.readUtf8())["titleId"]!!.jsonPrimitive.content)
    }
}
