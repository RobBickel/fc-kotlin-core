package com.firechannel.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/** Models mirror fc-contracts/openapi/catalog.yaml. */
@Serializable data class Home(val rails: List<Rail>)
@Serializable data class Rail(val id: String, val name: String, val titles: List<Title>)
@Serializable data class Title(
    val id: String, val name: String, val synopsis: String, val year: Int,
    val durationSec: Int, val accent: String, val stream: Stream,
)
@Serializable data class Stream(val url: String, val format: StreamFormat, val drm: Drm? = null)
@Serializable data class Drm(val scheme: String, val licenseUrl: String)
@Serializable enum class StreamFormat { @SerialName("hls") HLS, @SerialName("dash") DASH }

object Catalog {
    private val json = Json { ignoreUnknownKeys = true }
    fun parseHome(body: String): Home = json.decodeFromString(Home.serializer(), body)
}

class CatalogException(message: String) : Exception(message)

class CatalogClient(baseUrl: String, private val http: OkHttpClient) {
    private val base = baseUrl.trimEnd('/')
    fun home(): Home {
        val url = "$base/v1/home"
        http.newCall(Request.Builder().url(url).build()).execute().use { res ->
            if (!res.isSuccessful) throw CatalogException("GET $url failed: HTTP ${res.code}")
            return Catalog.parseHome(res.body!!.string())
        }
    }
}
