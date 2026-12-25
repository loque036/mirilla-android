package io.github.loque036.mirilla

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import java.io.IOException
import java.time.ZoneId

/** Stays connected to Mirilla and tells when somebody rings, also with the app closed. */
class RingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val network = Channel<Unit>(Channel.CONFLATED) // it changed: try again now
    private var call: Call? = null

    private val watcher = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: Network) {
            // The old connection may hang for a long time after a change.
            call?.cancel()
            network.trySend(Unit)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ServiceCompat.startForeground(this, QUIET_ID, quiet(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE.takeIf { android.os.Build.VERSION.SDK_INT >= 34 } ?: 0)
        getSystemService<ConnectivityManager>()?.registerDefaultNetworkCallback(watcher)
        scope.launch { app.ring.collect { if (it == null) { letGo(); if (awake?.isHeld == true) awake?.release() } } }
        scope.launch { app.server.collectLatest { if (it != null) listen(it) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == SEEN) app.seen() // the notification was swiped away
        return START_STICKY
    }

    /** Keeps the screen dark, and deaf to touches, while something covers it, as in a pocket. */
    private val pocket by lazy {
        getSystemService<PowerManager>()?.takeIf { it.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) }
            ?.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "mirilla:pocket")?.apply { setReferenceCounted(false) }
    }

    private val awake by lazy {
        getSystemService<PowerManager>()?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mirilla:ring")?.apply { setReferenceCounted(false) }
    }

    // Not lit up in the pocket at the end, either.
    private fun letGo() {
        if (pocket?.isHeld == true) pocket?.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
    }

    override fun onDestroy() {
        getSystemService<ConnectivityManager>()?.unregisterNetworkCallback(watcher)
        call?.cancel()
        letGo()
        if (awake?.isHeld == true) awake?.release()
        scope.cancel()
        app.listening.value = false
        super.onDestroy()
    }

    private suspend fun listen(server: Server) {
        var wait = 2_000L
        while (currentCoroutineContext().isActive) {
            val since = System.currentTimeMillis()
            val refused = try {
                runInterruptible(Dispatchers.IO) { read(server) }
            } catch (_: IOException) {
                false
            } finally {
                app.listening.value = false
            }
            if (refused) return app.logout(tell = false)
            if (System.currentTimeMillis() - since > 60_000) wait = 2_000
            withTimeoutOrNull(wait) { network.receive() }
            wait = minOf(wait * 2, 60_000)
        }
    }

    /** Reads until the connection ends. True when the login no longer works. */
    private fun read(server: Server): Boolean {
        val c = Server.patient.newCall(server.request("events").build())
        call = c
        c.execute().use { r ->
            if (r.code == 401) return true
            if (!r.isSuccessful) return false
            app.listening.value = true
            val lines = r.body.source()
            while (true) {
                val line = lines.readUtf8Line() ?: return false
                parseRing(line)?.let { ring -> scope.launch { rang(ring) } }
            }
        }
    }

    private fun rang(ring: Ring) {
        if (app.ring.value?.at == ring.at || ring.at <= lastRing) return // told again after connecting again
        lastRing = ring.at
        // Awake until it is clear whether somebody reacts.
        awake?.acquire(app.patience + 5_000)
        app.rang(ring)
        if (MainActivity.visible) return RingSound.play(this)
        // Only for a phone that slept: somebody who uses it may cover the sensor.
        if (getSystemService<PowerManager>()?.isInteractive == false) pocket?.acquire(12 * 60_000)
        show(ring)
    }

    @SuppressLint("MissingPermission") // see mayNotify
    private fun show(ring: Ring) {
        if (!mayNotify(this)) return
        val open = MainActivity.ringIntent(this, ring)
        val n = NotificationCompat.Builder(this, RINGS)
            .setSmallIcon(R.drawable.ic_bell)
            .setContentTitle(getString(R.string.ring_title))
            .setContentText(ring.name)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(ring.at)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .setDeleteIntent(PendingIntent.getService(this, 2, Intent(this, RingService::class.java).setAction(SEEN), PendingIntent.FLAG_IMMUTABLE))
            .setTimeoutAfter(10 * 60_000)
            .build()
        NotificationManagerCompat.from(this).notify(RING_ID, n)
    }

    private fun quiet(): Notification = NotificationCompat.Builder(this, QUIET)
        .setSmallIcon(R.drawable.ic_bell)
        .setContentTitle(getString(R.string.waiting_title))
        .setPriority(NotificationCompat.PRIORITY_MIN)
        .setGroup(QUIET)
        .setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .build()

    companion object {
        const val RINGS = "rings"
        private const val QUIET = "waiting"
        private const val QUIET_ID = 1
        const val RING_ID = 2
        private const val MISSED = "missed"
        private const val MISSED_ID = 3
        private const val SEEN = "seen"

        private fun mayNotify(context: Context) = android.os.Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        /** Stays until somebody looks at it. The time is this device's own. */
        @SuppressLint("MissingPermission") // see mayNotify
        fun missed(app: App, ring: Ring) {
            NotificationManagerCompat.from(app).cancel(RING_ID)
            if (!mayNotify(app)) return
            val at = ring.at - app.clockShift
            val n = NotificationCompat.Builder(app, MISSED)
                .setSmallIcon(R.drawable.ic_bell)
                .setContentTitle(app.getString(R.string.missed_title))
                .setContentText("${ring.name} · ${shortTime(at, ZoneId.systemDefault().id)}")
                .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
                .setGroup("${ring.camera}/${ring.at}") // or Android puts it together with the quiet one
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setWhen(at)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setContentIntent(MainActivity.missedIntent(app, ring))
                .build()
            NotificationManagerCompat.from(app).notify("${ring.camera}/${ring.at}", MISSED_ID, n)
        }

        @Volatile private var lastRing = 0L

        fun parseRing(line: String): Ring? {
            if (!line.startsWith("data: ")) return null
            return runCatching { json.decodeFromString<Ring>(line.removePrefix("data: ")) }.getOrNull()?.takeIf { it.type == "ring" }
        }

        fun prepare(context: Context) {
            val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            context.getSystemService<NotificationManager>()?.createNotificationChannels(
                listOf(
                    NotificationChannel(RINGS, context.getString(R.string.channel_rings), NotificationManager.IMPORTANCE_HIGH).apply {
                        setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), sound)
                        enableVibration(true)
                        vibrationPattern = longArrayOf(0, 500, 300, 500, 300, 500)
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    },
                    NotificationChannel(MISSED, context.getString(R.string.channel_missed), NotificationManager.IMPORTANCE_LOW).apply { lockscreenVisibility = Notification.VISIBILITY_PUBLIC },
                    NotificationChannel(QUIET, context.getString(R.string.channel_waiting), NotificationManager.IMPORTANCE_MIN),
                ),
            )
        }

        /** Runs the service exactly when somebody is logged in and wants alerts. */
        fun sync(context: Context) {
            val intent = Intent(context, RingService::class.java)
            if (context.app.server.value != null && context.app.alerts.value) {
                // Refused when the app isn't open; it is tried again when it is.
                runCatching { ContextCompat.startForegroundService(context, intent) }
            } else {
                context.stopService(intent)
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = RingService.sync(context)
}
