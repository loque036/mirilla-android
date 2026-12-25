package io.github.loque036.mirilla

import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/** Uses the real app with a real Mirilla. test/device.sh starts what this needs. */
@RunWith(AndroidJUnit4::class)
class AppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val test = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(test)
    private val doorbell = InstrumentationRegistry.getArguments().getString("doorbell")!!

    private fun tagged(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true)
    private fun wait(tag: String, n: Int = 1, seconds: Int = 40) = try {
        rule.waitUntil(seconds * 1000L) { rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size >= n }
    } catch (e: Throwable) {
        Log.e("TestRunner", "the first problem", e) // a crash while closing the app would hide it
        shot("problem")
        throw AssertionError("never saw $n of $tag", e)
    }

    private fun waitFor(what: String, seconds: Int = 30, there: () -> Boolean) = try {
        rule.waitUntil(seconds * 1000L, there)
    } catch (e: Throwable) {
        Log.e("TestRunner", "the first problem", e) // a crash while closing the app would hide it
        shot("problem")
        throw AssertionError("never saw $what", e)
    }

    private fun shot(name: String) {
        device.executeShellCommand("screencap -p /data/local/tmp/shots/$name.png")
    }

    /** Waits while the app keeps drawing, which a plain sleep would stop. */
    private fun pause(ms: Long) {
        val end = SystemClock.uptimeMillis() + ms
        rule.waitUntil(ms + 20_000) { SystemClock.uptimeMillis() >= end }
    }

    /** The slow emulator's own home screen sometimes stops responding, and says so over everything. */
    private fun closeOthersMessage(): Boolean {
        val message = device.findObject(By.textContains("isn't responding"))?.text ?: return false
        assertTrue(message, !message.contains("Mirilla"))
        device.findObject(By.text("Close app"))?.click()
        device.wait(Until.gone(By.textContains("isn't responding")), 5_000)
        return true
    }

    private fun back(to: String) {
        closeOthersMessage()
        device.pressBack()
        pause(2000)
        if (closeOthersMessage()) device.pressBack()
        wait(to)
    }

    private fun shownTime() = tagged("rec-clock").fetchSemanticsNode().config[SemanticsProperties.Text].joinToString()

    /** Asks the computer to cover the emulator's sensor, see test/device.sh. */
    private fun near(yes: Boolean) {
        Log.e("MirillaTest", if (yes) "cover" else "uncover")
        pause(4000)
    }

    private fun tell(what: String) {
        val power = device.executeShellCommand("dumpsys power").lines() + device.executeShellCommand("dumpsys display").lines()
        val sensor = device.executeShellCommand("dumpsys sensorservice").lines().filter { "roximity" in it }.take(8)
        Log.e("TestRunner", what + "\n" + (power.filter { "mWakefulness=" in it || "PROXIMITY" in it || "roximity" in it || "Display Power: state" in it }.take(24) + sensor).joinToString("\n") { it.trim() })
    }

    private fun lit() = device.executeShellCommand("dumpsys power").contains("Display Power: state=ON")

    private var rang = 0L
    private fun ring() {
        // Within four seconds it would be the same press.
        pause(maxOf(0, rang + 5000 - SystemClock.uptimeMillis()))
        rang = SystemClock.uptimeMillis()
        val b = "mirilla ring $doorbell".toByteArray()
        DatagramSocket().use { it.send(DatagramPacket(b, b.size, InetAddress.getByName(HOST), 20005)) }
    }

    /** A phone that sleeps in a pocket rings, but stays dark until it is taken out. */
    @Test
    fun pocket() {
        wait("server")
        tagged("server").performTextClearance()
        tagged("server").performTextInput("$HOST:8080")
        tagged("name").performTextInput("ana")
        tagged("password").performTextInput("long enough")
        tagged("login").performScrollTo().performClick()
        wait("tab-Settings")
        tagged("tab-Settings").performClick()
        wait("listening-true")
        assertTrue("this device can tell", test.targetContext.getSystemService(PowerManager::class.java).isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK))
        val seen = ArrayList<Boolean>()
        for (pocket in listOf(false, true)) {
            near(pocket)
            device.sleep()
            pause(3000)
            tell("asleep")
            ring()
            pause(6000)
            tell("rang, in a pocket: $pocket")
            seen += lit()
            if (pocket) {
                near(false)
                tell("taken out")
                seen += lit()
            }
            wait("ring", seconds = 10)
            tagged("ring-close").performClick()
            device.wakeUp()
            device.executeShellCommand("wm dismiss-keyguard")
            pause(2000)
        }
        assertEquals("lit without a pocket, in it, and taken out", listOf(true, false, true), seen)
    }

    @Test
    fun everything() {
        wait("server")
        shot("1-login")
        tagged("server").performTextClearance()
        tagged("server").performTextInput("$HOST:8080")
        tagged("name").performTextInput("ana")
        tagged("password").performTextInput("wrong password")
        tagged("login").performScrollTo().performClick()
        wait("error")
        rule.onNodeWithTag("error").assertTextContains("Wrong user name", substring = true)
        tagged("password").performTextClearance()
        tagged("password").performTextInput("long enough")
        tagged("login").performScrollTo().performClick()

        wait("picture-Playing", 2)
        pause(1500)
        shot("2-live")

        // Coming back soon finds the same videos, still running.
        val made = LivePlayer.made
        tagged("tab-Settings").performClick()
        wait("versions")
        pause(3000)
        tagged("tab-Live").performClick()
        wait("picture-Playing", 2, seconds = 3)
        shot("2-live-again")
        assertEquals("connected again", made, LivePlayer.made)
        device.pressHome()
        pause(3000)
        closeOthersMessage()
        device.executeShellCommand("am start -n io.github.loque036.mirilla/.MainActivity")
        pause(2000)
        wait("picture-Playing", 2, seconds = 5)
        shot("2-live-from-home")
        assertEquals("connected again after leaving the app", made, LivePlayer.made)

        rule.onAllNodesWithTag("camera", useUnmergedTree = true)[1].performClick()
        wait("back")
        wait("picture-Playing")
        tagged("photo").performClick()
        pause(3000)
        shot("3-camera")
        tagged("talk-Off").performClick()
        wait("talk-On")
        pause(3000)
        shot("4-talking")
        tagged("talk-On").performClick()
        wait("talk-Off")
        tagged("full").performClick()
        pause(1000)
        wait("picture-Playing")
        shot("5-full")
        back(to = "back")
        tagged("back").performClick()
        wait("tab-Settings")

        // Somebody rings while the app is open.
        tagged("tab-Settings").performClick()
        wait("listening-true")
        ring()
        wait("ring", seconds = 10)
        wait("picture-Playing")
        pause(500)
        shot("6-ring")
        tagged("ring-talk-Off").performClick()
        wait("ring-talk-On")
        pause(2000)
        tagged("ring-close").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("ring", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }

        tagged("versions").performScrollTo().assertIsDisplayed()
        shot("7-settings")
        tagged("server-settings").performScrollTo().performClick()
        pause(2000)
        val old = rule.onAllNodesWithTag("old-web", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        if (!old) waitFor("the settings page") {
            closeOthersMessage()
            // Text on a page without height is found too, but has no size.
            runCatching { device.findObjects(By.textContains("Garden")).any { it.visibleBounds.height() > 20 && it.visibleBounds.width() > 20 } }.getOrDefault(false)
        }
        pause(1500)
        shot("8-server-settings")
        back(to = "tab-Recordings")
        tagged("tab-Recordings").performClick()
        wait("movement")
        wait("video-true")
        shot("9-recordings")
        var before = shownTime()
        tagged("play-false").performClick()
        wait("play-true")
        pause(3000)
        assertNotEquals("it plays", before, shownTime())
        tagged("play-true").performClick()
        wait("play-false")
        before = shownTime()
        tagged("strip").performTouchInput { swipeRight(centerX, centerX + 100) }
        pause(500)
        assertNotEquals("the tape moves", before, shownTime())
        tagged("day-bar").performTouchInput { down(center) }
        pause(1500)
        shot("9-touching")
        tagged("day-bar").performTouchInput { up() }
        rule.onAllNodesWithTag("movement", useUnmergedTree = true)[0].performClick()
        wait("play-true")
        wait("video-true")
        tagged("full").performClick()
        pause(1500)
        shot("9-full")
        back(to = "tab-Recordings")
        tagged("save").performClick()
        wait("save-dialog")
        shot("9-saving")
        tagged("save-go").performClick()
        waitFor("the end of saving", 90) { rule.onAllNodesWithTag("save-dialog", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        test.targetContext.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media.SIZE), null, null, null)!!.use {
            assertTrue("a saved video", it.moveToFirst() && it.getLong(0) > 10_000)
        }
        // The second time it is there at once.
        tagged("tab-Settings").performClick()
        wait("versions")
        tagged("tab-Recordings").performClick()
        wait("video-true", seconds = 5)

        // And while it is closed.
        closeOthersMessage()
        device.pressHome()
        pause(1500)
        ring()
        pause(1500)
        closeOthersMessage()
        device.openNotification()
        val alert = device.wait(Until.findObject(By.textContains("at the door")), 10_000)
        shot("10-notification")
        assertNotNull("the notification", alert)
        alert.click()
        wait("ring", seconds = 10)
        tagged("ring-close").performClick()

        // Nobody reacts: a notification stays, and opens the recording.
        val app = test.targetContext.app
        app.patience = 5_000
        device.pressHome()
        pause(1500)
        ring()
        pause(8_000)
        closeOthersMessage()
        device.openNotification()
        val missed = device.wait(Until.findObject(By.text("Missed ring")), 10_000)
        shot("11-missed")
        assertNotNull("the missed ring", missed)
        assertTrue("the ring itself is gone", !device.hasObject(By.textContains("at the door")))
        missed.click()
        wait("rec-clock")
        wait("video-true")
        shot("12-missed-open")
        app.patience = 60_000

        wait("tab-Settings")
        tagged("tab-Settings").performClick()
        tagged("logout").performScrollTo().performClick()
        wait("server")
        assertTrue(test.targetContext.app.server.value == null)
    }

    private companion object {
        const val HOST = "10.0.2.2" // the computer the emulator runs on
    }
}
