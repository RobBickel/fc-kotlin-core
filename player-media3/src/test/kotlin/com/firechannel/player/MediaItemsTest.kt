package com.firechannel.player

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import com.firechannel.core.Drm
import com.firechannel.core.Stream
import com.firechannel.core.StreamFormat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** MediaItem itself needs Android's Uri (stubbed on the JVM), so the DRM decision is tested as a pure function. */
class MediaItemsTest {
    private val clear = Stream("http://cdn.test/sintel/dash.mpd", StreamFormat.DASH)
    private val protected = Stream("http://cdn.test/frog/manifest.mpd", StreamFormat.DASH, Drm("clearkey", "http://drm.test/v1/license/clearkey"))

    @Test fun `clear streams need no DRM`() {
        assertNull(clear.drmSpec(token = "tok"))
        assertEquals(MimeTypes.APPLICATION_MPD, clear.mimeType())
    }

    @Test fun `protected streams use ClearKey with our license URL and the bearer token`() {
        val spec = protected.drmSpec(token = "tok-123")!!
        assertEquals(C.CLEARKEY_UUID, spec.scheme)
        assertEquals("http://drm.test/v1/license/clearkey", spec.licenseUri)
        assertEquals(mapOf("Authorization" to "Bearer tok-123"), spec.headers)
    }
}
