package io.github.loque036.mirilla

import kotlinx.serialization.Serializable

/** One video file. Times are in milliseconds; [moves] counts from its start. */
@Serializable
data class Clip(
    val camera: String,
    val start: Long,
    val length: Long,
    val always: Boolean = false,
    val moves: List<List<Long>> = emptyList(),
) {
    val end get() = start + length
    val path get() = "clips/$camera/$start"

    /** The picture at a moment. One per ten seconds is plenty, and they are kept. */
    fun picture(at: Long) = if (always) "$path/picture?at=${maxOf(0, (at - start + 5_000) / 10_000 * 10)}" else "$path/picture"
}

@Serializable
data class Clips(val clips: List<Clip> = emptyList(), val from: Long = 0, val to: Long = 0)

/** Something moved: a clip that was saved for it, or a part of a video that is always recorded. */
data class Movement(val clip: Clip, val at: Long, val end: Long, val picture: String) {
    val camera get() = clip.camera
    val key get() = "$camera/$at"
}

data class Span(val from: Long, val to: Long)

/** Neighbours that would touch on the screen become one. */
fun merged(all: List<Span>, gap: Long): List<Span> {
    val out = ArrayList<Span>()
    for (s in all) {
        val last = out.lastOrNull()
        if (last != null && s.from - last.to <= gap) out[out.size - 1] = Span(last.from, maxOf(last.to, s.to)) else out += s
    }
    return out
}

/** All movement in these clips, oldest first. What goes on in the next file is still one movement. */
fun movements(clips: List<Clip>): List<Movement> {
    val all = clips.flatMap { c ->
        if (!c.always) listOf(Movement(c, c.start, c.end, "${c.path}/picture"))
        else c.moves.filter { it.size == 2 }.mapIndexed { i, (a, b) ->
            Movement(c, c.start + a, c.start + b, "${c.path}/picture" + if (i > 0) "?at=${(a + 2000) / 1000}" else "")
        }
    }.sortedBy { it.at }
    val out = ArrayList<Movement>()
    val latest = HashMap<String, Int>()
    for (m in all) {
        val i = latest[m.camera]
        val last = i?.let { out[it] }
        if (last != null && m.clip.always && last.clip.always && m.clip != last.clip && m.at - last.end < 10_000) {
            out[i] = last.copy(end = maxOf(last.end, m.end))
        } else {
            latest[m.camera] = out.size
            out += m
        }
    }
    return out
}

/** One day of one camera. */
class Track(data: Clips, camera: String) {
    val from = data.from
    val to = data.to
    val clips = data.clips.filter { it.camera == camera }.sortedBy { it.start }
    val moves = movements(clips)
    private val filmed = clips.filter { it.always }.map { Span(it.start, it.end) }
    private val moving = moves.map { Span(it.at, it.end) }

    // For the bar of the whole day, and for the one of a few minutes.
    val dayFilmed = merged(filmed, 30_000)
    val dayMoving = merged(moving, 30_000)
    val nearFilmed = merged(filmed, 2_000)
    val nearMoving = merged(moving, 2_000)

    fun clipAt(at: Long) = clips.lastOrNull { it.start <= at && at < it.end }
    fun after(clip: Clip) = clips.firstOrNull { it.start > clip.start }

    /** Where to start watching: a little earlier, if that was recorded. */
    fun before(m: Movement) = if (m.clip.always) maxOf(m.at - 3_000, m.clip.start, from) else m.at

    fun moveAt(at: Long) = moves.lastOrNull { at >= it.at && at < it.end } ?: moves.firstOrNull { at >= it.at - 3_500 && at < it.end }

    /** The movement before or after a moment. A camera that films always may have had a quiet day: then the file. */
    fun next(at: Long, forward: Boolean): Long? {
        val starts = moves.map(::before).ifEmpty { clips.map { it.start } }
        return if (forward) starts.firstOrNull { it > at + 500 } else starts.lastOrNull { it < at - 3_000 }
    }

    /** Movement next to the finger counts as touched, because the marks are narrow. */
    fun touched(at: Long, reach: Long): Long {
        fun away(m: Movement) = if (at < m.at) m.at - at else maxOf(0, at - m.end)
        val m = moves.minByOrNull(::away)?.takeIf { away(it) <= if (clipAt(at) != null) reach / 2 else reach }
        return if (m != null && (at < m.at || at >= m.end)) before(m) else at
    }
}
