package io.github.loque036.mirilla

import android.view.TextureView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

private val dayText = DateTimeFormatter.ofPattern("dd/MM/yyyy")

fun lengthText(ms: Long): String {
    val s = maxOf(1, (ms + 500) / 1000)
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun RecordingsScreen(server: Server, home: Home, rec: Recordings, wide: Boolean, onSetup: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val camera = startCamera(home, rec.camera)
    if (camera == null) {
        Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) { Text(stringResource(R.string.no_cameras), textAlign = TextAlign.Center) }
        return
    }
    if (rec.camera != camera.id) rec.camera = camera.id
    val say = { text: Int -> Toast.makeText(app, text, Toast.LENGTH_SHORT).show() }
    val playback = remember(server) { Playback(context, server, rec, say) }
    DisposableEffect(playback) { onDispose { playback.release() } }
    LifecycleStartEffect(playback) {
        if (rec.track != null) playback.seek(rec.at, false)
        onStopOrDispose { playback.rest() }
    }
    LaunchedEffect(playback, rec.sound, camera.id) { playback.sound(rec.sound && camera.info.audio.isNotEmpty()) }
    LaunchedEffect(playback, playback.playing) {
        while (playback.playing) {
            playback.tick()
            delay(100)
        }
    }
    if (playback.playing) KeepScreenOn()

    // Asks again now and then, as new recordings come in.
    val owner = LocalLifecycleOwner.current
    val wanted = Triple(camera.id, rec.day, rec.all)
    LaunchedEffect(server, wanted, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    val day = rec.day ?: today(camera.tz, System.currentTimeMillis() + app.clockShift)
                    val d = server.clips(day.toString(), camera.tz, if (rec.all) "" else camera.id)
                    val other = rec.take(d, wanted)
                    if (rec.opened()) {
                        rec.track!!.clips.lastOrNull()?.let { if (it.start != rec.at) playback.seek(it.start, false) }
                    } else if (other) {
                        val track = rec.track!!
                        // The same moment on another camera, if it was recorded; or else the latest.
                        playback.seek(if (track.clipAt(rec.at) != null) rec.at else track.clips.lastOrNull()?.start ?: track.from, false)
                    }
                } catch (e: Refused) {
                    if (rec.track == null) Toast.makeText(app, errorText(app, e.code), Toast.LENGTH_SHORT).show()
                }
                delay(10_000)
            }
        }
    }
    val leaveFor = { change: () -> Unit ->
        playback.rest()
        rec.clear()
        change()
    }

    var saving by remember { mutableStateOf<Clip?>(null) }
    saving?.let { SaveDialog(server, camera, rec, it) { saving = null } }

    BackHandler(rec.full) { rec.full = false }
    val window = LocalActivity.current?.window
    DisposableEffect(rec.full, window) {
        if (window == null || !rec.full) return@DisposableEffect onDispose { }
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }

    val shape = if (camera.fit == "whole") camera.ownShape else camera.shownShape
    val shown by rememberUpdatedState(camera)
    val video = remember(playback) { movableContentOf { modifier: Modifier -> Video(server, shown, rec, playback, modifier) } }
    val tools = @Composable {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
            IconButton({ playback.skip(false) }, Modifier.testTag("earlier")) { Icon(Icons.Earlier, stringResource(R.string.earlier)) }
            FilledIconButton(playback::toggle, Modifier.size(64.dp, 48.dp).testTag("play-${playback.playing}")) { Icon(if (playback.playing) Icons.Pause else Icons.Play, stringResource(if (playback.playing) R.string.pause else R.string.play)) }
            IconButton({ playback.skip(true) }, Modifier.testTag("later")) { Icon(Icons.Later, stringResource(R.string.later)) }
            TextButton(playback::faster) { Text(stringResource(R.string.speed, playback.speed.toInt()).substringAfterLast(' ')) }
            Spacer(Modifier.weight(1f))
            IconButton({ rec.sound = !rec.sound }, enabled = camera.info.audio.isNotEmpty()) { Icon(if (rec.sound) Icons.Sound else Icons.Mute, stringResource(if (rec.sound) R.string.sound_on else R.string.sound_off)) }
            IconButton({
                if (playback.playing) playback.toggle()
                saving = playback.open
            }, Modifier.testTag("save"), enabled = playback.open != null) { Icon(Icons.Download, stringResource(R.string.download)) }
            IconButton({ rec.full = !rec.full }, Modifier.testTag("full")) { Icon(if (rec.full) Icons.Leave else Icons.Full, stringResource(if (rec.full) R.string.leave_full else R.string.full_screen)) }
        }
    }
    val bars = @Composable {
        rec.track?.let {
            DayBar(server, camera, it, rec, playback)
            Strip(camera, it, rec, playback)
        }
    }

    if (rec.full) {
        var controls by remember { mutableStateOf(true) }
        LaunchedEffect(controls, playback.playing) {
            if (controls && playback.playing) {
                delay(4_000)
                controls = false
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, null) { controls = !controls }, Alignment.Center) {
            video(Modifier.aspectRatio(shape))
            if (controls) Surface(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(12.dp).widthIn(max = 840.dp), RoundedCornerShape(28.dp), MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = .92f), MaterialTheme.colorScheme.onSurface) {
                Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) {
                    tools()
                    bars()
                }
            }
        }
        return
    }

    val sides = WindowInsetsSides.Top + WindowInsetsSides.End + if (wide) WindowInsetsSides.Bottom else WindowInsetsSides.Top
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(sides)).padding(horizontal = 16.dp)) {
        val two = maxWidth >= 560.dp && maxWidth > maxHeight
        val head = @Composable { Head(home, camera, rec, two && maxWidth < 840.dp, leaveFor, onSetup) }
        val player = @Composable { modifier: Modifier ->
            Column(modifier, Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f, fill = false).fillMaxWidth(), Alignment.Center) { video(Modifier.aspectRatio(shape).clip(RoundedCornerShape(24.dp))) }
                tools()
                bars()
            }
        }
        val list = @Composable { modifier: Modifier -> Movements(server, home, rec, modifier) { m ->
            if (m.camera != camera.id) {
                playback.rest()
                rec.camera = m.camera
            }
            val to = if (m.camera == camera.id) rec.track?.before(m) else null
            if (to != null) playback.seek(to, true) else rec.at = m.at
        } }
        if (two) Row(Modifier.fillMaxSize().padding(top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(16.dp)) {
            player(Modifier.weight(1.6f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(8.dp)) {
                head()
                list(Modifier.weight(1f))
            }
        } else Column(Modifier.fillMaxSize().padding(top = 8.dp), Arrangement.spacedBy(10.dp)) {
            head()
            // The picture comes first; the list gets the rest, but always room for one.
            player(Modifier.heightIn(max = (this@BoxWithConstraints.maxHeight - 230.dp).coerceAtLeast(200.dp)))
            list(Modifier.weight(1f))
        }
    }
}

