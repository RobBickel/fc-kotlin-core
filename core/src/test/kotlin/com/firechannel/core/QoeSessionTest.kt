package com.firechannel.core

import kotlin.test.Test
import kotlin.test.assertEquals

class QoeSessionTest {
    private var now = 1_000L
    private val sent = mutableListOf<QoeEvent>()
    private val qoe = QoeSession("sintel", Platform.FIRETV, "sess-0001", clock = { now }, send = { sent += it })

    @Test fun `measures time to first frame from the play request`() {
        qoe.playRequested(); now += 840; qoe.firstFrame()
        assertEquals(listOf("session_start", "first_frame"), sent.map { it.type })
        assertEquals(840L, sent[1].startupMs)
    }

    @Test fun `reports first frame only once`() {
        qoe.playRequested(); qoe.firstFrame(); qoe.firstFrame()
        assertEquals(1, sent.count { it.type == "first_frame" })
    }

    @Test fun `stalls before first frame are startup, not rebuffers`() {
        qoe.playRequested(); qoe.stalled(); qoe.firstFrame(); qoe.stalled(); qoe.resumed()
        assertEquals(listOf("session_start", "first_frame", "rebuffer_start", "rebuffer_end"), sent.map { it.type })
    }

    @Test fun `bitrate change emitted only when it changes`() {
        qoe.playRequested(); qoe.bitrate(2500); qoe.bitrate(2500); qoe.bitrate(5000)
        assertEquals(listOf(2500, 5000), sent.filter { it.type == "bitrate_change" }.map { it.bitrateKbps })
    }

    @Test fun `serialises to the contract field names and omits absent fields`() {
        qoe.playRequested(); now += 500; qoe.firstFrame()
        assertEquals(
            """{"type":"first_frame","sessionId":"sess-0001","titleId":"sintel","platform":"firetv","tsMs":1500,"startupMs":500}""",
            sent[1].toJson(),
        )
    }
}

/** Ported 1:1 from fc-web-core test/qoe.test.ts so both platforms run the same state machine. */
class QoeEngagementTest {
    private val min = 60_000L
    private var now = 1_000L
    private val sent = mutableListOf<QoeEvent>()
    private fun session(passiveAfterMs: Long = QoeSession.DEFAULT_PASSIVE_AFTER_MS) =
        QoeSession("sintel", Platform.FIRETV, "sess-0001", clock = { now }, send = { sent += it }, passiveAfterMs = passiveAfterMs)
    private val qoe = session()
    private fun types() = sent.map { it.type }

    @Test fun `buffering caused by a seek is not a rebuffer, even if it outlasts seek_end`() {
        qoe.playRequested(); qoe.firstFrame()
        qoe.seekStart(10.0); qoe.stalled(); qoe.seekEnd(150.0); qoe.resumed()
        assertEquals(listOf("session_start", "first_frame", "seek_start", "seek_end"), types())
    }

    @Test fun `a stall after the seek has recovered is a real rebuffer`() {
        qoe.playRequested(); qoe.firstFrame()
        qoe.seekStart(10.0); qoe.stalled(); qoe.seekEnd(150.0); qoe.resumed()
        qoe.stalled(); qoe.resumed()
        assertEquals(listOf("rebuffer_start", "rebuffer_end"), types().takeLast(2))
    }

    @Test fun `buffering while paused is not a rebuffer`() {
        qoe.playRequested(); qoe.firstFrame()
        qoe.pause(30.0); qoe.stalled(); qoe.resumed(); qoe.resume(30.0)
        assertEquals(listOf("pause", "resume"), types().drop(2))
    }

    @Test fun `heartbeats carry position, engagement and time since last input`() {
        qoe.playRequested(); qoe.firstFrame()
        now += 30_000; qoe.heartbeat(29.5)
        val hb = sent.last()
        assertEquals("heartbeat", hb.type); assertEquals(29.5, hb.positionSec)
        assertEquals(Engagement.ACTIVE, hb.engagement); assertEquals(30_000L, hb.lastInputMs)
    }

