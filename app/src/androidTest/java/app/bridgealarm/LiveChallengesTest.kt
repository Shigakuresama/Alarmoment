package app.bridgealarm

import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.filters.SdkSuppress
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Exercises the real AlarmManager, service, lock-screen challenge and completion writer. */
class LiveChallengesTest : AlarmPhone() {
    private val phrase = "Clouds above the lake"
    private val code = Regex("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{6}")

    private fun ring(task: Task, solve: () -> Unit) = ring(task, gif = false, solve = solve)

    private fun ring(
        task: Task,
        gif: Boolean,
        change: (Alarm) -> Alarm = { it },
        solve: () -> Unit,
    ) {
        check(app.full() && manager.areNotificationsEnabled())
        val db = Store.open(app.createDeviceProtectedStorageContext())
        val dao = db.records()
        val saved = engine.options.read()
        val scene =
            if (Build.VERSION.SDK_INT >= 29 && (gif || task == Task.MATH))
                Category(id, "Cycling", 0, "sport")
            else null
        try {
            if (scene != null && Build.VERSION.SDK_INT >= 29) {
                dao.put(scene)
                check(
                    if (gif)
                        withSceneMedia(app, "gif", { it.write(sky()) }) {
                            runBlocking { PersonalScene.choose(app, it, scene.id) }
                        }
                    else importTestImage(app, scene.id, Color.rgb(20, 214, 113)),
                )
                engine.options.setFaceOverride(scene.id, AlarmFace.PHOTO)
            }
            check(dao.alarms().none { it.active || it.state == State.RINGING })
            engine.options.save(saved.copy(quiet = task != Task.MATH))
            sleepBeforeScheduling()
            val at = System.currentTimeMillis() + 7000L
            dao.put(
                change(
                    Alarm(
                        id,
                        "Practice walk",
                        at,
                        task,
                        clock = "08:00",
                        phrase = phrase,
                        categoryId = scene?.id.orEmpty(),
                    ),
                ),
            )
            engine.refresh()
            waitFor(5500) { row()?.state == State.ARMED }
            confirmSleepingAfterScheduling()
            waitForRingingWindow(19000)
            if (gif) expectMovement { waitFor(5200, { "The GIF stayed still" }, it) }
            else if (scene != null) waitFor(5000) { cyclingImageVisible() }
            captureScreen("live-" + if (gif) "gif" else task.name.lowercase())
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
                val mediaId = engine.options.mediaId(scene.id)
                engine.removeCategory(scene.id)
                waitFor {
                    engine.options.mediaId(scene.id).isEmpty() &&
                        engine.data.value.categories.none { it.id == scene.id }
                }
                if (
                    mediaId.isNotEmpty() &&
                        engine.options.ownersUsing(mediaId, dao.categories()).isEmpty()
                )
                    PersonalScene.delete(app, mediaId)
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

    /** Check the service and Android's playback list, not just the label on the button. */
    private fun staysQuiet(millis: Long) {
        val until = android.os.SystemClock.elapsedRealtime() + millis
        do {
            assertTrue("The alarm must still be pending", row()?.state == State.RINGING)
            assertTrue("Sound returned before the answer was finished", engine.audio.pausedFor(id))
            assertFalse("Typing must not hold the save lock", engine.audio.holdingCompletionLock)
            assertEquals(0, players())
            Thread.sleep(200)
        } while (android.os.SystemClock.elapsedRealtime() < until)
    }

    @Test
    fun livePhrase() =
        ring(Task.PHRASE) {
            waitFor { liveNode { it.isEditable } != null }
            assertEquals(1, players())
            // Tapping into the answer box quiets the alarm before the first letter.
            checkNotNull(liveNode { it.isEditable })
                .performAction(AccessibilityNodeInfo.ACTION_CLICK)
            waitFor { engine.audio.pausedFor(id) && players() == 0 }
            enterAnswer("Cloud")
            waitFor { engine.audio.pausedFor(id) && players() == 0 }
            waitFor { liveNode { it.text?.toString() == "Sound paused while answering" } != null }
            instrumentation.waitForIdleSync()
            captureScreen("answer-start")
            staysQuiet(33000)
            enterAnswer("Clowds")
            press("Stop alarm")
            waitFor { liveNode { it.text?.startsWith("Check the letter") == true } != null }
            staysQuiet(1200)
            enterAnswer("Clouds above the")
            staysQuiet(30000)
            captureScreen("answer-after-minute")
            enterAnswer(phrase)
        }

    @Test fun liveCode() = ring(Task.CODE, ::solveText)

    @Test
    fun liveMath() =
        ring(Task.MATH) {
            waitFor { shownEquation() != null && liveNode { it.isEditable } != null }
            enterAnswer("0")
            waitFor { liveNode { it.isEditable && it.text?.contains("0") == true } != null }
            assertFalse("The off setting must leave the alarm audible", engine.audio.pausedFor(id))
            assertEquals(1, players())
            solveText()
        }

    @Test fun liveRandom() = ring(Task.RANDOM, ::solveText)

    @Test
    fun liveCombo() =
        ring(Task.COMBO) {
            waitFor { displayedCode() != null }
            enterAnswer(checkNotNull(displayedCode()))
            waitFor { shownEquation() != null }
            waitFor { players() == 0 }
            staysQuiet(1300)
            enterAnswer(solveEquation(checkNotNull(shownEquation())))
        }

    @Test
    fun livePhoto() =
        ring(Task.PHOTO) {
            openCamera()
            val shutter = "Take photo"
            val label = "Sound paused while answering"
            waitFor(14000) {
                engine.audio.pausedFor(id) &&
                    players() == 0 &&
                    liveNode { it.text?.toString() == label } != null &&
                    button(shutter) != null
            }
            val paused = Rect().also(checkNotNull(button(shutter))::getBoundsInScreen)
            captureScreen("shutter-paused")
            staysQuiet(16500)
            val later = Rect().also(checkNotNull(button(shutter))::getBoundsInScreen)
            assertEquals("Keep the shutter under the user's finger", paused, later)
            captureScreen("shutter-still-paused")
            press(shutter)
        }

    @Test fun liveQr() = ring(Task.QR, ::openCamera)

    @Test
    fun liveMemory() =
        ring(Task.MEMORY) {
            matchVisiblePairs(::turn, { press("Card $it · Face down") }) { first, matched, _ ->
                if (!matched) {
                    waitFor {
                        card(first)?.let {
                            it.isEnabled && it.contentDescription.toString().endsWith("Face down")
                        } == true
                    }
                    assertTrue("A missed pair is still an attempt", engine.audio.pausedFor(id))
                    assertEquals(0, players())
                }
            }
        }

    @Test fun liveSimple() = ring(Task.SIMPLE) { press("Hold · Stop") }

    /** The clip moves on a real alarm over the lock screen, not only in the preview. */
    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun liveGif() = ring(Task.SIMPLE, gif = true) { press("Hold · Stop") }

    /** Two rings of a personal alarm and one of a calendar event, each solved with its own phrase. */
    @Test
    fun liveAiPhrases() {
        val groups = app.groups()
        val real = groups.suggest
        val asked = mutableListOf<JSONObject>()
        val rule = Source("lab-calendar", Mode.TIMED, 0, Task.PHRASE, PhraseStyle.SMART)
        val db = Store.open(app.createDeviceProtectedStorageContext())
        try {
            groups.suggest = { request, done ->
                asked += request
                done(standInRings(request), "")
            }
            engine.premium(true)
            instrumentation.runOnMainSync { engine.aiRings = true }
            db.records().put(rule)
            val typed = mutableListOf<String>()
            fun type() {
                val expected = checkNotNull(engine.ringPhrases.current(checkNotNull(row())))
                waitFor { liveNode { it.isEditable } != null }
                assertNotNull("Shown on the lock screen", liveNode { it.text?.toString() == expected })
                assertNull("Not the saved phrase", liveNode { it.text?.toString() == phrase })
                captureScreen("live-ai-phrase-${typed.size + 1}")
                typed += expected
                enterAnswer(expected)
            }
            val personal = { alarm: Alarm ->
                alarm.copy(title = "Antibiotic", phraseMode = ManualPhrase.SMART)
            }
            ring(Task.PHRASE, gif = false, personal, ::type)
            ring(Task.PHRASE, gif = false, personal, ::type)
            ring(Task.PHRASE, gif = false, { it.copy(title = "Antibiotic", source = rule.id) }, ::type)
            assertEquals("Every ring asks for another phrase", 3, typed.toSet().size)
            assertEquals("aiRings", asked.first().getString("action"))
        } finally {
            instrumentation.runOnMainSync { engine.aiRings = false }
            engine.premium(false)
            engine.prefs.edit().remove("aiRings").commit()
            groups.suggest = real
            db.records().remove(rule)
            engine.load()
            db.close()
        }
    }
}
