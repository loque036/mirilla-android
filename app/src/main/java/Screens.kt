package io.github.loque036.mirilla

import android.content.Context
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun errorText(context: Context, code: String): String = context.getString(
    when (code) {
        "offline" -> R.string.error_offline
        "bad_server" -> R.string.error_bad_server
        "no_mirilla" -> R.string.error_no_mirilla
        "wrong_login" -> R.string.error_wrong_login
        "too_many" -> R.string.error_too_many
        "talk_mic" -> R.string.error_talk_mic
        "talk_login" -> R.string.error_talk_login
        "talk_unreachable" -> R.string.error_talk_unreachable
        "talk_refused" -> R.string.error_talk_refused
        "talk_busy" -> R.string.error_talk_busy
        "talk_ended" -> R.string.error_talk_ended
        else -> R.string.error_server
    },
)

private enum class Tab(val title: Int) { Live(R.string.live), Recordings(R.string.recordings), Settings(R.string.settings) }

@Composable
fun Mirilla() {
    val app = LocalContext.current.app
    val server by app.server.collectAsStateWithLifecycle()
    val ring by app.ring.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when {
            server == null -> LoginScreen()
            else -> Main()
        }
        ring?.let { if (server != null) RingScreen(it) }
    }
}

@Composable
private fun LoginScreen() {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    var address by rememberSaveable { mutableStateOf(app.lastAddress) }
    var name by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val go: () -> Unit = {
        if (!busy) {
            busy = true
            error = ""
            scope.launch {
                try {
                    app.login(address, name, password)
                } catch (e: Refused) {
                    error = errorText(app, e.code)
                }
                busy = false
            }
        }
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), Alignment.Center) {
        Column(Modifier.widthIn(max = 440.dp).verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.welcome), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            val shape = RoundedCornerShape(20.dp)
            OutlinedTextField(
                address, { address = it }, Modifier.fillMaxWidth().testTag("server"), singleLine = true, shape = shape,
                label = { Text(stringResource(R.string.server)) }, supportingText = { Text(stringResource(R.string.server_note)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth().testTag("name"), singleLine = true, shape = shape,
                label = { Text(stringResource(R.string.user_name)) },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth().testTag("password"), singleLine = true, shape = shape,
                label = { Text(stringResource(R.string.password)) }, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }),
            )
            if (error.isNotEmpty()) Text(error, Modifier.testTag("error"), color = MaterialTheme.colorScheme.error)
            Button(go, Modifier.fillMaxWidth().height(56.dp).testTag("login"), enabled = !busy && address.isNotBlank() && name.isNotBlank() && password.isNotEmpty()) {
                if (busy) LoadingIndicator(Modifier.height(36.dp)) else Text(stringResource(R.string.log_in))
            }
        }
    }
}

