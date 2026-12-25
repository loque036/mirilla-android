package io.github.loque036.mirilla

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Pictures of recordings, kept for a while. */
object Pictures {
    private val kept = object : LruCache<String, ImageBitmap>(24 shl 20) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val few = Semaphore(4)

    fun have(path: String): ImageBitmap? = kept[path]

    suspend fun get(server: Server, path: String): ImageBitmap? = kept[path] ?: few.withPermit {
        try {
            server.file(path) { r ->
                val bytes = r.body.bytes()
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
                val small = BitmapFactory.Options().apply { while (size.outWidth / (inSampleSize.coerceAtLeast(1) * 2) >= 480) inSampleSize = inSampleSize.coerceAtLeast(1) * 2 }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, small)?.asImageBitmap()
            }?.also { kept.put(path, it) }
        } catch (_: Refused) {
            null
        }
    }

    fun forget() = kept.evictAll()
}

/** A picture of a recording as soon as it is here; until then the one before. */
@Composable
fun recordedPicture(server: Server, path: String?): ImageBitmap? = produceState(path?.let(Pictures::have), path) {
    if (path != null) Pictures.get(server, path)?.let { value = it }
}.value

/** What the recordings screen shows. It outlives the screen, to be there at once the next time. */
@Stable
class Recordings {
    var camera by mutableStateOf("")
    var day by mutableStateOf<LocalDate?>(null) // null is today
    var all by mutableStateOf(false)
    var full by mutableStateOf(false)
    var sound by mutableStateOf(false)

    var track by mutableStateOf<Track?>(null)
        private set
    var list by mutableStateOf<List<Movement>>(emptyList()) // newest first
        private set
    private var loaded: Triple<String, LocalDate?, Boolean>? = null
    private var data: Clips? = null

    /** Loaded before anybody opened the screen. */
    private var early = false

    /** Gets the latest recordings and their first pictures, for the screen to be there at once. */
    suspend fun prepare(server: Server, home: Home, shift: Long) {
        if (track != null && !early) return
        val c = startCamera(home, camera) ?: return
        val now = System.currentTimeMillis() + shift
        val d = try {
            server.clips(today(c.tz, now).toString(), c.tz, c.id)
        } catch (_: Refused) {
            return
        }
        if (track != null && !early || day != null || all) return // somebody was quicker
        camera = c.id
        take(d, Triple(c.id, null, false))
        early = true
        at = d.clips.lastOrNull()?.start ?: track!!.from
        d.clips.lastOrNull()?.let { Pictures.get(server, it.picture(it.start)) }
        list.take(6).forEach { Pictures.get(server, it.picture) }
    }

    /** True once if it was loaded early: then the latest recording is wanted, not an earlier place. */
    fun opened() = early.also { early = false }

    /** The moment on the screen. */
    var at by mutableLongStateOf(0L)

    /** Takes what Mirilla sent. True when it is another day or camera than before. */
    fun take(d: Clips, wanted: Triple<String, LocalDate?, Boolean>): Boolean {
        val old = loaded
        if (old == wanted && data == d) return false
        loaded = wanted
        data = d
        track = Track(d, wanted.first)
        list = movements(d.clips).asReversed()
        return old?.first != wanted.first || old.second != wanted.second
    }

    /** Goes to a moment of a camera. */
    fun show(camera: Camera, at: Long, today: LocalDate) {
        clear()
        this.camera = camera.id
        day = today(camera.tz, at).takeIf { it < today }
        this.at = at
    }

    /** Leaves for another camera or day. */
    fun clear() {
        track = null
        list = emptyList()
        loaded = null
        early = false
    }
}

/** The camera the recordings begin with. */
fun startCamera(home: Home, last: String): Camera? = home.cameras.find { it.id == last } ?: home.cameras.firstOrNull { it.record } ?: home.cameras.firstOrNull()

fun today(tz: String, now: Long): LocalDate = Instant.ofEpochMilli(now).atZone(zone(tz)).toLocalDate()
fun zone(tz: String): ZoneId = runCatching { ZoneId.of(tz) }.getOrDefault(ZoneId.of("UTC"))

/** Plays recordings, one file after the other. [say] shows a short message. */
@Stable
class Playback(private val context: Context, private val server: Server, private val rec: Recordings, private val say: (Int) -> Unit) {
    var playing by mutableStateOf(false)
        private set
    var speed by mutableFloatStateOf(1f)
        private set

    /** The clip at the moment on the screen, if there is one. */
    var open by mutableStateOf<Clip?>(null)
        private set

    /** Whether the video's own picture is there. */
    var drawn by mutableStateOf(false)
        private set

    /** Why there is no video. */
    var gap by mutableStateOf<Int?>(null)
        private set
    var dragging = false
        private set

    private val main = Handler(Looper.getMainLooper())
    private var given: Clip? = null // what the player has
    private var busy = false // it is looking for a position; only the latest one counts
    private var again = false
    private var goOn = false

