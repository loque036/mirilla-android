package io.github.loque036.mirilla

import android.view.TextureView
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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

/** Live video. [whole] shows it in its own shape, without filling the box. */
@Composable
fun LivePicture(
    camera: Camera,
    high: Boolean,
    modifier: Modifier = Modifier,
    sound: Boolean = false,
    whole: Boolean = false,
    onView: (TextureView) -> Unit = {},
    over: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val server by context.app.server.collectAsStateWithLifecycle()
    var live by remember { mutableStateOf<LivePlayer?>(null) }
    LifecycleStartEffect(server, camera.id, camera.hasSub, high) {
        val p = server?.let { LivePlayer(context, it, camera, high) }
        live = p
        onStopOrDispose {
            live = null
            p?.release()
        }
    }
    LaunchedEffect(live, sound) { live?.sound = sound }
    val state by (live?.state ?: waiting).collectAsStateWithLifecycle()

    Box(modifier.clipToBounds().background(Color.Black).testTag("picture-$state"), Alignment.Center) {
        val own = camera.ownShape
        val shown = camera.shownShape
        val size = if (whole || camera.fit == "whole") Modifier.aspectRatio(own) else Modifier.fillMaxSize()
        AndroidView(
            factory = { TextureView(it).also(onView) },
            modifier = size.graphicsLayer {
                if (!whole && camera.fit == "crop") {
                    if (own > shown) scaleX = own / shown else scaleY = shown / own
                }
            },
            update = { view -> live?.player?.setVideoTextureView(view) },
        )
        val problem = when {
            state == LivePlayer.State.Playing -> null
            state == LivePlayer.State.Unsupported -> R.string.unsupported
            !camera.online -> R.string.offline_camera
            else -> null
        }
        if (problem != null) {
            Text(stringResource(problem), Modifier.padding(24.dp), Color.White, textAlign = TextAlign.Center)
        } else if (state != LivePlayer.State.Playing) {
            LoadingIndicator(color = Color.White)
        }
        over()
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