/** The picture, the time in it, and why there is none. */
@Composable
private fun Video(server: Server, camera: Camera, rec: Recordings, playback: Playback, modifier: Modifier) {
    val context = LocalContext.current
    val view = remember { TextureView(context) }
    LaunchedEffect(playback) { playback.show(view) }
    Box(modifier.clipToBounds().background(Color.Black).testTag("video-${playback.drawn}"), Alignment.Center) {
        val size = (if (camera.fit == "whole") Modifier.aspectRatio(camera.ownShape) else Modifier.fillMaxSize()).cropped(camera)
        AndroidView({ view }, size)
        val gap = playback.gap
        val clip = playback.open
        val still = recordedPicture(server, if (playback.drawn) null else clip?.picture(rec.at))
        when {
            gap != null -> Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(gap), Modifier.padding(horizontal = 24.dp), Color.White, textAlign = TextAlign.Center)
                    if (clip == null && rec.track?.next(rec.at, true) != null) FilledTonalButton({ playback.skip(true) }) { Text(stringResource(R.string.go_next)) }
                }
            }
            playback.drawn -> {}
            else -> Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
                if (still != null) Image(still, null, size, contentScale = ContentScale.FillBounds) else LoadingIndicator(color = Color.White)
            }
        }
        if (rec.track != null) Text(
            clockText(rec.at, camera.tz),
            Modifier.align(Alignment.TopStart).padding(12.dp).background(Color(0xB3000000), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp).testTag("rec-clock"),
            Color.White, style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** Which camera and which day. */
@Composable
private fun Head(home: Home, camera: Camera, rec: Recordings, tight: Boolean, leaveFor: (() -> Unit) -> Unit, onSetup: () -> Unit) {
    val app = LocalContext.current.app
    val latest = today(camera.tz, System.currentTimeMillis() + app.clockShift)
    val day = rec.day ?: latest
    val go = { to: LocalDate -> leaveFor { rec.day = to.takeIf { it < latest } } }
    var cameras by remember { mutableStateOf(false) }
    var calendar by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(
                stringResource(R.string.recordings), Modifier.weight(1f),
                style = if (tight) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (home.admin) IconButton(onSetup, Modifier.testTag("rec-setup")) { Icon(Icons.Settings, stringResource(R.string.recording_settings)) }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                FilledTonalButton({ cameras = true }, Modifier.testTag("rec-camera"), contentPadding = PaddingValues(horizontal = 16.dp)) { Text(camera.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                DropdownMenu(cameras, { cameras = false }) {
                    home.cameras.forEach { c ->
                        DropdownMenuItem({ Text(c.name, fontWeight = if (c.id == camera.id) FontWeight.Bold else null) }, {
                            cameras = false
                            if (c.id != camera.id) leaveFor { rec.camera = c.id }
                        })
                    }
                }
            }
            IconButton({ go(day.minusDays(1)) }, Modifier.testTag("day-before")) { Icon(Icons.Back, stringResource(R.string.day_before)) }
            FilledTonalButton({ calendar = true }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(dayText.format(day), maxLines = 1) }
            IconButton({ go(day.plusDays(1)) }, Modifier.testTag("day-after"), enabled = day < latest) { Icon(Icons.Next, stringResource(R.string.day_after)) }
        }
    }
    if (calendar) {
        val state = rememberDatePickerState(
            day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate() <= latest
            },
        )
        DatePickerDialog(
            { calendar = false },
            {
                TextButton({
                    calendar = false
                    state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }?.takeIf { it != day }?.let(go)
                }) { Text(stringResource(R.string.open)) }
            },
            dismissButton = { TextButton({ calendar = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state) }
    }
}

/** What moved on this day, the latest first. */
@Composable
private fun Movements(server: Server, home: Home, rec: Recordings, modifier: Modifier, onOpen: (Movement) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val current by remember { derivedStateOf { rec.track?.moveAt(rec.at)?.key } }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(if (rec.track == null) "" else stringResource(R.string.movements, rec.list.size), Modifier.weight(1f).testTag("movement-count"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            FilterChip(!rec.all, { rec.all = false }, { Text(stringResource(R.string.this_camera), maxLines = 1) })
            FilterChip(rec.all, { rec.all = true }, { Text(stringResource(R.string.all_cameras), maxLines = 1) }, Modifier.testTag("rec-all"))
        }
        if (rec.track != null && rec.list.isEmpty()) {
            val why = if (home.cameras.none { it.record }) R.string.nothing_records else if (rec.track!!.clips.isEmpty()) R.string.no_recordings else R.string.no_movement
            Text(stringResource(why), Modifier.padding(8.dp), colors.onSurfaceVariant)
        }
        // The list would otherwise stay at the same movement, with a new one out of sight above it.
        // Read here and not inside the grid, which could then lay it out before the effect below.
        val list = rec.list
        val grid = rememberLazyGridState()
        DisposableEffect(list.firstOrNull()?.key) {
            if (grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0) grid.requestScrollToItem(0)
            onDispose { }
        }
        LazyVerticalGrid(GridCells.Adaptive(240.dp), Modifier.fillMaxSize().padding(top = 8.dp).testTag("movements"), grid, contentPadding = PaddingValues(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, { it.key }) { m ->
                val c = home.cameras.find { it.id == m.camera } ?: return@items
                val on = current == m.key
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (on) colors.secondaryContainer else colors.surfaceContainer).clickable { onOpen(m) }.padding(8.dp).testTag("movement"),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    val picture = recordedPicture(server, m.picture)
                    Box(Modifier.width(104.dp).aspectRatio(c.shownShape).clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainerHighest)) {
                        if (picture != null) Image(picture, null, Modifier.fillMaxSize().cropped(c), contentScale = if (c.fit == "whole") ContentScale.Fit else ContentScale.FillBounds)
                    }
                    Column {
                        Text(timeText(m.at, c.tz), color = if (on) colors.onSecondaryContainer else colors.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text((if (rec.all) c.name + " · " else "") + lengthText(m.end - m.at), color = if (on) colors.onSecondaryContainer else colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
