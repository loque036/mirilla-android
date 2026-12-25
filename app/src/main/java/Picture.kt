package io.github.loque036.mirilla

import android.content.Context
import android.os.SystemClock
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private val waiting = MutableStateFlow(LivePlayer.State.Waiting)
private val never = MutableStateFlow(false)

/** The last picture of each camera, shown until the live one is there. */
object Stills {
    private class Still(val picture: ImageBitmap, val at: Long)

    private val all = HashMap<String, Still>()

    fun keep(camera: String, view: TextureView) {
        if (!view.isAvailable || view.width == 0 || view.height == 0) return
        val width = minOf(480, view.width)
        val picture = view.getBitmap(width, maxOf(1, width * view.height / view.width)) ?: return
        all[camera] = Still(picture.asImageBitmap(), SystemClock.elapsedRealtime())
    }

    fun of(camera: String): ImageBitmap? = all[camera]?.takeIf { SystemClock.elapsedRealtime() - it.at < 5 * 60_000 }?.picture

    fun forget() = all.clear()
}

/** Tells just before its picture is lost. */
private class LiveView(context: Context) : TextureView(context) {
    var onLeave: () -> Unit = {}

    override fun onDetachedFromWindow() {
        onLeave()
        super.onDetachedFromWindow()
    }
}

/** Live video. [whole] shows it in its own shape, without filling the box. */
@Composable
fun LivePicture(
    camera: Camera,
    high: Boolean,
    modifier: Modifier = Modifier,
    sound: Boolean = false,
    whole: Boolean = false,
    small: Boolean = false,
    onView: (TextureView) -> Unit = {},
    over: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val server by context.app.server.collectAsStateWithLifecycle()
    var live by remember { mutableStateOf<LivePlayer?>(null) }
    val view = remember { LiveView(context) }
    val heard by rememberUpdatedState(sound)
    LifecycleStartEffect(server, camera.id, camera.hasSub, high) {
        val p = server?.let { LivePlayer.of(context, it, camera, high) }
        val keep = { if (p?.drawn?.value == true) Stills.keep(camera.id, view) }
        view.onLeave = keep
        p?.show(view)
        p?.sound = heard
        live = p
        onStopOrDispose {
            keep()
            live = null
            p?.leave()
        }
    }
    LaunchedEffect(live, sound) { live?.sound = sound }
    val state by (live?.state ?: waiting).collectAsStateWithLifecycle()
    val drawn by (live?.drawn ?: never).collectAsStateWithLifecycle()

    Box(modifier.clipToBounds().background(Color.Black), Alignment.Center) {
        val size = if (whole || camera.fit == "whole") Modifier.aspectRatio(camera.ownShape) else Modifier.fillMaxSize()
        val placed = size.cropped(camera, whole)
        AndroidView({ view.also(onView) }, placed.testTag("picture-$state"))
        val still = if (drawn || state == LivePlayer.State.Unsupported) null else Stills.of(camera.id)
        if (still != null) Image(still, null, placed, contentScale = ContentScale.FillBounds, alpha = if (state == LivePlayer.State.Playing) 1f else .6f)
        val problem = when {
            state == LivePlayer.State.Playing -> null
            state == LivePlayer.State.Unsupported -> R.string.unsupported
            state == LivePlayer.State.Full -> if (small) R.string.tap_to_watch else R.string.too_many
            !camera.online -> R.string.offline_camera
            else -> null
        }
        if (problem != null) {
            // On a small picture the name needs the lower half.
            Text(
                stringResource(problem), if (small) Modifier.align(Alignment.TopCenter).padding(10.dp) else Modifier.padding(24.dp), Color.White, textAlign = TextAlign.Center,
                style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge,
            )
        } else if (state != LivePlayer.State.Playing) {
            LoadingIndicator(color = Color.White)
        }
        over()
    }
}

/** Cuts off what doesn't fit, for a camera that is set to that. */
fun Modifier.cropped(camera: Camera, whole: Boolean = false) = graphicsLayer {
    val own = camera.ownShape
    val shown = camera.shownShape
    if (!whole && camera.fit == "crop") {
        if (own > shown) scaleX = own / shown else scaleY = shown / own
    }
}

/** Whether two shapes are so close that nobody sees the difference. */
fun alike(a: Float, b: Float) = abs(a / b - 1) < .03f

private val clock = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")

fun clockText(at: Long, tz: String): String =
    clock.format(Instant.ofEpochMilli(at).atZone(runCatching { ZoneId.of(tz) }.getOrDefault(ZoneId.of("UTC"))))

@Composable
fun Clock(tz: String, modifier: Modifier = Modifier) {
    val app = LocalContext.current.app
    var at by remember { mutableLongStateOf(System.currentTimeMillis() + app.clockShift) }
    LaunchedEffect(Unit) {
        while (true) {
            at = System.currentTimeMillis() + app.clockShift
            delay(1000 - at % 1000)
        }
    }
    Text(
        clockText(at, tz),
        modifier.padding(12.dp).background(Color(0xB3000000), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
        Color.White,
        style = MaterialTheme.typography.labelMedium,
    )
}
