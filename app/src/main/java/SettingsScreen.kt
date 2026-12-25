package io.github.loque036.mirilla

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

@Composable
private fun Card(content: @Composable () -> Unit) = Surface(Modifier.fillMaxWidth(), RoundedCornerShape(28.dp), MaterialTheme.colorScheme.surfaceContainer) {
    Column(Modifier.padding(20.dp), Arrangement.spacedBy(14.dp)) { content() }
}

@Composable
private fun Line(title: String, note: String? = null, end: @Composable () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    end()
}

@SuppressLint("BatteryLife") // alerts from the user's own doorbell are what the app is for
@Composable
fun SettingsScreen(onServer: () -> Unit, onChanges: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val alerts by app.alerts.collectAsStateWithLifecycle()
    val listening by app.listening.collectAsStateWithLifecycle()
    val server by app.server.collectAsStateWithLifecycle()
    var looked by remember { mutableIntStateOf(0) } // looks at the permissions again
    LifecycleResumeEffect(Unit) {
        looked++
        onPauseOrDispose { }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { looked++ }
    val open = { action: String -> runCatching { context.startActivity(Intent(action, Uri.parse("package:${context.packageName}"))) } }

    val first = @Composable {
        Card {
            Line(stringResource(R.string.alerts), stringResource(R.string.alerts_note)) {
                Switch(alerts, { app.setAlerts(it) }, Modifier.testTag("alerts"))
            }
            if (alerts) {
                Text(stringResource(if (listening) R.string.alerts_on else R.string.alerts_off), Modifier.testTag("listening-$listening"), color = if (listening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                val missing = remember(looked) { missing(context) }
                if (Missing.Notifications in missing) Line(stringResource(R.string.allow_notifications)) {
                    FilledTonalButton({
                        if (Build.VERSION.SDK_INT >= 33 && looked < 3) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }) { Text(stringResource(R.string.allow)) }
                }
                if (Missing.FullScreen in missing && Build.VERSION.SDK_INT >= 34) Line(stringResource(R.string.allow_full)) {
                    FilledTonalButton({ open(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT) }) { Text(stringResource(R.string.allow)) }
                }
                if (Missing.Battery in missing) Line(stringResource(R.string.allow_battery)) {
                    FilledTonalButton({ open(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) }) { Text(stringResource(R.string.allow)) }
                }
            }
        }
    }
    val second = @Composable {
        Card {
            Line(stringResource(R.string.server_settings), stringResource(R.string.server_settings_note)) {
                FilledTonalButton(onServer, Modifier.testTag("server-settings")) { Text(stringResource(R.string.open)) }
            }
        }
        Card {
            Line(stringResource(R.string.logged_in, server?.base?.host.orEmpty())) {
                FilledTonalButton({ app.logout() }, Modifier.testTag("logout")) { Text(stringResource(R.string.log_out)) }
            }
        }
        Card {
            Line(stringResource(R.string.changes), stringResource(R.string.changes_note)) {
                FilledTonalButton(onChanges, Modifier.testTag("changes")) { Text(stringResource(R.string.open)) }
            }
        }
        val home by app.home.collectAsStateWithLifecycle()
        val own = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
        Text(
            stringResource(R.string.versions, own, home?.version.orEmpty().ifEmpty { "–" }), Modifier.padding(horizontal = 20.dp).testTag("versions"),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val gap = Arrangement.spacedBy(14.dp)
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding()) {
        val two = maxWidth >= 720.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(), gap) {
            Text(stringResource(R.string.settings), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            if (two) Row(horizontalArrangement = gap) {
                Column(Modifier.weight(1f), gap) { first() }
                Column(Modifier.weight(1f), gap) { second() }
            } else {
                first()
                second()
            }
        }
    }
}

private enum class Missing { Notifications, FullScreen, Battery }

private fun missing(context: Context): Set<Missing> = buildSet {
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) add(Missing.Notifications)
    if (Build.VERSION.SDK_INT >= 34 && context.getSystemService<NotificationManager>()?.canUseFullScreenIntent() == false) add(Missing.FullScreen)
    if (context.getSystemService<PowerManager>()?.isIgnoringBatteryOptimizations(context.packageName) == false) add(Missing.Battery)
}

/** Mirilla's pages use colours that older ones don't know. */
private const val OLDEST_WEB = 123

/** Mirilla's own pages, for what the app has no screen for. Loaded early, so that they open at once. */
@Stable
class WebPages(private val server: Server, hue: Int?) {
    // The app has its own menu, its own doorbell alert, and the system's colours.
    private val style = "nav, #ring { display: none !important }" +
        if (hue != null) " :root { --h: $hue !important } .hue, p:has(+ .hue) { display: none !important }" else ""

    private var view: WebView? = null
    var ready by mutableStateOf(false)
        private set

    /** The page, which goes on loading if nobody sees it yet. */
    @SuppressLint("SetJavaScriptEnabled") // it is Mirilla's page, and nothing else is opened
    fun open(context: Context, page: String): WebView {
        val url = server.base.newBuilder().fragment(page).build().toString()
        view?.let {
            if (it.url != url) it.loadUrl(url) // only the part after #, so nothing loads again
            return it
        }
        return WebView(context).apply {
            view = this
            // Without this the page is told that the screen has no height.
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowContentAccess = false
            settings.allowFileAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                    request.url.host != server.base.host || request.url.scheme != server.base.scheme || (request.url.port != -1 && request.url.port != server.base.port)

                override fun onPageFinished(view: WebView, url: String) = view.evaluateJavascript(
                    "{ const s = new CSSStyleSheet(); s.replaceSync('$style'); document.adoptedStyleSheets = [s] }",
                ) { ready = true }
            }
            val cookies = CookieManager.getInstance()
            cookies.setCookie(server.base.toString(), "${Server.COOKIE}=${server.token}; Path=/; HttpOnly; SameSite=Lax" + if (server.base.isHttps) "; Secure" else "") {
                if (view === this) loadUrl(url)
            }
        }
    }

    /** Nobody sees it: no work until it is opened again. */
    fun rest() {
        (view?.parent as? ViewGroup)?.removeView(view)
        view?.onPause()
    }

    fun close() {
        rest()
        view?.destroy()
        view = null
        ready = false
    }
}

private val webVersion by lazy { runCatching { WebView.getCurrentWebViewPackage()?.versionName?.substringBefore('.')?.toInt() }.getOrNull() ?: 0 }

/** Has the pages ready before somebody opens one, once the screen itself is there. */
@Composable
fun Prepare(pages: WebPages) {
    val context = LocalContext.current
    LaunchedEffect(pages) {
        delay(400)
        if (webVersion >= OLDEST_WEB) pages.open(context, "settings")
    }
}

@Composable
fun WebScreen(pages: WebPages, page: String, onBack: () -> Unit) {
    BackHandler { onBack() }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        FilledTonalIconButton(onBack, Modifier.padding(start = 12.dp, top = 8.dp)) { Icon(Icons.Back, stringResource(R.string.back)) }
        if (webVersion < OLDEST_WEB) {
            Text(stringResource(R.string.old_web), Modifier.padding(32.dp).testTag("old-web"))
            return
        }
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            // A box of its own, because Mirilla's page is only borrowed.
            AndroidView(
                factory = { context ->
                    FrameLayout(context).apply {
                        val web = pages.open(context, page)
                        (web.parent as? ViewGroup)?.removeView(web)
                        addView(web)
                        web.onResume()
                    }
                },
                modifier = Modifier.fillMaxSize().testTag("web"),
                onRelease = { pages.rest() },
            )
            if (!pages.ready) LoadingIndicator()
        }
    }
}
