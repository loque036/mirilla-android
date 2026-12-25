package io.github.loque036.mirilla

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Reads a camera's video, an endless MP4 file, from Mirilla. */
private class LiveSource(private val server: Server, private val path: String) : BaseDataSource(true) {
    private val end = ByteString.EMPTY
    private val queue = LinkedBlockingQueue<ByteString>()
    private val waiting = AtomicLong()
    private var socket: WebSocket? = null
    private var part = end
    private var at = 0

    @Volatile private var problem: String? = null

    override fun open(spec: DataSpec): Long {
        transferInitializing(spec)
        socket = Server.http.newWebSocket(server.request(path).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("""{"type":"mse","value":"$CODECS"}""")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val m = runCatching { json.decodeFromString<JsonObject>(text) }.getOrNull() ?: return
                if (m["type"]?.jsonPrimitive?.content == "error") stop(m["value"]?.jsonPrimitive?.content ?: "error")
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                // The player stopped reading; starting again is quicker than catching up.
                if (waiting.addAndGet(bytes.size.toLong()) > MOST) stop("too late") else queue.put(bytes)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = stop("closed")
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = stop("lost")
        })
        transferStarted(spec)
        return C.LENGTH_UNSET.toLong()
    }

    private fun stop(why: String) {
        problem = why
        queue.put(end)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (at == part.size) {
            part = try {
                queue.poll(QUIET, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                throw java.io.InterruptedIOException()
            } ?: throw IOException("nothing came")
            at = 0
            if (part.size == 0) throw IOException(problem ?: "closed")
        }
        val n = minOf(length, part.size - at)
        part.copyInto(at, buffer, offset, n)
        at += n
        waiting.addAndGet(-n.toLong())
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri = Uri.parse("mirilla:$path")

    override fun close() {
        socket?.cancel()
        socket = null
    }

    private companion object {
        const val CODECS = "avc1.640029,avc1.64002A,avc1.640033,hvc1.1.6.L153.B0,mp4a.40.2,mp4a.40.5,flac,opus"
        const val MOST = 24L shl 20
        const val QUIET = 12L
    }
}

/** Plays one camera and gets itself going again whenever the picture stops. */
class LivePlayer private constructor(context: Context, private val server: Server, private val camera: Camera, private val high: Boolean) {
    enum class State { Waiting, Playing, Unsupported }

    val state = MutableStateFlow(State.Waiting)

    /** Whether the view it was given shows its picture already. */
    val drawn = MutableStateFlow(false)
    private val main = Handler(Looper.getMainLooper())
    private var quality = if (high || !camera.hasSub) "main" else "sub"
    private var tries = 0
    private var released = false
    private var lastPosition = -1L
    private var stuckSince = 0L

    private val sources = ProgressiveMediaSource.Factory(
        { LiveSource(server, "live/${camera.id}/$quality") },
        ExtractorsFactory { arrayOf(FragmentedMp4Extractor(SubtitleParser.Factory.UNSUPPORTED)) },
    ).setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0))

    private val player: ExoPlayer = ExoPlayer.Builder(context)
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(2_000, 10_000, 150, 300)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build(),
        )
        .build()

    var sound = false
        set(on) {
            field = on
            player.volume = if (on) 1f else 0f
        }

    init {
        player.volume = 0f
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                state.value = State.Playing
                drawn.value = true
            }

            override fun onPlayerError(error: PlaybackException) {
                val codec = error.errorCode in 4000..4999 || error.cause?.message?.contains("codec", ignoreCase = true) == true
                if (codec && forget()) Unit // the device plays only so many videos: there is room now
                else if (codec && quality == "main" && camera.hasSub) quality = "sub" // for example H.265 on an old tablet
                else if (codec) state.value = State.Unsupported
                again()
            }

            override fun onPlaybackStateChanged(s: Int) {
                if (s == Player.STATE_ENDED) again()
            }
        })
        start()
        main.postDelayed(::check, 1000)
    }

    private fun start() {
        player.setMediaSource(sources.createMediaSource(MediaItem.fromUri("mirilla:live")))
        player.playWhenReady = true
        player.prepare()
        stuckSince = System.currentTimeMillis()
    }

    private fun again() {
        if (released) return
        if (state.value == State.Playing) state.value = State.Waiting
        player.stop()
        main.removeCallbacksAndMessages(null)
        val wait = minOf(1000L shl minOf(tries++, 5), 30_000L)
        main.postDelayed({ start(); main.postDelayed(::check, 1000) }, wait)
    }

    // Stay close to live: a little faster when late.
    private fun check() {
        if (released) return
        val now = System.currentTimeMillis()
        val position = player.currentPosition
        if (position != lastPosition) {
            lastPosition = position
            stuckSince = now
            if (player.isPlaying) {
                tries = 0
                state.value = State.Playing
            }
        } else if (now - stuckSince > 10_000) return again()
        val late = player.bufferedPosition - position
        val speed = if (late > 4_000) 1.5f else if (late > 1_500) 1.1f else 1f
        if (player.playbackParameters.speed != speed) player.playbackParameters = PlaybackParameters(speed)
        main.postDelayed(::check, 1000)
    }

    fun show(view: TextureView) = player.setVideoTextureView(view)

    /** Nobody sees it any more. It stays connected for a moment, as people often come back. */
    fun leave() {
        sound = false
        drawn.value = false
        player.clearVideoSurface()
        parked += this
        leaving.postDelayed({ if (parked.remove(this)) release() }, this, KEEP)
    }

    private fun release() {
        released = true
        main.removeCallbacksAndMessages(null)
        player.release()
    }

    companion object {
        private const val KEEP = 30_000L
        private val leaving = Handler(Looper.getMainLooper())
        private val parked = mutableListOf<LivePlayer>()

        /** How many were made, for the tests. */
        var made = 0
            private set

        /** The one that was left a moment ago, or a new one. */
        fun of(context: Context, server: Server, camera: Camera, high: Boolean): LivePlayer {
            val best = high || !camera.hasSub
            val old = parked.find { it.server === server && it.camera.id == camera.id && it.camera.hasSub == camera.hasSub && (it.high || !it.camera.hasSub) == best }
            if (old != null) {
                parked -= old
                leaving.removeCallbacksAndMessages(old)
                return old
            }
            made++
            return LivePlayer(context.applicationContext, server, camera, high)
        }

        /** Ends those nobody sees. False when there were none. */
        fun forget(): Boolean {
            val all = parked.toList()
            parked.clear()
            leaving.removeCallbacksAndMessages(null)
            all.forEach { it.release() }
            return all.isNotEmpty()
        }
    }
}
