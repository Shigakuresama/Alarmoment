package app.bridgealarm

import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.*
import org.junit.Test

/** Exercises the real AlarmManager, service, lock-screen challenge and completion writer. */
class LiveChallengesTest : AlarmPhone() {
    private val phrase = "Clouds above the lake"
    private val code = Regex("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{6}")

    private fun ring(task: Task, solve: () -> Unit) {
        check(app.full() && manager.areNotificationsEnabled())
        val db = Store.open(app.createDeviceProtectedStorageContext())
        val dao = db.records()
        val saved = engine.options.read()
        val scene =
            if (Build.VERSION.SDK_INT >= 29 && task == Task.MATH)
                Category(id, "Cycling", 0, "sport")
            else null
        try {
            if (scene != null && Build.VERSION.SDK_INT >= 29) {
                dao.put(scene)
                check(importTestImage(app, scene.id, Color.rgb(20, 214, 113)))
                engine.options.setFaceOverride(scene.id, AlarmFace.PHOTO)
            }
            check(dao.alarms().none { it.active || it.state == State.RINGING })
            engine.options.save(saved.copy(quiet = task == Task.PHOTO, quietSeconds = 15))
            sleepBeforeScheduling()
            val at = System.currentTimeMillis() + 7000L
            dao.put(
                Alarm(
                    id,
                    "Practice walk",
                    at,
                    task,
                    clock = "08:00",
                    phrase = phrase,
                    categoryId = scene?.id.orEmpty(),
                ),
            )
            engine.refresh()
            waitFor(5500) { row()?.state == State.ARMED }
            confirmSleepingAfterScheduling()
            waitForRingingWindow(19000)
            if (scene != null) waitFor(5000) { cyclingImageVisible() }
            captureScreen("live-" + task.name.lowercase())
            assertEquals(1, players())
            solve()
            waitFor(16000, { "$task did not finish" }) {
                row()?.state == State.DONE &&
                    players() == 0 &&
                    manager.activeNotifications.none { it.id == 78 } &&
                    !challengeVisible()
            }
        } catch (e: Throwable) {
            runCatching { captureScreen("failed-" + task.name.lowercase()) }
            throw e
        } finally {
            if (row()?.state == State.RINGING) engine.complete(id)
            if (row()?.active == true) engine.enabled(id, false)
            engine.options.save(saved)
            shell("input keyevent 224")
            shell("wm dismiss-keyguard")
            waitFor { row()?.state != State.RINGING && row()?.active != true && players() == 0 }
            dao.get(id)?.let(dao::remove)
            if (scene != null) {
                engine.removeCategory(scene.id)
                waitFor {
                    !PersonalScene.exists(app, scene.id) &&
                        engine.data.value.categories.none { it.id == scene.id }
                }
            }
            engine.load()
            db.close()
        }
    }

    private fun button(label: String): AccessibilityNodeInfo? {
        var node = liveNode {
            it.text?.toString() == label || it.contentDescription?.toString() == label
        }
        while (node != null && !node.isClickable) node = node.parent
        return node?.takeIf { it.isEnabled && it.isVisibleToUser }
    }

    private fun press(label: String) {
        waitFor(18000, { "Missing action $label" }) {
            button(label)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    private fun displayedCode(): String? = liveNode {
        code.matches(it.contentDescription?.toString().orEmpty().replace(" ", ""))
    }
        ?.contentDescription
        ?.toString()
        ?.replace(" ", "")

    private fun solveText() {
        var answer: String? = null
        waitFor {
            answer =
                shownEquation()?.let(::solveEquation)
                    ?: displayedCode()
                    ?: liveNode { it.text?.toString() == phrase }?.text?.toString()
            answer != null && liveNode { it.isEditable } != null
        }
        enterAnswer(checkNotNull(answer))
    }

    private fun openCamera() {
        // The disposable device has no credentials. Use the unlock action only if Android requires
        // it.
        if (liveNode { it.text?.toString() == "Unlock for camera" } != null)
            press("Unlock for camera")
        press("Start camera")
    }

    private fun card(index: Int) = liveNode {
        it.contentDescription?.toString()?.startsWith("Card $index · ") == true
    }

    private fun turn(index: Int): String {
        press("Card $index · Face down")
        var face = ""
        waitFor(1900, { "Card $index not revealed" }) {
            face = card(index)?.contentDescription?.toString()?.substringAfter(" · ").orEmpty()
            face.isNotBlank() && face != "Face down"
        }
        return face
    }

    @Test fun livePhrase() = ring(Task.PHRASE, ::solveText)

    @Test fun liveCode() = ring(Task.CODE, ::solveText)

    @Test fun liveMath() = ring(Task.MATH, ::solveText)

    @Test fun liveRandom() = ring(Task.RANDOM, ::solveText)

    @Test
    fun liveCombo() =
        ring(Task.COMBO) {
            waitFor { displayedCode() != null }
            enterAnswer(checkNotNull(displayedCode()))
            waitFor { shownEquation() != null }
            assertEquals(State.RINGING, row()?.state)
            assertEquals(1, players())
            enterAnswer(solveEquation(checkNotNull(shownEquation())))
        }

    @Test
    fun livePhoto() =
        ring(Task.PHOTO) {
            openCamera()
            val shutter = "Take photo"
            val waiting = "Sound paused · up to 15 s"
            val active = "Alarm active"
            // A fixed-size label can keep the same accessibility node across both states.
            fun status(): String? {
                val node = liveNode {
                    it.text?.toString() == waiting || it.text?.toString() == active
                }
                return if (node?.refresh() == true) node.text?.toString() else null
            }
            fun readings() =
                "quiet=${engine.audio.quiet.value}, players=${players()}, status=${status()}, shutter=${button(shutter) != null}"
            waitFor(14000, ::readings) {
                engine.audio.quiet.value &&
                    players() == 0 &&
                    status() == waiting &&
                    button(shutter) != null
            }
            val paused = Rect().also(checkNotNull(button(shutter))::getBoundsInScreen)
            captureScreen("shutter-paused")
            waitFor(20000, ::readings) {
                !engine.audio.quiet.value &&
                    players() == 1 &&
                    status() == active &&
                    button(shutter) != null
            }
            captureScreen("shutter-resumed")
            val resumed = Rect().also(checkNotNull(button(shutter))::getBoundsInScreen)
            assertEquals("Keep the shutter under the user's finger", paused, resumed)
            press(shutter)
        }

    @Test fun liveQr() = ring(Task.QR, ::openCamera)

    @Test
    fun liveMemory() =
        ring(Task.MEMORY) {
            matchVisiblePairs(::turn, { press("Card $it · Face down") }) { first, matched, _ ->
                if (!matched)
                    waitFor {
                        card(first)?.let {
                            it.isEnabled && it.contentDescription.toString().endsWith("Face down")
                        } == true
                    }
            }
        }
}
