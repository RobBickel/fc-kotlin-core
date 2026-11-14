package com.firechannel.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable enum class Platform {
    @SerialName("firetv") FIRETV, @SerialName("roku") ROKU, @SerialName("webos") WEBOS,
    @SerialName("android") ANDROID, @SerialName("ios") IOS,
}

@Serializable enum class Engagement { @SerialName("active") ACTIVE, @SerialName("passive") PASSIVE, @SerialName("abandoned") ABANDONED }

@Serializable enum class EndReason {
    @SerialName("back") BACK, @SerialName("app_exit") APP_EXIT, @SerialName("title_change") TITLE_CHANGE,
    @SerialName("error") ERROR, @SerialName("abandoned") ABANDONED, @SerialName("completed") COMPLETED,
}

/** Mirrors fc-contracts/schemas/qoe-event.schema.json. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable data class QoeEvent(
    val type: String, val sessionId: String, val titleId: String, val platform: Platform, val tsMs: Long,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val startupMs: Long? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val bitrateKbps: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val errorCode: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val positionSec: Double? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val engagement: Engagement? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val lastInputMs: Long? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val endReason: EndReason? = null,
) {
    fun toJson(): String = json.encodeToString(serializer(), this)
    companion object { private val json = Json { explicitNulls = false } }
}

/**
 * The shared playback state machine (docs/architecture.md §2), identical to @fire-channel/web-core's
 * createQoeSession and tested with the same cases:
 * - TTFF runs from playRequested() to the first rendered frame.
 * - Stalls before first frame, during a seek (until playback recovers), or while paused are not rebuffers.
 * - Engagement is active / passive / abandoned, reported on every heartbeat and every change.
 */
class QoeSession(
    private val titleId: String, private val platform: Platform, private val sessionId: String,
    private val clock: () -> Long = System::currentTimeMillis, private val send: (QoeEvent) -> Unit,
    private val passiveAfterMs: Long = DEFAULT_PASSIVE_AFTER_MS,
) {
    companion object { const val DEFAULT_PASSIVE_AFTER_MS = 90 * 60_000L }

    private var requestedAt: Long? = null
    private var started = false
    private var ended = false
    private var rebuffering = false
    private var seeking = false
    private var seekStall = false
    private var paused = false
    private var lastKbps: Int? = null
    private var lastInputAt = clock()
    var engagement = Engagement.ACTIVE
        private set
    // Played-time accounting for DRM usage reports: only time actually rendering content counts.
    private var playedMs = 0L
    private var lastTick = clock()
    private fun playing() = started && !ended && !paused && !seeking && !seekStall && !rebuffering
    private fun tick() { val t = clock(); if (playing()) playedMs += t - lastTick; lastTick = t }

    private fun emit(type: String, startupMs: Long? = null, kbps: Int? = null, error: String? = null,
                     positionSec: Double? = null, engagement: Engagement? = null, lastInputMs: Long? = null, endReason: EndReason? = null) {
        if (!ended) send(QoeEvent(type, sessionId, titleId, platform, clock(), startupMs, kbps, error, positionSec, engagement, lastInputMs, endReason))
    }
    private fun sinceInput() = maxOf(0L, clock() - lastInputAt)
    private fun setEngagement(next: Engagement) {
        if (next == engagement) return
        engagement = next
        emit("state_change", engagement = next, lastInputMs = sinceInput())
    }

    fun playRequested() { requestedAt = clock(); lastInputAt = requestedAt!!; emit("session_start") }
    fun firstFrame() { tick();
        val t0 = requestedAt ?: return
        if (started) return
        started = true
        emit("first_frame", startupMs = clock() - t0)
    }

    fun stalled() { tick();
        if (!started || rebuffering || seekStall) return
        if (seeking) { seekStall = true; return }
        if (paused) return
        rebuffering = true
        emit("rebuffer_start")
    }
    fun resumed() { tick();
        if (seekStall) { seekStall = false; return }
        if (rebuffering) { rebuffering = false; emit("rebuffer_end") }
    }

    fun seekStart(positionSec: Double) { tick(); seeking = true; emit("seek_start", positionSec = positionSec) }
    fun seekEnd(positionSec: Double) { tick(); seeking = false; emit("seek_end", positionSec = positionSec) }
    fun pause(positionSec: Double) { tick(); paused = true; emit("pause", positionSec = positionSec) }
    fun resume(positionSec: Double) { tick(); paused = false; emit("resume", positionSec = positionSec) }

    fun bitrate(kbps: Int) { if (kbps != lastKbps) { lastKbps = kbps; emit("bitrate_change", kbps = kbps) } }
    fun error(code: String) = emit("error", error = code)

    /** Any remote key press. */
    fun input() { lastInputAt = clock(); setEngagement(Engagement.ACTIVE) }
    /** A signal that nobody is watching: TV off, input switched, screensaver, app backgrounded, ignored prompt. */
    fun absent() = setEngagement(Engagement.ABANDONED)

    /** Call every 30 s (initial) while the player is open. Also where active -> passive is decided. */
    fun heartbeat(positionSec: Double) {
        if (engagement == Engagement.ACTIVE && sinceInput() >= passiveAfterMs) setEngagement(Engagement.PASSIVE)
        emit("heartbeat", positionSec = positionSec, engagement = engagement, lastInputMs = sinceInput())
    }

    fun end(reason: EndReason, positionSec: Double? = null) { tick();
        if (ended) return
        if (!started) emit("exit_before_start")
        emit("session_end", positionSec = positionSec, endReason = reason)
        ended = true
    }

    /** Seconds actually played since the last call (excludes startup, pauses, seeks, rebuffers). Resets to zero. */
    fun drainPlayedSec(): Double { tick(); val sec = playedMs / 1000.0; playedMs = 0; return sec }
}
