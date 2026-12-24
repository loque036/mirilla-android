package io.github.loque036.mirilla

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import kotlin.concurrent.thread
import kotlin.math.abs

/** One sample as telephones send it. */
fun alaw(sample: Int): Byte {
    val x = minOf(abs(sample), 32635)
    val e = maxOf(32 - Integer.numberOfLeadingZeros(x) - 8, 0)
    val sign = if (sample >= 0) 0x80 else 0
    return ((sign or (e shl 4) or ((x shr (if (e > 0) e + 3 else 4)) and 15)) xor 0x55).toByte()
}

/** Sends what the microphone hears to a doorbell. Needs the permission to record. */
class Talk(server: Server, camera: String, private val onState: (State, String?) -> Unit) {
    enum class State { Connecting, On, Off }

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var over = false

    private val listener = object : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            val error = Server.errorIn(text)
            if (error != null) return stop(error)
            main.post { if (!over) onState(State.On, null) }
            thread(name = "microphone") { record(webSocket) }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = stop("talk_ended")
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            stop(if (response != null) "server" else "talk_ended")
    }

    private var socket: WebSocket? = null

    @SuppressLint("MissingPermission") // asked for before this is made
    private fun record(to: WebSocket) {
        val least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val microphone = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least, PART * 8))
        } catch (_: Exception) {
            return stop("talk_mic")
        }
        if (microphone.state != AudioRecord.STATE_INITIALIZED) {
            microphone.release()
            return stop("talk_mic")
        }
        val filters = listOfNotNull(
            if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(microphone.audioSessionId) else null,
            if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(microphone.audioSessionId) else null,
        )
        try {
            filters.forEach { it.enabled = true }
            microphone.startRecording()
            val sound = ShortArray(PART)
            while (!over) {
                val n = microphone.read(sound, 0, PART)
                if (n < 0) return stop("talk_mic")
                // Behind on a bad connection: leave some out rather than talk late.
                if (n > 0 && to.queueSize() < 4000) to.send(ByteArray(n) { alaw(sound[it].toInt()) }.toByteString())
            }
        } catch (_: IllegalStateException) {
            stop("talk_mic")
        } finally {
            filters.forEach { it.release() }
            microphone.release()
        }
    }

    init {
        onState(State.Connecting, null)
        socket = Server.http.newWebSocket(server.request("talk/$camera").build(), listener)
    }

    fun stop(error: String? = null) {
        if (over) return
        over = true
        socket?.close(1000, null)
        main.post { onState(State.Off, error) }
    }

    private companion object {
        const val RATE = 8000
        const val PART = 320 // 40 ms
    }
}