    @Test fun `goes passive after 90 min without input, and active again on a key press`() {
        qoe.playRequested(); qoe.firstFrame()
        now += 89 * min; qoe.heartbeat(5340.0)
        assertEquals(Engagement.ACTIVE, sent.last().engagement)
        now += 1 * min; qoe.heartbeat(5400.0)
        assertEquals(listOf("state_change", "heartbeat"), types().takeLast(2))
        assertEquals(Engagement.PASSIVE, sent.last().engagement)
        qoe.input()
        assertEquals("state_change", sent.last().type); assertEquals(Engagement.ACTIVE, sent.last().engagement)
        assertEquals(0L, sent.last().lastInputMs)
    }

    @Test fun `a signal of absence marks the session abandoned`() {
        qoe.playRequested(); qoe.firstFrame()
        qoe.absent()
        assertEquals("state_change", sent.last().type); assertEquals(Engagement.ABANDONED, sent.last().engagement)
        qoe.heartbeat(100.0)
        assertEquals(Engagement.ABANDONED, sent.last().engagement)
    }

    @Test fun `the passive threshold is configurable`() {
        val s = session(passiveAfterMs = 5 * min)
        s.playRequested(); s.firstFrame(); now += 5 * min; s.heartbeat(300.0)
        assertEquals(Engagement.PASSIVE, sent.last().engagement)
    }

    @Test fun `ending before the first frame reports exit_before_start`() {
        qoe.playRequested(); qoe.end(EndReason.BACK)
        assertEquals(listOf("session_start", "exit_before_start", "session_end"), types())
        assertEquals(EndReason.BACK, sent.last().endReason)
    }

    @Test fun `ends once, with a reason and the final position`() {
        qoe.playRequested(); qoe.firstFrame(); qoe.end(EndReason.COMPLETED, 888.0); qoe.end(EndReason.BACK, 888.0)
        assertEquals(1, sent.count { it.type == "session_end" })
        assertEquals(EndReason.COMPLETED, sent.last().endReason); assertEquals(888.0, sent.last().positionSec)
    }

    @Test fun `every event in a full session satisfies the shared contract schema`() {
        qoe.playRequested(); now += 700; qoe.firstFrame(); qoe.bitrate(2239)
        now += 30_000; qoe.heartbeat(30.0); qoe.seekStart(30.0); qoe.stalled(); qoe.seekEnd(150.0); qoe.resumed()
        qoe.pause(151.0); qoe.resume(151.0); now += 90 * min; qoe.heartbeat(5551.0); qoe.input(); qoe.absent()
        qoe.error("MEDIA3_ERROR_CODE_IO_NETWORK_CONNECTION_FAILED"); qoe.end(EndReason.ABANDONED, 5600.0)
        val schema = com.networknt.schema.JsonSchemaFactory.getInstance(com.networknt.schema.SpecVersion.VersionFlag.V202012)
            .getSchema(javaClass.getResourceAsStream("/schemas/qoe-event.schema.json"))
        val mapper = com.fasterxml.jackson.databind.ObjectMapper()
        for (e in sent) {
            val errors = schema.validate(mapper.readTree(e.toJson()))
            assertEquals(emptySet(), errors.map { it.message }.toSet(), "${e.type}: ${e.toJson()}")
        }
    }
}

/** Ported from fc-web-core: played-time accounting for DRM usage reports. */
class QoePlayedTimeTest {
    private var now = 1_000L
    private val qoe = QoeSession("t", Platform.FIRETV, "sess-0001", clock = { now }, send = {})
    private fun advance(ms: Long) { now += ms }

    @Test fun `counts only time actually playing`() {
        qoe.playRequested(); advance(900)
        qoe.firstFrame(); advance(10_000)
        qoe.pause(10.0); advance(5_000); qoe.resume(10.0)
        advance(4_000)
        qoe.seekStart(14.0); qoe.stalled(); advance(2_000); qoe.seekEnd(60.0); qoe.resumed()
        advance(3_000)
        qoe.stalled(); advance(1_000); qoe.resumed()
        advance(1_000)
        assertEquals(18.0, qoe.drainPlayedSec(), 1e-6)
    }

    @Test fun `drain resets, and nothing accrues after the end`() {
        qoe.playRequested(); qoe.firstFrame(); advance(5_000)
        assertEquals(5.0, qoe.drainPlayedSec(), 1e-6)
        advance(2_000); qoe.end(EndReason.BACK, 7.0); advance(10_000)
        assertEquals(2.0, qoe.drainPlayedSec(), 1e-6)
        assertEquals(0.0, qoe.drainPlayedSec(), 1e-6)
    }
}
