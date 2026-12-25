package io.github.loque036.mirilla

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.format.DateTimeFormatter

private const val STRIP = 600_000L // the lower bar shows ten minutes
private val exact = DateTimeFormatter.ofPattern("HH:mm:ss")
private val short = DateTimeFormatter.ofPattern("HH:mm")

fun timeText(at: Long, tz: String): String = exact.format(Instant.ofEpochMilli(at).atZone(zone(tz)))
fun shortTime(at: Long, tz: String): String = short.format(Instant.ofEpochMilli(at).atZone(zone(tz)))

private fun DrawScope.blocks(all: List<Span>, from: Long, to: Long, color: Color, inset: Float, height: Float = size.height) {
    val scale = size.width / (to - from)
    for (s in all) {
        if (s.to < from || s.from > to) continue
        val left = maxOf(0f, (s.from - from) * scale)
        val width = maxOf(3.dp.toPx(), minOf(size.width, (s.to - from) * scale) - left)
        drawRoundRect(color, Offset(left, inset), Size(width, height - inset * 2), CornerRadius(minOf(width / 2, 6.dp.toPx())))
    }
}

private fun DrawScope.needle(x: Float, color: Color, height: Float = size.height) =
    drawRoundRect(color, Offset(x - 1.5.dp.toPx(), 0f), Size(3.dp.toPx(), height), CornerRadius(1.5.dp.toPx()))

/** Tells where the finger is, from the first touch until it is lifted. */
private fun Modifier.held(key: Any?, onDown: (Float) -> Unit, onMove: (Float) -> Unit, onUp: () -> Unit) = pointerInput(key) {
    awaitEachGesture {
        val first = awaitFirstDown()
        first.consume()
        onDown(first.position.x)
        try {
            while (true) {
                val p = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                if (!p.pressed) break
                if (p.position != p.previousPosition) onMove(p.position.x)
                p.consume()
            }
        } finally {
            onUp()
        }
    }
}

/** The whole day. Touching it goes there; near a movement, to its beginning. */
@Composable
fun DayBar(server: Server, camera: Camera, track: Track, rec: Recordings, playback: Playback) {
    val colors = MaterialTheme.colorScheme
    val app = LocalContext.current.app
    val t by rememberUpdatedState(track)
    val length = track.to - track.from
    var finger by remember { mutableStateOf<Float?>(null) }
    val description = stringResource(R.string.time_of_day)
    BoxWithConstraints(Modifier.fillMaxWidth().zIndex(1f)) {
        val wide = maxWidth
        val go = { x: Float, width: Int ->
            finger = x.coerceIn(0f, width.toFloat())
            val now = System.currentTimeMillis() + app.clockShift
            val at = minOf(t.from + (finger!! / width * (t.to - t.from)).toLong(), now)
            playback.seek(t.touched(at, 12.dp.value.toLong() * (t.to - t.from) / wide.value.toLong()), false)
        }
        Column {
            var width by remember { mutableIntStateOf(1) }
            Canvas(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainer).testTag("day-bar")
                    .semantics {
                        contentDescription = description
                        stateDescription = timeText(rec.at, camera.tz)
                        progressBarRangeInfo = ProgressBarRangeInfo(((rec.at - track.from).toFloat() / length).coerceIn(0f, 1f), 0f..1f)
                        setProgress { playback.seek(t.from + (it * (t.to - t.from)).toLong()); true }
                    }
                    .held(playback, { playback.grab(); go(it, width) }, { go(it, width) }, { finger = null; playback.drop() }),
            ) {
                width = size.width.toInt()
                val now = (System.currentTimeMillis() + app.clockShift - track.from).toFloat() / length * size.width
                if (now < size.width) drawRect(colors.background, Offset(maxOf(0f, now), 0f), alpha = .55f)
                blocks(track.dayFilmed, track.from, track.to, colors.surfaceContainerHighest, 10.dp.toPx())
                blocks(track.dayMoving, track.from, track.to, colors.tertiary, 10.dp.toPx())
                needle((rec.at - track.from).toFloat() / length * size.width, colors.primary)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.SpaceBetween) {
                for (i in 0..4) Text(if (i == 4) "24:00" else shortTime(track.from + length * i / 4, camera.tz), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
        }
        finger?.let { x ->
            val half = 80.dp
            val middle = (wide * (x / constraints.maxWidth)).coerceIn(half, maxOf(half, wide - half))
            val clip = track.clipAt(rec.at)
            var path by remember { mutableStateOf<String?>(null) }
            val wanted = clip?.picture(rec.at)
            LaunchedEffect(wanted) {
                delay(100)
                path = wanted
            }
            val picture = recordedPicture(server, path)
            Column(
                Modifier.align(Alignment.TopStart).offset(middle - half, (-8).dp).width(half * 2).above().background(colors.inverseSurface, RoundedCornerShape(16.dp)).padding(6.dp),
                Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
            ) {
                if (clip != null && picture != null) Image(picture, null, Modifier.fillMaxWidth().aspectRatio(camera.shownShape).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.FillBounds)
                Text(timeText(rec.at, camera.tz), color = colors.inverseOnSurface, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Ten minutes around the moment on the screen. It is dragged like a tape. */
@Composable
fun Strip(camera: Camera, track: Track, rec: Recordings, playback: Playback) {
    val colors = MaterialTheme.colorScheme
    val measure = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val from = remember { longArrayOf(0) }
    val start = remember { floatArrayOf(0f) }
    var width by remember { mutableIntStateOf(1) }
    Canvas(
        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainer).testTag("strip").held(
            playback,
            { x -> playback.grab(); start[0] = x; from[0] = rec.at },
            { x -> playback.seek(from[0] - ((x - start[0]) / width * STRIP).toLong(), false) },
            playback::drop,
        ),
    ) {
        width = size.width.toInt()
        val a = rec.at - STRIP / 2
        val b = a + STRIP
        val text = 18.dp.toPx()
        blocks(track.nearFilmed, a, b, colors.surfaceContainerHighest, 8.dp.toPx(), size.height - text)
        blocks(track.nearMoving, a, b, colors.tertiary, 8.dp.toPx(), size.height - text)
        var m = (a / 120_000 + 1) * 120_000
        while (m < b) {
            val label = measure.measure(shortTime(m, camera.tz), style)
            drawText(label, topLeft = Offset((m - a).toFloat() / STRIP * size.width - label.size.width / 2, size.height - text))
            m += 120_000
        }
        needle(size.width / 2, colors.primary, size.height - text)
    }
}

/** Puts something above the place it would have, without needing room there. */
private fun Modifier.above() = layout { it, limits ->
    val p = it.measure(limits.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    layout(p.width, 0) { p.place(0, -p.height) }
}
