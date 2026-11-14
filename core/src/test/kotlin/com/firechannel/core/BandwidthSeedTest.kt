package com.firechannel.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** ABR start (architecture §1.2): seed the first estimate from this device's last measured throughput. */
class BandwidthSeedTest {
    private var now = 1_000_000L
    private val store = mutableMapOf<String, Long>()
    private val seed = BandwidthSeed(get = { store[it] }, put = { k, v -> store[k] = v }, clock = { now })

    @Test fun `no history means no seed, so the player keeps its default`() = assertNull(seed.initialEstimateBps())

    @Test fun `uses the last measured throughput`() {
        seed.record(8_500_000)
        now += 3_600_000
        assertEquals(8_500_000L, seed.initialEstimateBps())
    }

    @Test fun `ignores measurements older than 24 hours`() {
        seed.record(8_500_000)
        now += 24 * 3_600_000L + 1
        assertNull(seed.initialEstimateBps())
    }

    @Test fun `ignores implausible measurements`() {
        seed.record(0); assertNull(seed.initialEstimateBps())
        seed.record(5_000_000_000); assertNull(seed.initialEstimateBps())
    }
}
