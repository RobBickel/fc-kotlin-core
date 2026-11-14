package com.firechannel.player

import androidx.media3.exoplayer.upstream.CmcdConfiguration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** CMCD (CTA-5004, architecture §3.4): same session and content IDs as the QoE events and the DRM session. */
class CmcdTest {
    @Test fun `CMCD carries our session and title IDs as a query parameter`() {
        val c = cmcdConfiguration(sessionId = "ftv-1234", titleId = "frog-prince")
        assertEquals("ftv-1234", c.sessionId)
        assertEquals("frog-prince", c.contentId)
        assertEquals(CmcdConfiguration.MODE_QUERY_PARAMETER, c.dataTransmissionMode)
    }

    @Test fun `session, content, bitrate and buffer keys are sent`() {
        val c = cmcdConfiguration("s", "t")
        assertTrue(c.isSessionIdLoggingAllowed); assertTrue(c.isContentIdLoggingAllowed)
        assertTrue(c.isBitrateLoggingAllowed); assertTrue(c.isBufferLengthLoggingAllowed)
    }
}
