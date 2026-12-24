package io.github.loque036.mirilla

import android.os.SystemClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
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
        shot("problem")
        throw AssertionError("never saw $n of $tag", e)
    }

    private fun shot(name: String) {
        device.executeShellCommand("screencap -p /data/local/tmp/shots/$name.png")
    }

    private var rang = 0L
    private fun ring() {
        // Within four seconds it would be the same press.
        SystemClock.sleep(maxOf(0, rang + 5000 - SystemClock.uptimeMillis()))
        rang = SystemClock.uptimeMillis()
        val b = "mirilla ring $doorbell".toByteArray()
        DatagramSocket().use { it.send(DatagramPacket(b, b.size, InetAddress.getByName(HOST), 20005)) }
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
        SystemClock.sleep(1500)
        shot("2-live")

        rule.onAllNodesWithTag("camera", useUnmergedTree = true)[1].performClick()
        wait("back")
        wait("picture-Playing")
        tagged("photo").performClick()
        SystemClock.sleep(3000)
        shot("3-camera")
        tagged("talk-Off").performClick()
        wait("talk-On")
        SystemClock.sleep(3000)
        shot("4-talking")
        tagged("talk-On").performClick()
        wait("talk-Off")
        tagged("full").performClick()
        SystemClock.sleep(1000)
        wait("picture-Playing")
        shot("5-full")
        device.pressBack()
        wait("back")
        tagged("back").performClick()
        wait("tab-Settings")

        // Somebody rings while the app is open.
        tagged("tab-Settings").performClick()
        wait("listening-true")
        ring()
        wait("ring", seconds = 10)
        wait("picture-Playing")
        SystemClock.sleep(500)
        shot("6-ring")
        tagged("ring-talk-Off").performClick()
        wait("ring-talk-On")
        SystemClock.sleep(2000)
        tagged("ring-close").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("ring", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }

        tagged("versions").performScrollTo().assertIsDisplayed()
        shot("7-settings")
        tagged("server-settings").performScrollTo().performClick()
        SystemClock.sleep(2000)
        val old = rule.onAllNodesWithTag("old-web", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        if (!old) assertNotNull("Mirilla's own settings", device.wait(Until.findObject(By.textContains("Garden")), 20_000))
        shot("8-server-settings")
        device.pressBack()
        wait("tab-Recordings")
        tagged("tab-Recordings").performClick()
        SystemClock.sleep(4000)
        shot("9-recordings")

        // And while it is closed.
        device.pressHome()
        SystemClock.sleep(1500)
        ring()
        SystemClock.sleep(1500)
        device.openNotification()
        val alert = device.wait(Until.findObject(By.textContains("at the door")), 10_000)
        shot("10-notification")
        assertNotNull("the notification", alert)
        alert.click()
        wait("ring", seconds = 10)
        tagged("ring-close").performClick()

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
