package io.github.loque036.mirilla

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What the whole app shares: the login, the cameras, and who is at the door. */
class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val saved by lazy { getSharedPreferences("mirilla", Context.MODE_PRIVATE) }

    val server = MutableStateFlow<Server?>(null)
    val home = MutableStateFlow<Home?>(null)
    val ring = MutableStateFlow<Ring?>(null)
    val alerts = MutableStateFlow(true)
    private var ending: Job? = null

    /** How long somebody has to react to a ring. */
    var patience = 60_000L

    /** Whether somebody talks to the one who rang, and whether they did. */
    var talking = false
        set(on) {
            field = on
            if (on) answered = true
        }
    private var answered = false

    /** Whether alerts have a connection right now. */
    val listening = MutableStateFlow(false)

    /** How many cameras a phone shows next to each other. */
    var perRow: Int
        get() = saved.getInt("perRow", 1)
        set(n) = saved.edit { putInt("perRow", n) }

    /** Server time minus this device's time. */
    var clockShift = 0L
        private set
    var lastAddress = ""
        private set

    /** Somebody rang. If nobody reacts, a notification stays that tells so. */
    fun rang(r: Ring) {
        if (ring.value != r) answered = false
        ring.value = r
        ending?.cancel()
        ending = scope.launch {
            delay(patience)
            while (talking) delay(1_000)
            ending = null
            ring.value = null
            if (!answered) RingService.missed(this@App, r)
        }
    }

    /** Somebody saw the ring. */
    fun seen() {
        ending?.cancel()
        ending = null
        ring.value = null
    }

    override fun onCreate() {
        super.onCreate()
        lastAddress = saved.getString("server", "").orEmpty()
        val token = saved.getString("token", "").orEmpty()
        alerts.value = saved.getBoolean("alerts", true)
        server.value = lastAddress.toHttpUrlOrNull()?.takeIf { token.isNotEmpty() }?.let { Server(it, token) }
        RingService.prepare(this)
    }

    suspend fun login(address: String, name: String, password: String) {
        val s = Server.login(address, name, password)
        saved.edit { putString("server", s.base.toString()).putString("token", s.token) }
        lastAddress = s.base.toString()
        // This ends the login screen, and with it what it still does: nothing may wait after it.
        server.value = s
        RingService.sync(this)
    }

    /** Forgets the login. [tell] also ends it in Mirilla. */
    fun logout(tell: Boolean = true) {
        val old = server.value
        saved.edit { remove("token") }
        server.value = null
        home.value = null
        seen()
        LivePlayer.forget()
        Stills.forget()
        Pictures.forget()
        RingService.sync(this)
        if (tell && old != null) scope.launch { runCatching { old.logout() } }
    }

    suspend fun refresh() {
        val s = server.value ?: return
        try {
            val h = s.home()
            if (server.value !== s) return
            clockShift = h.now - System.currentTimeMillis()
            home.value = h
        } catch (e: Refused) {
            if (e.code == "login_needed" && server.value === s) logout(tell = false) else throw e
        }
    }

    fun setAlerts(on: Boolean) {
        saved.edit { putBoolean("alerts", on) }
        alerts.value = on
        RingService.sync(this)
    }
}

val Context.app get() = applicationContext as App
