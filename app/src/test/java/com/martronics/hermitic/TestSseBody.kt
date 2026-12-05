package com.martronics.hermitic

import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody
import okio.BufferedSource
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import kotlin.concurrent.thread

/**
 * SSE [ResponseBody] that emits [preEvents] immediately, waits for [gate], then emits
 * [postEvents] and closes. Tests use it to control when a terminal stream event arrives relative
 * to an HTTP response, making races deterministic instead of timing-dependent.
 */
class GatedSseResponseBody(
    private val preEvents: String,
    private val postEvents: String,
    gate: CountDownLatch,
) : ResponseBody() {
    private val chunks = LinkedBlockingQueue<String>()

    init {
        thread(isDaemon = true) {
            try {
                chunks.put(preEvents)
                gate.await()
                chunks.put(postEvents)
            } catch (_: Exception) {
                // Client cancelled before the stream finished; the sentinel still closes it.
            } finally {
                chunks.put(EOF)
            }
        }
    }

    override fun source(): BufferedSource = object : Source {
        private val buffer = Buffer()

        override fun read(sink: Buffer, byteCount: Long): Long {
            if (buffer.size > 0) return buffer.read(sink, byteCount)
            val next = chunks.take()
            if (next == EOF) return -1L
            buffer.writeUtf8(next)
            return read(sink, byteCount)
        }

        override fun timeout(): Timeout = Timeout()

        override fun close() = Unit
    }.buffer()

    override fun contentType() = "text/event-stream".toMediaTypeOrNull()
    override fun contentLength() = -1L

    private companion object {
        const val EOF = ""
    }
}