package io.github.loque036.mirilla

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import android.view.TextureView
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A camera another part of the app wants to be shown. */
data class OpenCamera(val camera: String, val talk: Boolean) {
    companion object {
        val wanted = MutableStateFlow<OpenCamera?>(null)
    }
}

/** A ring that nobody reacted to, whose recording is wanted. */
object OpenRecording {
    val wanted = MutableStateFlow<Ring?>(null)
}

/** Talking through one doorbell, with asking for the microphone. */
@Stable
class Talking(private val context: Context, private val camera: String) {
    var state by mutableStateOf(Talk.State.Off)
        private set
    private var talk: Talk? = null
    var ask: () -> Unit = {}

    fun toggle() = if (state == Talk.State.Off) start() else stop()

    fun start() {
        if (state != Talk.State.Off) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return ask()
        val server = context.app.server.value ?: return
        talk = Talk(server, camera) { s, error ->
            state = s
            if (error != null) Toast.makeText(context, errorText(context, error), Toast.LENGTH_LONG).show()
        }
    }

    fun stop() {
        talk?.stop()
        talk = null
    }
}

@Composable
fun rememberTalking(camera: String): Talking {
    val context = LocalContext.current
    val talking = remember(camera) { Talking(context, camera) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { given ->
        if (given) talking.start() else Toast.makeText(context, errorText(context, "talk_mic"), Toast.LENGTH_LONG).show()
    }
    talking.ask = { permission.launch(Manifest.permission.RECORD_AUDIO) }
    LifecycleStartEffect(talking) { onStopOrDispose { talking.stop() } }
    return talking
}

@Composable
private fun TalkButton(talking: Talking) {
    val on = talking.state != Talk.State.Off
    FilledIconButton(
        talking::toggle, Modifier.size(56.dp).testTag("talk-${talking.state}"),
        colors = if (on) IconButtonDefaults.filledIconButtonColors(Color(0xFFBA1A1A), Color.White) else IconButtonDefaults.filledIconButtonColors(),
    ) { Icon(Icons.Mic, stringResource(talkText(talking.state))) }
}

private fun talkText(state: Talk.State) = when (state) {
    Talk.State.Off -> R.string.talk
    Talk.State.Connecting -> R.string.talk_wait
    Talk.State.On -> R.string.talk_stop
}

@Composable
fun KeepScreenOn() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

@Composable
fun CameraScreen(camera: Camera, all: List<Camera>, onOpen: (String) -> Unit, onBack: () -> Unit, talkNow: Boolean) {
    val context = LocalContext.current
    var full by rememberSaveable { mutableStateOf(false) }
    var high by rememberSaveable { mutableStateOf(true) }
    var sound by rememberSaveable { mutableStateOf(false) }
    var controls by remember { mutableStateOf(true) }
    var view by remember { mutableStateOf<TextureView?>(null) }
    val talking = rememberTalking(camera.id)
    LaunchedEffect(talkNow, camera.id) {
        if (talkNow) {
            OpenCamera.wanted.value = OpenCamera(camera.id, false) // only once
            talking.start()
        }
    }
    LaunchedEffect(talking.state) { if (talking.state == Talk.State.On) sound = true } // to hear the answer
    BackHandler { if (full) full = false else onBack() }
    KeepScreenOn()

    val window = LocalActivity.current?.window
    DisposableEffect(full, window) {
        if (window == null) return@DisposableEffect onDispose { }
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (full) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }

    // Moves between the page and full screen without connecting again.
    val c by rememberUpdatedState(camera)
    val picture = remember {
        movableContentOf { modifier: Modifier ->
            LivePicture(c, high, modifier, sound = sound, whole = c.fit == "whole", onView = { view = it }) {
                Clock(c.tz, Modifier.align(Alignment.TopStart))
            }
        }
    }
    val shape = if (camera.fit == "whole") camera.ownShape else camera.shownShape
    val buttons = @Composable {
        if (camera.talk) TalkButton(talking)
        IconButton({ sound = !sound }, enabled = camera.info.audio.isNotEmpty()) { Icon(if (sound) Icons.Sound else Icons.Mute, stringResource(if (sound) R.string.sound_on else R.string.sound_off)) }
        IconButton({ view?.let { save(context, it, camera, shape) } }, Modifier.testTag("photo")) { Icon(Icons.Photo, stringResource(R.string.save_picture)) }
        IconButton({ full = !full; controls = true }, Modifier.testTag("full")) { Icon(if (full) Icons.Leave else Icons.Full, stringResource(if (full) R.string.leave_full else R.string.full_screen)) }
    }

    if (full) {
        LaunchedEffect(controls) {
            if (controls) {
                delay(4_000)
                controls = false
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, null) { controls = !controls }, Alignment.Center) {
            picture(Modifier.aspectRatio(shape))
            if (controls) Surface(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp), RoundedCornerShape(36.dp), MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { buttons() }
            }
        }
        return
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            FilledTonalIconButton(onBack, Modifier.testTag("back")) { Icon(Icons.Back, stringResource(R.string.back)) }
            Text(camera.name, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.weight(1f, fill = false).fillMaxWidth(), Alignment.Center) { picture(Modifier.aspectRatio(shape).clip(RoundedCornerShape(28.dp))) }
        Surface(Modifier.fillMaxWidth(), RoundedCornerShape(36.dp), MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.padding(8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                buttons()
                Spacer(Modifier.weight(1f))
                val at = all.indexOfFirst { it.id == camera.id }
                IconButton({ onOpen(all[(at + all.size - 1) % all.size].id) }) { Icon(Icons.Back, stringResource(R.string.previous)) }
                IconButton({ onOpen(all[(at + 1) % all.size].id) }, Modifier.testTag("next")) { Icon(Icons.Next, stringResource(R.string.next)) }
            }
        }
        if (camera.hasSub) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            SegmentedButton(high, { high = true }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.full_quality)) }
            SegmentedButton(!high, { high = false }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.data_saver)) }
        }
    }
}

