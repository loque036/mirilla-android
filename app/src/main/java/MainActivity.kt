package io.github.loque036.mirilla

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        if (state == null) take(intent)
        // Over the lock screen only while somebody is ringing.
        lifecycleScope.launch {
            app.ring.collect {
                setShowWhenLocked(it != null)
                setTurnScreenOn(it != null)
                if (it == null) {
                    RingSound.stop()
                    NotificationManagerCompat.from(this@MainActivity).cancel(RingService.RING_ID)
                }
            }
        }
        setContent { MirillaTheme { Mirilla() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    override fun onStart() {
        super.onStart()
        RingService.sync(this)
    }

    override fun onResume() {
        super.onResume()
        visible = true
    }

    // Not in onStop, which can come many seconds after the app went away.
    override fun onPause() {
        visible = false
        super.onPause()
    }

    private fun take(intent: Intent) {
        intent.getStringExtra(MISSED)?.let { text ->
            OpenRecording.wanted.value = runCatching { json.decodeFromString<Ring>(text) }.getOrNull()
            return
        }
        val text = intent.getStringExtra(RING) ?: return
        val ring = runCatching { json.decodeFromString<Ring>(text) }.getOrNull() ?: return
        if (System.currentTimeMillis() + app.clockShift - ring.at < 10 * 60_000) app.rang(ring)
    }

    companion object {
        private const val RING = "ring"
        private const val MISSED = "missed"

        @Volatile var visible = false
            private set

        /** Shows who it was. */
        fun missedIntent(context: Context, ring: Ring): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .putExtra(MISSED, json.encodeToString(Ring.serializer(), ring))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(context, ring.at.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        fun ringIntent(context: Context, ring: Ring): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .putExtra(RING, json.encodeToString(Ring.serializer(), ring))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(context, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
}
