package com.firechannel.player

import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.firechannel.core.QoeSession

/**
 * Maps ExoPlayer callbacks onto the shared QoE state machine.
 * Media3 has no "seek finished" callback: a SEEK discontinuity arrives first, then STATE_BUFFERING if the target
 * isn't buffered, then STATE_READY. The seek closes at the end of the event batch if the player is already READY,
 * otherwise at the next READY, so seek-induced buffering is never counted as a rebuffer.
 */
@UnstableApi
class Media3QoeBridge(private val qoe: QoeSession, private var position: () -> Double = { 0.0 }) : Player.Listener, AnalyticsListener {
    private var pendingSeekTo: Double? = null

    override fun onRenderedFirstFrame() = qoe.firstFrame()

    override fun onPlaybackStateChanged(state: Int) {
        when (state) {
            Player.STATE_BUFFERING -> qoe.stalled()
            Player.STATE_READY -> { qoe.resumed(); closeSeek() }
        }
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) onSeek(oldPosition.positionMs / 1000.0, newPosition.positionMs / 1000.0)
    }

    override fun onEvents(player: Player, events: Player.Events) = onBatchEnd(player.playbackState == Player.STATE_READY)

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) =
        if (playWhenReady) qoe.resume(position()) else qoe.pause(position())

    fun onSeek(fromSec: Double, toSec: Double) { qoe.seekStart(fromSec); pendingSeekTo = toSec }
    fun onBatchEnd(isReady: Boolean) { if (isReady) closeSeek() }
    private fun closeSeek() { pendingSeekTo?.let { qoe.seekEnd(it); pendingSeekTo = null } }

    override fun onPlayerError(error: PlaybackException) = qoe.error("MEDIA3_${error.errorCodeName}")

    override fun onVideoInputFormatChanged(t: AnalyticsListener.EventTime, format: Format, eval: DecoderReuseEvaluation?) = onVideoFormat(format)

    fun onVideoFormat(format: Format) {
        val bps = if (format.averageBitrate != Format.NO_VALUE) format.averageBitrate else format.bitrate
        if (bps != Format.NO_VALUE && bps > 0) qoe.bitrate(bps / 1000)
    }

    fun attach(player: ExoPlayer) {
        position = { player.currentPosition / 1000.0 }
        player.addListener(this); player.addAnalyticsListener(this)
    }
}