private fun save(context: Context, view: TextureView, camera: Camera, shape: Float) {
    val height = if (camera.info.height > 0) camera.info.height else view.height
    if (height <= 0 || !view.isAvailable) return
    val picture = view.getBitmap((height * shape).toInt(), height) ?: return
    val time = clockText(System.currentTimeMillis() + context.app.clockShift, camera.tz).replace('/', '-').replace(':', '-')
    val about = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "${camera.name} $time.jpg")
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Mirilla")
    }
    val app = context.app
    app.scope.launch {
        val saved = withContext(Dispatchers.IO) {
            runCatching {
                val uri = app.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, about)!!
                app.contentResolver.openOutputStream(uri)!!.use { picture.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            }.getOrDefault(false)
        }
        Toast.makeText(app, if (saved) R.string.picture_saved else R.string.error_server, Toast.LENGTH_SHORT).show()
    }
}

/** Somebody is at the door. Covers everything else, also the lock screen. */
@Composable
fun RingScreen(ring: Ring) {
    val app = LocalContext.current.app
    val home by app.home.collectAsStateWithLifecycle()
    val camera = home?.cameras?.find { it.id == ring.camera }
    val talking = rememberTalking(ring.camera)
    val close = { app.seen() }
    BackHandler { close() }
    KeepScreenOn()
    LaunchedEffect(ring) {
        if (home == null) runCatching { app.refresh() }
    }
    DisposableEffect(app) { onDispose { app.talking = false } }
    LaunchedEffect(talking.state) {
        app.talking = talking.state != Talk.State.Off
        if (!app.talking) return@LaunchedEffect
        RingSound.stop()
        NotificationManagerCompat.from(app).cancel(RingService.RING_ID) // it rings too
    }
    Surface(Modifier.fillMaxSize().testTag("ring"), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            Text(stringResource(R.string.ring_title), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Text(ring.name, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                if (camera != null) LivePicture(camera, true, Modifier.aspectRatio(camera.shownShape).clip(RoundedCornerShape(28.dp)), sound = talking.state != Talk.State.Off)
            }
            if (camera?.talk == true) {
                val on = talking.state != Talk.State.Off
                Button(
                    talking::toggle, Modifier.fillMaxWidth().testTag("ring-talk-${talking.state}"), contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.LargeContainerHeight),
                    colors = if (on) ButtonDefaults.buttonColors(Color(0xFFBA1A1A), Color.White) else ButtonDefaults.buttonColors(),
                ) {
                    Icon(Icons.Mic, null)
                    Text(stringResource(talkText(talking.state)), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleLarge)
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                FilledTonalButton({ close() }, Modifier.weight(1f).testTag("ring-close")) { Text(stringResource(R.string.close)) }
                if (camera != null) FilledTonalButton({ OpenCamera.wanted.value = OpenCamera(camera.id, false); close() }, Modifier.weight(1f)) { Text(stringResource(R.string.look)) }
            }
        }
    }
}
