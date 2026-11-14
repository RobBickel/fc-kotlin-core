package com.firechannel.core

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CatalogTest {
    private val fixture = javaClass.getResource("/fixtures/home.json")!!.readText()

    @Test fun `parses the shared contract fixture`() {
        val home = Catalog.parseHome(fixture)
        assertEquals(listOf("open-movies", "test-streams", "protected"), home.rails.map { it.id })
        assertEquals(StreamFormat.DASH, home.rails[0].titles[1].stream.format)
    }

    @Test fun `fetches the versioned home endpoint (no real network)`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(fixture))
            val home = CatalogClient(server.url("/").toString(), OkHttpClient()).home()
            assertEquals("/v1/home", server.takeRequest().path)
            assertEquals(8, home.rails.sumOf { it.titles.size })
        }
    }

    @Test fun `non-2xx is a descriptive error`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(429))
            val e = assertFailsWith<CatalogException> { CatalogClient(server.url("/").toString(), OkHttpClient()).home() }
            assertEquals(true, e.message!!.contains("429"))
        }
    }
}
