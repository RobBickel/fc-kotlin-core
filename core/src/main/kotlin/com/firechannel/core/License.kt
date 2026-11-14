package com.firechannel.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private val JSON = "application/json".toMediaType()
private val json = Json { explicitNulls = false; encodeDefaults = true }
private fun base(licenseUrl: String) = licenseUrl.replace(Regex("/v1/license/[^/]+$"), "")

@Serializable private data class Usage(val playedSec: Double, val positionSec: Double, val engagement: Engagement, val endReason: EndReason? = null)
@Serializable private data class DevEntitlementRequest(val titleId: String, val sessionId: String, val territory: String = "US")
@Serializable private data class DevEntitlement(val token: String)

/**
 * Keeps a DRM session's lease alive and reports consumption (architecture §3.7), mirroring fc-web-core's
 * createLicenseClient. Blocking calls: run them off the main thread. The app schedules renew() every 5 min.
 * The key exchange itself is done by Media3's DRM session (HttpMediaDrmCallback).
 */
class LicenseClient(licenseUrl: String, private val token: String, private val qoe: QoeSession, private val http: OkHttpClient) {
    private val root = base(licenseUrl)
    @Volatile private var released = false

    private fun post(path: String, usage: Usage) = http.newCall(
        Request.Builder().url("$root$path").header("Authorization", "Bearer $token")
            .post(json.encodeToString(Usage.serializer(), usage).toRequestBody(JSON)).build()
    ).execute()

    private fun usage(positionSec: Double, endReason: EndReason? = null) =
        Usage(Math.round(qoe.drainPlayedSec() * 1000) / 1000.0, positionSec, qoe.engagement, endReason)

    fun renew(positionSec: Double) {
        if (released) return
        runCatching { post("/v1/license/renew", usage(positionSec)).use { if (!it.isSuccessful) qoe.error("LICENSE_RENEW_${it.code}") } }
            .onFailure { qoe.error("LICENSE_RENEW_NETWORK") }
    }

    @Synchronized fun release(reason: EndReason, positionSec: Double) {
        if (released) return
        released = true
        runCatching { post("/v1/license/release", usage(positionSec, reason)).close() } // best effort: the lease expires anyway
    }
}

/** DEV ONLY: token from fc-drm-server's /dev/v1/entitlements. Replaced by the entitlement service. Blocking. */
fun requestDevEntitlement(licenseUrl: String, titleId: String, sessionId: String, http: OkHttpClient): String {
    val body = json.encodeToString(DevEntitlementRequest.serializer(), DevEntitlementRequest(titleId, sessionId)).toRequestBody(JSON)
    http.newCall(Request.Builder().url("${base(licenseUrl)}/dev/v1/entitlements").post(body).build()).execute().use { res ->
        check(res.isSuccessful) { "entitlement request failed: HTTP ${res.code}" }
        return json.decodeFromString(DevEntitlement.serializer(), res.body!!.string()).token
    }
}