    private val sources = ProgressiveMediaSource.Factory(
        OkHttpDataSource.Factory(Server.patient).setDefaultRequestProperties(mapOf("Cookie" to "${Server.COOKIE}=${server.token}")),
    )
    private val player = ExoPlayer.Builder(context.applicationContext).build().apply {
        volume = 0f
        addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) {
                playing = on
            }

            override fun onRenderedFirstFrame() {
                if (given != null && same(given, open)) drawn = true
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state != Player.STATE_READY && state != Player.STATE_ENDED) return
                busy = false
                if (again) return find()
                if (state == Player.STATE_ENDED && playWhenReady && !dragging) follow()
            }

            override fun onPlayerError(error: PlaybackException) {
                busy = false
                val codec = error.errorCode in 4000..4999
                if (codec && LivePlayer.forget()) return prepare() // the device plays only so many videos
                given = null
                playWhenReady = false
                drawn = false
                gap = if (codec) R.string.unsupported else R.string.error_clip_not_found
            }
        })
    }

    private fun same(a: Clip?, b: Clip?) = a?.camera == b?.camera && a?.start == b?.start

    fun show(view: TextureView) = player.setVideoTextureView(view)

    fun sound(on: Boolean) {
        player.volume = if (on) 1f else 0f
    }

    fun faster() {
        speed = when (speed) { 1f -> 4f; 4f -> 16f; else -> 1f }
        player.setPlaybackSpeed(speed)
    }

    /** Goes to a moment. It goes on playing if it was, unless [go] says something else. */
    fun seek(at: Long, go: Boolean? = null) {
        val track = rec.track ?: return
        rec.at = at.coerceIn(track.from, maxOf(track.from, minOf(track.to - 1, System.currentTimeMillis() + context.app.clockShift)))
        val on = go ?: player.playWhenReady
        val clip = track.clipAt(rec.at)
        main.removeCallbacksAndMessages(null)
        open = clip
        if (clip == null) {
            rest()
            gap = if (track.clips.isNotEmpty()) R.string.nothing_here else R.string.no_recordings
            return
        }
        gap = null
        if (same(clip, given)) {
            find()
            player.playWhenReady = on
            return
        }
        drawn = false
        player.playWhenReady = false
        // Dragging across many clips must not load them all.
        if (dragging) main.postDelayed({ load(clip, false) }, 150) else load(clip, on)
    }

    private fun load(clip: Clip, on: Boolean) {
        given = clip
        again = false
        busy = true
        player.setMediaSource(sources.createMediaSource(MediaItem.fromUri(server.request("${clip.path}/video").build().url.toString())), rec.at - clip.start)
        player.prepare()
        player.playWhenReady = on
    }

    private fun find() {
        if (busy) {
            again = true
            return
        }
        again = false
        val to = rec.at - (given ?: return).start
        if (kotlin.math.abs(player.currentPosition - to) < 50) return
        busy = true
        player.setSeekParameters(if (dragging) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)
        player.seekTo(to)
    }

    fun grab() {
        goOn = player.playWhenReady
        player.playWhenReady = false
        dragging = true
    }

    fun drop() {
        if (!dragging) return
        dragging = false
        // While dragging, only the nearest easy picture was shown.
        if (given != null && player.playbackState == Player.STATE_READY && !busy) {
            busy = true
            player.setSeekParameters(SeekParameters.EXACT)
            player.seekTo(rec.at - given!!.start)
        }
        seek(rec.at, goOn)
    }

    fun toggle() {
        when {
            player.playWhenReady -> player.playWhenReady = false
            open == null || given == null -> seek(rec.at, true)
            player.playbackState == Player.STATE_ENDED -> seek(open!!.start, true)
            else -> player.playWhenReady = true
        }
    }

    /** At the end of a clip the next one follows, however much later it began. */
    private fun follow() {
        val next = open?.let { rec.track?.after(it) }
        if (next != null) return seek(next.start, true)
        player.playWhenReady = false
        say(R.string.last_clip)
    }

    fun skip(forward: Boolean) {
        val to = rec.track?.next(rec.at, forward) ?: return say(if (forward) R.string.last_clip else R.string.first_clip)
        seek(to)
    }

    /** Keeps the time on the screen up with the video. */
    fun tick() {
        val clip = open ?: return
        if (dragging || busy || !player.isPlaying || !same(clip, given)) return
        rec.at = minOf(clip.start + player.currentPosition, clip.end - 1)
    }

    /** Stops without forgetting where it was. */
    fun rest() {
        main.removeCallbacksAndMessages(null)
        given = null
        busy = false
        again = false
        drawn = false
        player.playWhenReady = false
        player.stop()
        player.clearMediaItems()
    }

    fun release() {
        main.removeCallbacksAndMessages(null)
        player.release()
    }
}
