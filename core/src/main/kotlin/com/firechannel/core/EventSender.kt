package com.firechannel.core

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Batches QoE events to fc-qoe-ingest (POST /v1/events), mirroring fc-web-core's createEventSender.
 * flush() blocks: call it off the main thread. The queue is bounded (oldest dropped) so an outage can't grow memory.
 */
class EventSender(private val url: String, private val http: OkHttpClient, private val maxBatch: Int = 50, private val maxQueue: Int = 1_000) {
    private val queue = ArrayDeque<QoeEvent>()
    private val json = Json { explicitNulls = false }

    @Synchronized fun push(e: QoeEvent) { queue.addLast(e); while (queue.size > maxQueue) queue.removeFirst() }
    val isFull: Boolean @Synchronized get() = queue.size >= maxBatch

    fun flush() {
        val batch = synchronized(this) { List(minOf(queue.size, 500)) { queue.removeFirst() } }
        if (batch.isEmpty()) return
        val ok = runCatching {
            http.newCall(Request.Builder().url(url).post(json.encodeToString(ListSerializer(QoeEvent.serializer()), batch)
                .toRequestBody("application/json".toMediaType())).build()).execute().use { it.isSuccessful || it.code in 400..499 }
        }.getOrDefault(false)
        if (!ok) synchronized(this) { batch.asReversed().forEach { queue.addFirst(it) }; while (queue.size > maxQueue) queue.removeFirst() }
    }
}
