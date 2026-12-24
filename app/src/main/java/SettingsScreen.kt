package io.github.loque036.mirilla

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
fun SettingsScreen(onServer: () -> Unit) {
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

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).wrapContentWidth(Alignment.Start).widthIn(max = 720.dp).padding(16.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        Text(stringResource(R.string.settings), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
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
        val home by app.home.collectAsStateWithLifecycle()
        val own = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
        Text(
            stringResource(R.string.versions, own, home?.version.orEmpty().ifEmpty { "–" }), Modifier.padding(horizontal = 20.dp).testTag("versions"),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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

/** One of Mirilla's own pages, for what the app has no screen for. */
@SuppressLint("SetJavaScriptEnabled") // it is Mirilla's page, and nothing else is opened
@Composable
fun WebScreen(page: String, onBack: (() -> Unit)?) {
    val server by LocalContext.current.app.server.collectAsStateWithLifecycle()
    val s = server ?: return
    if (onBack != null) BackHandler { onBack() }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        if (onBack != null) FilledTonalIconButton(onBack, Modifier.padding(start = 12.dp, top = 8.dp)) { Icon(Icons.Back, stringResource(R.string.back)) }
        val version = remember { runCatching { WebView.getCurrentWebViewPackage()?.versionName?.substringBefore('.')?.toInt() }.getOrNull() ?: 0 }
        if (version < OLDEST_WEB) {
            Text(stringResource(R.string.old_web), Modifier.padding(32.dp).testTag("old-web"))
            return
        }
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    // Without this the page is told that the screen has no height.
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.allowContentAccess = false
                    settings.allowFileAccess = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                            request.url.host != s.base.host || request.url.scheme != s.base.scheme || (request.url.port != -1 && request.url.port != s.base.port)

                        // The app has its own menu and its own doorbell alert.
                        override fun onPageFinished(view: WebView, url: String) = view.evaluateJavascript(
                            "{ const s = new CSSStyleSheet(); s.replaceSync('nav, #ring { display: none !important }'); document.adoptedStyleSheets = [s] }", null,
                        )
                    }
                    val cookies = CookieManager.getInstance()
                    cookies.setCookie(s.base.toString(), "${Server.COOKIE}=${s.token}; Path=/; HttpOnly; SameSite=Lax" + if (s.base.isHttps) "; Secure" else "") {
                        loadUrl(s.base.newBuilder().fragment(page).build().toString())
                    }
                }
            },
            modifier = Modifier.fillMaxSize().testTag("web"),
            onRelease = { it.destroy() },
        )
    }
}