@Composable
private fun Main() {
    val context = LocalContext.current
    val app = context.app
    val home by app.home.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(Tab.Live) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var web by rememberSaveable { mutableStateOf<String?>(null) } // one of Mirilla's own pages
    var changes by rememberSaveable { mutableStateOf(false) }
    val rec = remember { Recordings() }
    val server by app.server.collectAsStateWithLifecycle()
    val hue = systemHue()
    val pages = remember(server, hue) { server?.let { WebPages(it, hue) } }
    DisposableEffect(pages) { onDispose { pages?.close() } }
    // Kept here, to come back from a camera to the same place.
    var place by rememberSaveable { mutableStateOf("") }
    val grid = rememberLazyGridState()
    val goTo by OpenCamera.wanted.collectAsStateWithLifecycle()
    LaunchedEffect(goTo) {
        goTo?.let {
            open = it.camera
            web = null
            changes = false
        }
    }

    val missed by OpenRecording.wanted.collectAsStateWithLifecycle()
    LaunchedEffect(missed, home == null) {
        val ring = missed ?: return@LaunchedEffect
        val h = home ?: return@LaunchedEffect
        OpenRecording.wanted.value = null
        val camera = h.cameras.find { it.id == ring.camera } ?: return@LaunchedEffect
        web = null
        changes = false
        if (!h.recordings) {
            open = camera.id
            return@LaunchedEffect
        }
        open = null
        rec.show(camera, ring.at, today(camera.tz, h.now))
        tab = Tab.Recordings
    }

    // What the cameras are doing, as long as somebody looks.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var told = false
            while (true) {
                try {
                    app.refresh()
                    told = false
                } catch (e: Refused) {
                    if (!told) launch { snack.showSnackbar(errorText(context, e.code)) }
                    told = true
                }
                delay(5_000)
            }
        }
    }

    // Recordings, so that they are there when somebody opens them.
    val known = home != null
    LaunchedEffect(owner, server, known, tab == Tab.Recordings) {
        if (!known || tab == Tab.Recordings) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            delay(1_500) // the live pictures come first
            while (true) {
                val s = server
                val now = app.home.value
                if (s != null && now?.recordings == true) rec.prepare(s, now, app.clockShift)
                delay(60_000)
            }
        }
    }

    val h = home
    val camera = h?.cameras?.find { it.id == open }
    if (camera != null) {
        CameraScreen(camera, h.cameras, { open = it }, { open = null; OpenCamera.wanted.value = null }, goTo?.takeIf { it.camera == camera.id && it.talk } != null)
        return
    }
    web?.let { page ->
        if (pages != null) WebScreen(pages, page) { web = null }
        return
    }
    if (changes) {
        ChangesScreen { changes = false }
        return
    }
    BackHandler(tab != Tab.Live) { tab = Tab.Live }
    val full = tab == Tab.Recordings && rec.full
    val tabs = Tab.entries.filter { it != Tab.Recordings || h?.recordings != false }
    val icon = { t: Tab -> when (t) { Tab.Live -> Icons.Live; Tab.Recordings -> Icons.Recordings; Tab.Settings -> Icons.Settings } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Scaffold(
            snackbarHost = { SnackbarHost(snack) },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!wide && !full) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    tabs.forEach { t -> NavigationBarItem(t == tab, { tab = t }, { Icon(icon(t), null) }, Modifier.testTag("tab-$t"), label = { Text(stringResource(t.title)) }) }
                }
            },
        ) { inside ->
            Row(Modifier.fillMaxSize().padding(bottom = if (wide || full) 0.dp else inside.calculateBottomPadding())) {
                if (wide && !full) NavigationRail(containerColor = MaterialTheme.colorScheme.background) {
                    Spacer(Modifier.weight(1f))
                    tabs.forEach { t -> NavigationRailItem(t == tab, { tab = t }, { Icon(icon(t), null) }, Modifier.testTag("tab-$t"), label = { Text(stringResource(t.title)) }) }
                    Spacer(Modifier.weight(1f))
                }
                Box(Modifier.weight(1f).fillMaxSize()) {
                    when (tab) {
                        Tab.Live -> LiveScreen(h, wide, grid, place, { place = it }) { open = it }
                        Tab.Recordings -> server?.let { s -> h?.let { RecordingsScreen(s, it, rec, wide) { web = "recordings/settings" } } }
                        Tab.Settings -> {
                            pages?.let { Prepare(it) }
                            SettingsScreen({ web = "settings" }) { changes = true }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveScreen(home: Home?, wide: Boolean, grid: LazyGridState, place: String, onPlace: (String) -> Unit, onOpen: (String) -> Unit) {
    if (home == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingIndicator() }
        return
    }
    val app = LocalContext.current.app
    var perRow by rememberSaveable { mutableStateOf(app.perRow) }
    val cameras = home.cameras.filter { place.isEmpty() || it.placeId == place }
    // As on the web page: if all pictures have one shape it is used, or else each has its own.
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val cells = if (wide || landscape) GridCells.Adaptive(if (perRow == 1) 360.dp else 260.dp) else GridCells.Fixed(perRow)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.live), Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            IconButton({ perRow = 3 - perRow; app.perRow = perRow }, Modifier.testTag("per-row")) {
                Icon(if (perRow == 1) Icons.Live else Icons.One, stringResource(R.string.per_row))
            }
        }
        if (home.places.size > 1) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(place.isEmpty(), { onPlace("") }, { Text(stringResource(R.string.all_places)) }) }
                items(home.places) { p -> FilterChip(place == p.id, { onPlace(p.id) }, { Text(p.name) }) }
            }
        }
        if (cameras.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) { Text(stringResource(R.string.no_cameras), textAlign = TextAlign.Center) }
        }
        LazyVerticalGrid(cells, Modifier.fillMaxSize(), grid, contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(cameras, { it.id }) { c -> CameraCard(c, clock = perRow == 1 || wide) { onOpen(c.id) } }
        }
    }
}

@Composable
private fun CameraCard(c: Camera, clock: Boolean, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) 12.dp else 28.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "corner")
    LivePicture(
        c, high = false,
        Modifier.fillMaxWidth().aspectRatio(c.shownShape).clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
            .clickable(touch, null, onClickLabel = c.name, onClick = onClick).testTag("camera"),
        small = !clock,
    ) {
        if (clock) Clock(c.tz, Modifier.align(Alignment.TopStart))
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000)))).padding(start = 18.dp, end = 14.dp, top = 28.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(c.name, Modifier.weight(1f), Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (c.moving && !clock) {
                val moving = stringResource(R.string.movement)
                Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape).semantics { contentDescription = moving })
            } else if (c.moving) {
                Text(
                    stringResource(R.string.movement),
                    Modifier.background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 3.dp),
                    MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}
