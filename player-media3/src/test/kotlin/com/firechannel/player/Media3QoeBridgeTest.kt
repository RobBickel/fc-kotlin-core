package com.firechannel.player

import androidx.media3.common.Format
import androidx.media3.common.Player
import com.firechannel.core.Platform
import com.firechannel.core.QoeEvent
import com.firechannel.core.QoeSession
import kotlin.test.Test
import kotlin.test.assertEquals

class Media3QoeBridgeTest {
    private var now = 0L
    private val sent = mutableListOf<QoeEvent>()
    private val qoe = QoeSession("sintel", Platform.FIRETV, "sess-0001", clock = { now }, send = { sent += it })
        .also { it.playRequested() }
    private val bridge = Media3QoeBridge(qoe)
    private fun types() = sent.map { it.type }.drop(1) // drop session_start

    @Test fun `first rendered frame is TTFF`() {
        now = 700; bridge.onRenderedFirstFrame()
        assertEquals(700L, sent.last().startupMs)
    }

    @Test fun `buffering after first frame is a rebuffer, ready ends it`() {
        bridge.onPlaybackStateChanged(Player.STATE_BUFFERING) // startup buffering: ignored
        bridge.onRenderedFirstFrame()
        bridge.onPlaybackStateChanged(Player.STATE_BUFFERING)
        bridge.onPlaybackStateChanged(Player.STATE_READY)
        assertEquals(listOf("first_frame", "rebuffer_start", "rebuffer_end"), types())
    }

    @Test fun `video format bitrate is reported in kbps`() {
        bridge.onVideoFormat(Format.Builder().setAverageBitrate(2_239_000).build())
        assertEquals(2239, sent.last().bitrateKbps)
    }

    @Test fun `unknown bitrate is not reported`() {
        bridge.onVideoFormat(Format.Builder().build())
        assertEquals(emptyList(), types())
    }
}

/**
 * Media3 has no "seek finished" callback. A SEEK discontinuity arrives first, then (if the target isn't buffered)
 * STATE_BUFFERING, and later STATE_READY. The bridge closes the seek at the end of the event batch if the player is
 * already READY, otherwise at the next READY, so seek-induced buffering is never counted as a rebuffer.
 */
class Media3SeekPauseTest {
    private val sent = mutableListOf<QoeEvent>()
    private val qoe = QoeSession("sintel", Platform.FIRETV, "sess-0001", clock = { 0L }, send = { sent += it })
        .also { it.playRequested() }
    private var position = 0.0
    private val bridge = Media3QoeBridge(qoe) { position }
    private fun types() = sent.map { it.type }.drop(1)

    @Test fun `seek into unbuffered media, buffering is not a rebuffer`() {
        bridge.onRenderedFirstFrame()
        bridge.onSeek(fromSec = 10.0, toSec = 150.0)
        bridge.onPlaybackStateChanged(Player.STATE_BUFFERING)
        bridge.onBatchEnd(isReady = false)
        bridge.onPlaybackStateChanged(Player.STATE_READY)
        assertEquals(listOf("first_frame", "seek_start", "seek_end"), types())
        assertEquals(150.0, sent.last().positionSec)
    }

    @Test fun `seek within the buffer closes at the end of the batch`() {
        bridge.onRenderedFirstFrame()
        bridge.onSeek(fromSec = 10.0, toSec = 12.0)
        bridge.onBatchEnd(isReady = true)
        bridge.onPlaybackStateChanged(Player.STATE_BUFFERING) // later, unrelated stall
        assertEquals(listOf("first_frame", "seek_start", "seek_end", "rebuffer_start"), types())
    }

    @Test fun `play-when-ready changes map to pause and resume with the playhead`() {
        bridge.onRenderedFirstFrame()
        position = 42.0; bridge.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        bridge.onPlayWhenReadyChanged(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertEquals(listOf("first_frame", "pause", "resume"), types())
        assertEquals(42.0, sent[2].positionSec)
    }
}
