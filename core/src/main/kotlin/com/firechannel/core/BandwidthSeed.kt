package com.firechannel.core

/**
 * ABR start-up (architecture §1.2). Media3's first bandwidth estimate comes from a coarse country/network table, which
 * kept Sintel at 1.1 Mbps for 9 s on Day 1 while Shaka reached 2.2 Mbps in 1 s. Instead of inventing a number, seed the
 * first estimate with what this device actually measured last session, if it is recent and plausible.
 */
class BandwidthSeed(
    private val get: (String) -> Long?, private val put: (String, Long) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxAgeMs: Long = 24 * 3_600_000L,
) {
    private companion object { const val BPS = "abr.lastEstimateBps"; const val AT = "abr.lastEstimateAt"; val PLAUSIBLE = 100_000L..1_000_000_000L }

    fun record(bps: Long) { put(BPS, bps); put(AT, clock()) }

    fun initialEstimateBps(): Long? {
        val bps = get(BPS) ?: return null
        val at = get(AT) ?: return null
        return bps.takeIf { it in PLAUSIBLE && clock() - at <= maxAgeMs }
    }
}
