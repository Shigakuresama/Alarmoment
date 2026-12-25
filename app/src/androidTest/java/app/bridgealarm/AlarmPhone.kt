package app.bridgealarm

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Before

/** Real alarms. All tests require a disposable offline emulator with no accounts. */
abstract class AlarmPhone {
    protected val instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val app = instrumentation.targetContext
    protected val engine = app.engine()
    protected val manager = app.getSystemService(NotificationManager::class.java)
    protected val audio = app.getSystemService(AudioManager::class.java)
    protected val id = "lab-" + UUID.randomUUID()

    protected fun row() = engine.data.value.alarms.find { it.id == id }

    protected fun shell(cmd: String) =
        ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.uiAutomation.executeShellCommand(cmd),
            )
            .bufferedReader()
            .use { it.readText() }

    // A pending AudioHandler message can repeat a live player in dumpsys audio.
    protected fun players(usage: Int = AudioAttributes.USAGE_ALARM) =
        audio.activePlaybackConfigurations.count { it.audioAttributes.usage == usage }

    protected fun songs() = players(AudioAttributes.USAGE_MEDIA)

    private var restoreWindowFlags: Int? = null

    @Before
    fun isolated() {
        check(InstrumentationRegistry.getArguments().getString("isolated") == "yes")
        check(
            shell("getprop ro.kernel.qemu").trim() == "1" &&
                shell("dumpsys account").contains("Accounts: 0"),
        )
        check(app.packageName == "app.bridgealarm.dev" && app.exact())
        check(shell("cmd connectivity airplane-mode").trim() == "enabled")
        check(players() == 0)
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P) {
            val automation = instrumentation.uiAutomation
            val info = checkNotNull(automation.serviceInfo)
            restoreWindowFlags = info.flags
            info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = info
        }
    }

    @After
    fun restoreAutomation() {
        val flags = restoreWindowFlags ?: return
        val automation = instrumentation.uiAutomation
        val info = checkNotNull(automation.serviceInfo)
        info.flags = flags
        automation.serviceInfo = info
    }

    private fun wakefulness() =
        shell("dumpsys power")
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("mWakefulness=") }
            ?.substringAfter('=') ?: "unknown"

    // A previous lock-screen window may still be exiting. Finish setup before the alarm's
    // countdown starts, so a slow transition cannot consume the delivery window.
    protected fun sleepBeforeScheduling() {
        var state = "unknown"
        var asleep = 0
        var nextPress = 0L
        waitFor(9000, { "Preparing locked device, wakefulness=$state" }) {
            state = wakefulness()
            val now = SystemClock.elapsedRealtime()
            if (state != "Asleep" && now >= nextPress) {
                shell("input keyevent 223")
                nextPress = now + 1500L
            }
            asleep = if (state == "Asleep") asleep + 1 else 0
            asleep >= 2
        }
    }

    protected fun confirmSleepingAfterScheduling() {
        assertEquals("Device woke before the scheduled alarm", "Asleep", wakefulness())
    }

    protected fun liveNode(where: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            // UiAutomation caches nodes. A ticking clock can delay the event that would
            // update the cached text field, so read each node's current state.
            node.refresh()
            if (where(node)) return node
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                find(child)?.let {
                    return it
                }
            }
            return null
        }
        val automation = instrumentation.uiAutomation
        val root = automation.rootInActiveWindow
        if (root != null) return find(root)
        // On Android 9 the first immersive tutorial can close before UiAutomation
        // restores its active root. Only inspect the focused window of this test app.
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.P) return null
        return automation.windows
            .firstOrNull { it.isFocused && it.isActive }
            ?.root
            ?.takeIf { it.packageName == app.packageName }
            ?.let(::find)
    }

    protected fun shownEquation() = liveNode {
        equation.matches(it.text?.toString().orEmpty())
    }
        ?.text
        ?.toString()

    /** What UiAutomation can read right now, for failure messages. */
    protected fun describeWindows(): String {
        val automation = instrumentation.uiAutomation
        fun fields(node: AccessibilityNodeInfo?, out: MutableList<String>) {
            node ?: return
            node.refresh()
            if (node.isEditable) out += "field='${node.text}' focused=${node.isFocused}"
            for (i in 0 until node.childCount) fields(node.getChild(i), out)
        }
        val active = automation.rootInActiveWindow
        val lines = mutableListOf("active=${active?.packageName}")
        fields(active, lines)
        automation.windows.forEach { w ->
            lines += "window type=${w.type} active=${w.isActive} focused=${w.isFocused} pkg=${w.root?.packageName}"
            if (w.root?.packageName == app.packageName) fields(w.root, lines)
        }
        return lines.joinToString("; ")
    }

    protected fun enterAnswer(answer: String) {
        val field = checkNotNull(liveNode { it.isEditable })
        assertTrue(
            field.performAction(
                AccessibilityNodeInfo.ACTION_SET_TEXT,
                Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        answer,
                    )
                },
            ),
        )
    }

    protected fun button(label: String): AccessibilityNodeInfo? {
        var node = liveNode {
            it.text?.toString() == label || it.contentDescription?.toString() == label
        }
        while (node != null && !node.isClickable) node = node.parent
        return node?.takeIf { it.isEnabled && it.isVisibleToUser }
    }

    protected fun press(label: String) {
        waitFor(18000, { "Missing action $label" }) {
            button(label)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    protected fun challengeVisible(): Boolean {
        var visible = false
        instrumentation.runOnMainSync {
            visible =
                ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED)
                    .any { it is RingActivity && !it.isFinishing && it.hasWindowFocus() }
        }
        return visible
    }

    /**
     * Android can show its first-use swipe tutorial before we observe the first focused frame.
     * Handle that one system window inside the wait, then require stable focus and live audio.
     * Stability is measured in time, not polls: each poll runs dumpsys, which is slow on CI
     * emulators, so a poll count could outlast the timeout while the alarm was already steady.
     *
     * The timeout counts from the later of the call and the last time the tutorial held focus.
     * The tutorial is Android's own window, shown after the alarm is already in front, so it must
     * not use up the time the alarm has to settle. On a fresh CI emulator the alarm took 5.4 s to
     * appear and the tutorial then held focus for 2.4 s, leaving 1.5 s of the 2 s needed.
     * A tutorial that never closes still fails: the whole wait never exceeds twice the timeout.
     *
     * [heard] says what has to play meanwhile, which is the alarm's own sound unless told otherwise.
     */
    protected fun waitForRingingWindow(
        timeout: Long = 12000,
        heard: () -> Boolean = { players() == 1 },
    ) {
        var stable = 0
        var since = 0L
        var focus = ""
        var visible = false
        var start = SystemClock.elapsedRealtime()
        val hardStop = start + 2 * timeout
        // Older Android reports the focused window under windows instead of displays.
        val report = if (Build.VERSION.SDK_INT < 30) "windows" else "displays"
        fun details() =
            "focus=$focus, visible=$visible, stablePolls=$stable, " +
                "stableMs=${if (since == 0L) 0 else SystemClock.elapsedRealtime() - since}, " +
                "power=${wakefulness()}, state=${row()?.state}, streams=${players()}, songs=${songs()}"
        fun steady(): Boolean {
            if (row()?.state != State.RINGING || !heard()) {
                stable = 0
                since = 0L
                return false
            }
            focus =
                shell("dumpsys window $report")
                    .lineSequence()
                    .firstOrNull { "mCurrentFocus" in it }
                    .orEmpty()
            if ("ImmersiveModeConfirmation" in focus) {
                start = SystemClock.elapsedRealtime()
                val root = instrumentation.uiAutomation.rootInActiveWindow
                val button =
                    root?.findAccessibilityNodeInfosByText("Got it")?.firstOrNull { it.isClickable }
                button?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            visible = challengeVisible()
            if ("RingActivity" in focus && visible) {
                if (stable++ == 0) since = SystemClock.elapsedRealtime()
            } else {
                stable = 0
                since = 0L
            }
            // Two seconds of unbroken focus and sound (about what nine polls took on a fast device),
            // seen at least three times.
            return stable >= 3 && SystemClock.elapsedRealtime() - since >= 2000
        }
        // Read each snapshot once, as waitFor does, but let the tutorial move the deadline.
        while (!steady()) {
            val now = SystemClock.elapsedRealtime()
            val elapsed = now - start
            if (elapsed >= timeout || now >= hardStop) {
                error("Timed out after $elapsed ms (${now - hardStop + 2 * timeout} ms in all) ${details()}")
            }
            Thread.sleep(minOf(100L, timeout - elapsed, hardStop - now))
        }
    }
}
