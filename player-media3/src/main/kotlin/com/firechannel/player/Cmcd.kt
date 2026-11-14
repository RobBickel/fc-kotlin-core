package com.firechannel.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.CmcdConfiguration

/**
 * CMCD (CTA-5004, architecture §3.4) as a query parameter so CDN access logs record it without header logging.
 * IDs match the QoE events and the DRM session, so CDN logs, QoE and the consumption ledger join on one session ID.
 */
@OptIn(UnstableApi::class)
fun cmcdConfiguration(sessionId: String, titleId: String): CmcdConfiguration =
    CmcdConfiguration(sessionId, titleId, object : CmcdConfiguration.RequestConfig {}, CmcdConfiguration.MODE_QUERY_PARAMETER)

@OptIn(UnstableApi::class)
fun cmcdFactory(sessionId: String, titleId: String) = CmcdConfiguration.Factory { cmcdConfiguration(sessionId, titleId) }
