package io.github.loque036.mirilla

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.put
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.CoroutineContext

/** Asks what to save of a recording, and saves it on this device. */
@Composable
fun SaveDialog(server: Server, camera: Camera, rec: Recordings, clip: Clip, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val scope = rememberCoroutineScope() // closing the dialog stops the work
    val move = remember { if (clip.always) rec.track?.moveAt(rec.at) else null }
    val part = remember { move?.let { rec.track!!.before(it) to it.end + 3_000 } }
    var whole by remember { mutableStateOf(part == null) }
    var clock by remember { mutableStateOf(true) }
    var step by remember { mutableIntStateOf(0) } // the text that tells what is going on
    var done by remember { mutableFloatStateOf(0f) }
    var error by remember { mutableStateOf("") }
    val (from, to) = if (whole) clip.start to clip.end else part!!
    val busy = step != 0
    val go: () -> Unit = {
        error = ""
        step = R.string.making
        done = 0f
        scope.launch {
            var export = ""
            try {
                val path = if (whole && !clock) "${clip.path}/download" else {
                    val asked = buildJsonObject {
                        put("camera", camera.id)
                        put("clock", if (clock) "left" else "off")
                        put("from", from)
                        put("to", to)
                    }
                    export = server.post("exports", asked)["id"]!!.jsonPrimitive.content
                    while (true) {
                        val d = json.decodeFromString<JsonObject>(server.get("exports/$export"))
                        done = d["done"]!!.jsonPrimitive.float
                        if (d["ready"]!!.jsonPrimitive.boolean) break
                        delay(700)
                    }
                    "exports/$export/file"
                }
                step = R.string.saving_video
                done = 0f
                download(app, server, path, "${camera.name} $from.mp4") { done = it }
                Toast.makeText(app, R.string.video_saved, Toast.LENGTH_LONG).show()
                onClose()
            } catch (e: Refused) {
                error = errorText(app, e.code)
                step = 0
            } finally {
                if (export.isNotEmpty()) app.scope.launch { runCatching { server.delete("exports/$export") } }
            }
        }
    }
    AlertDialog(
        { if (!busy) onClose() },
        { Button(go, Modifier.testTag("save-go"), enabled = !busy) { Text(stringResource(R.string.download)) } },
        Modifier.testTag("save-dialog"),
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.download)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("${camera.name}\n${timeText(from, camera.tz)} – ${timeText(to, camera.tz)} (${lengthText(to - from)})")
                if (part != null) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(!whole, { whole = false }, SegmentedButtonDefaults.itemShape(0, 2), enabled = !busy) { Text(stringResource(R.string.this_movement)) }
                    SegmentedButton(whole, { whole = true }, SegmentedButtonDefaults.itemShape(1, 2), enabled = !busy) { Text(stringResource(R.string.whole_file)) }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.with_clock), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.with_clock_note), style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(clock, { clock = it }, enabled = !busy)
                }
                if (busy) {
                    Text(stringResource(step, (done * 100).toInt()))
                    LinearWavyProgressIndicator({ done }, Modifier.fillMaxWidth())
                }
                if (error.isNotEmpty()) Text(error, Modifier.testTag("save-error"), color = MaterialTheme.colorScheme.error)
            }
        },
    )
}

/** Puts a video among the others on this device. Nothing stays of one that was not finished. */
private suspend fun download(context: Context, server: Server, path: String, otherwise: String, onDone: (Float) -> Unit) {
    val work = currentCoroutineContext()
    server.file(path) { r -> store(context, r, otherwise, work, onDone) }
}

private fun store(context: Context, r: Response, otherwise: String, work: CoroutineContext, onDone: (Float) -> Unit) {
    val name = Regex("filename=\"?([^\";]+)").find(r.header("Content-Disposition").orEmpty())?.groupValues?.get(1)?.trim() ?: otherwise
    val all = r.body.contentLength()
    val about = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, name)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Mirilla")
        put(MediaStore.Video.Media.IS_PENDING, 1)
    }
    val files = context.contentResolver
    val uri = files.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, about) ?: throw IOException("no place for it")
    try {
        files.openOutputStream(uri)!!.use { out ->
            val part = ByteArray(1 shl 16)
            var n = 0L
            val from = r.body.byteStream()
            while (true) {
                work.ensureActive()
                val k = from.read(part)
                if (k < 0) break
                out.write(part, 0, k)
                n += k
                if (all > 0) onDone(n.toFloat() / all)
            }
        }
        files.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
    } catch (e: Throwable) {
        files.delete(uri, null, null)
        throw e
    }
}
