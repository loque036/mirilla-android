package io.github.loque036.mirilla

import android.content.Context
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper

/** Rings while the app is open; otherwise the notification does. */
object RingSound {
    private val main = Handler(Looper.getMainLooper())
    private var playing: Ringtone? = null

    fun play(context: Context) {
        stop()
        playing = RingtoneManager.getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))?.also { it.play() }
        main.postDelayed(::stop, 12_000)
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        playing?.stop()
        playing = null
    }
}
