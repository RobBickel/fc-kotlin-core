package com.firechannel.player

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import com.firechannel.core.Stream
import com.firechannel.core.StreamFormat

/**
 * Explicit MIME type: don't rely on URL sniffing for manifests behind signed or extension-less URLs.
 * Protected streams: ClearKey today (decision 001). Android's ClearKey CDM speaks the same W3C JSON as browsers, so
 * Media3's HttpMediaDrmCallback talks to fc-drm-server unchanged. Widevine slots in here as another scheme.
 */
data class DrmSpec(val scheme: java.util.UUID, val licenseUri: String, val headers: Map<String, String>)

/** Pure decision (JVM-testable without Android's Uri): which DRM system, license URL and headers a stream needs. */
fun Stream.drmSpec(token: String?): DrmSpec? = drm?.let { d ->
    require(d.scheme == "clearkey") { "unsupported DRM scheme ${d.scheme}" }
    DrmSpec(C.CLEARKEY_UUID, d.licenseUrl, token?.let { mapOf("Authorization" to "Bearer $it") } ?: emptyMap())
}

fun Stream.mimeType(): String = if (format == StreamFormat.DASH) MimeTypes.APPLICATION_MPD else MimeTypes.APPLICATION_M3U8

fun Stream.toMediaItem(token: String? = null): MediaItem {
    val builder = MediaItem.Builder().setUri(url).setMimeType(mimeType())
    drmSpec(token)?.let { spec ->
        builder.setDrmConfiguration(
            MediaItem.DrmConfiguration.Builder(spec.scheme).setLicenseUri(spec.licenseUri).setLicenseRequestHeaders(spec.headers).build()
        )
    }
    return builder.build()
}
