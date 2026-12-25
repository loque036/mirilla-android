package io.github.loque036.mirilla

import android.app.ActivityManager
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
import androidx.media3.common.VideoSize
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

/**
 * How many pixels of live video may be open at once, and how many more that nobody sees.
 * Each video holds many pictures in memory that Android doesn't count as the app's:
 * too many freeze a small device before Android ends the app.
 */
class Room(memory: Long, low: Boolean) {
    val seen: Long = when {
        memory < 4L shl 30 -> 6_000_000
        memory < 7L shl 30 -> 14_000_000
        else -> Long.MAX_VALUE
    }
    val unseen: Long = when {
        low -> 0
        memory < 4L shl 30 -> 1_500_000
        memory < 7L shl 30 -> 5_000_000
        else -> 16_000_000
    }
}

/** Which videos, from the oldest to the newest, have to go for the newest to fit. A size of 0 is not known. */
fun excess(sizes: List<Long>, room: Long): List<Int> {
    var left = room
    return sizes.indices.reversed().filter { i ->
        val fits = sizes[i] in 1..left
        if (fits) left -= sizes[i]
        !fits
    }
}

/** Plays one camera and gets itself going again whenever the picture stops. */
class LivePlayer private constructor(private val context: Context, private val server: Server, private val camera: Camera, private val high: Boolean) {
    enum class State { Waiting, Playing, Unsupported, Full }

    val state = MutableStateFlow(State.Waiting)

    /** Whether the view it was given shows its picture already. */
    val drawn = MutableStateFlow(false)
    private val main = Handler(Looper.getMainLooper())
    private var quality = if (high || !camera.hasSub) "main" else "sub"
    private var tries = 0
    private var released = false
    private var lastPosition = -1L
    private var stuckSince = 0L
    private var pixels = 0L // of its video, once known
    private var resting = false // stopped, to leave room for others
    private var refused = 0 // how often there was no decoder for it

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
        // Small pictures are never heard.
        if (!high && camera.hasSub) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        }
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (resting) return
                refused = 0
                state.value = State.Playing
                drawn.value = true
            }

            override fun onPlayerError(error: PlaybackException) {
                if (parked.remove(this@LivePlayer)) return release() // nobody waits for it
                val codec = error.errorCode in 4000..4999 || error.cause?.message?.contains("codec", ignoreCase = true) == true
                val format = error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
                if (codec && forget()) Unit // the device plays only so many videos: there is room now
                else if (codec && !format && shown.any { it !== this@LivePlayer && it.state.value == State.Playing }) return takeTurns()
                else if (codec && quality == "main" && camera.hasSub) quality = "sub" // for example H.265 on an old tablet
                else if (codec) state.value = State.Unsupported
                again()
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width == 0) return
                pixels = size.width.toLong() * size.height
                if (this@LivePlayer in shown && tooMany(context)) rest()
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

    /** Too many others play. It goes on when one of them is gone. */
    private fun rest() {
        resting = true
        state.value = State.Full
        drawn.value = false
        main.removeCallbacksAndMessages(null)
        player.stop()
    }

    /** All decoders are taken. Others may need theirs only for a moment longer. */
    private fun takeTurns() {
        rest()
        main.postDelayed(::goOn, minOf(2_000L shl minOf(refused++, 4), 30_000L))
    }

    private fun goOn() {
        main.removeCallbacksAndMessages(null)
        resting = false
        if (refused == 0) state.value = State.Waiting // or else the message stays until there is a picture
        start()
        main.postDelayed(::check, 1000)
    }

    fun show(view: TextureView) = player.setVideoTextureView(view)

    /** Nobody sees it any more. It stays connected for a moment, as people often come back. */
    fun leave() {
        sound = false
        drawn.value = false
        player.clearVideoSurface()
        shown -= this
        leaving.post { wake(context) }
        if (resting) return release()
        parked += this
        leaving.postDelayed({ if (parked.remove(this)) release() }, this, KEEP)
        fit(context)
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

        /** A smaller limit, for the tests. */
        var limit: Long? = null

        private val shown = mutableListOf<LivePlayer>()

        private fun open() = shown.sumOf { if (it.resting) 0L else it.pixels }

        /** One alone always plays, however large it is. */
        private fun tooMany(context: Context) = shown.count { !it.resting && it.pixels > 0 } > 1 && open() > most(context)

        private fun most(context: Context) = limit ?: room(context).seen

        private fun room(context: Context): Room {
            val memory = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
            return Room(memory.totalMem, memory.lowMemory)
        }

        private fun fit(context: Context) {
            for (old in excess(parked.map { it.pixels }, room(context).unseen).map { parked[it] }) {
                parked -= old
                leaving.removeCallbacksAndMessages(old)
                old.release()
            }
        }

        private fun wake(context: Context) {
            val most = most(context)
            for (p in shown.toList()) if (p.resting && (open() == 0L || open() + p.pixels <= most)) p.goOn()
        }

        /** The one that was left a moment ago, or a new one. */
        fun of(context: Context, server: Server, camera: Camera, high: Boolean): LivePlayer {
            val best = high || !camera.hasSub
            val old = parked.find { it.server === server && it.camera.id == camera.id && it.camera.hasSub == camera.hasSub && (it.high || !it.camera.hasSub) == best }
            if (old != null) {
                parked -= old
                leaving.removeCallbacksAndMessages(old)
                shown += old
                if (tooMany(context)) old.rest()
                return old
            }
            made++
            return LivePlayer(context.applicationContext, server, camera, high).also { shown += it }
        }

        /** Ends those nobody sees. False when there were none. */
        fun forget(): Boolean {
            val all = parked.toList()
            parked.clear()
            all.forEach {
                leaving.removeCallbacksAndMessages(it)
                it.release()
            }
            return all.isNotEmpty()
        }
    }
}
