package app.bridgealarm

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.toOffset
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Local names, pictures and encrypted cards. Fictitious accounts only; nothing goes online. */
class AccountProfileFlowTest : PhoneFlow() {
    private val uid = "00000000-0000-4000-8000-00000000a11c"
    private val friend = "sam_example"
    private val secret = "studio lantern 42"

    private val store
        get() = AccountProfileStore(InstrumentationRegistry.getInstrumentation().targetContext)

    @After
    fun forgetTestProfiles() {
        store.clearPeer(uid, friend)
        store.clearOwn(uid)
    }

    private fun screen(body: @Composable () -> Unit) {
        val a = ui.activity
        ui.runOnUiThread {
            a.setContent {
                BridgeTheme {
                    Surface(Modifier.fillMaxSize(), color = colors.background) { body() }
                }
            }
        }
    }

    @Test
    fun ownAndFriendProfilesStayOnThisPhoneAndClearOnDelete() {
        val before = store.revision.value
        store.saveOwn(uid, AccountProfile("  Studio\nDemo  ", Artwork.PAW))
        assertTrue(store.revision.value > before)
        // A new store reads the same saved choice, as after a restart.
        assertEquals(AccountProfile("Studio Demo", Artwork.PAW), store.readOwn(uid))
        store.savePeer(uid, "@Sam_Example", AccountProfile("Señora Ñandú", Artwork.MOON))
        assertEquals(AccountProfile("Señora Ñandú", Artwork.MOON), store.readPeer(uid, friend))
        // A second account on the same phone never sees the first account's friend profile.
        assertTrue(store.readPeer("other-account", friend).isEmpty)
        store.clearOwn(uid)
        assertEquals(AccountProfile(), store.readOwn(uid))
        assertTrue(store.readPeer(uid, friend).isEmpty)
        store.savePeer(uid, friend, AccountProfile("Señora Ñandú", Artwork.MOON))
        store.clearPeer(uid, friend)
        assertTrue(store.readPeer(uid, friend).isEmpty)
    }

    @Test
    fun importedPhotoIsSquareSmallAndWithoutLocation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File(context.cacheDir, "profile-source.jpg")
        val image = Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.rgb(84, 70, 183))
        source.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        image.recycle()
        ExifInterface(source.path).apply {
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "40/1,25/1,0/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_MAKE, "Example Camera")
            saveAttributes()
        }
        assertNotNull(ExifInterface(source.path).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        val key = store.ownKey(uid)
        val draft = store.importPhoto(Uri.fromFile(source), AccountProfileStore.draftKey(key))
        source.delete()
        assertNotNull(draft)
        val saved = store.saveOwn(uid, AccountProfile("Studio Demo", photoPath = draft!!))
        assertFalse(File(draft).exists())
        val photo = File(saved.photoPath)
        assertEquals(File(context.filesDir, "profiles").canonicalFile, photo.canonicalFile.parentFile)
        assertEquals(digest(key) + ".jpg", photo.name)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(photo.path, bounds)
        assertEquals(256, bounds.outWidth)
        assertEquals(256, bounds.outHeight)
        val exif = ExifInterface(photo.path)
        assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        assertNull(exif.getAttribute(ExifInterface.TAG_MAKE))
        assertEquals(saved, store.readOwn(uid))
        // Paths outside the profiles folder are never decoded.
        assertNull(AccountProfileStore.safePhoto(context, File(photo.parentFile, "../x.jpg").path))
        assertNull(AccountProfileStore.safePhoto(context, "/system/etc/hosts"))
        assertNull(store.importPhoto(Uri.fromFile(File(context.cacheDir, "missing.jpg")), key))
        store.saveOwn(uid, saved.copy(photoPath = ""))
        assertFalse(photo.exists())
        store.saveOwn(uid, saved.copy(photoPath = ""))
        store.clearOwn(uid)
        assertFalse(photo.exists())
    }

    @Test
    fun privateCardRoundTripsOnThisPhone() {
        val card =
            PrivateEnvelope(
                "profile",
                friend,
                "Señora Ñandú 🌙",
                "Bring the water.\nTrae el agua.",
                Artwork.MOON.name,
                1_700_000_000_000L,
            )
        val encoded = PrivateTransfer.encrypt(card, secret)
        assertTrue(encoded.startsWith("AMPRIV1:"))
        assertEquals(card, PrivateTransfer.decrypt(encoded, secret))
        assertNull(PrivateTransfer.decrypt(encoded, "studio lantern 43"))
    }

    @Test
    fun editorSavesDisplayNameAndIllustration() {
        val a = ui.activity
        var saved: AccountProfile? = null
        var open by mutableStateOf(true)
        screen {
            if (open)
                ProfileEditorDialog(
                    a,
                    "Name & picture",
                    AccountProfile(),
                    "studio_demo",
                    store.ownKey(uid),
                    { saved = store.saveOwn(uid, it) },
                ) {
                    open = false
                }
        }
        ready("Display name")
        ui.onNodeWithText(
                "Saved only on this phone — never uploaded to Alarmoment’s server.",
            )
            .assertExists()
        ui.onNodeWithText("Pick photo").assertExists()
        ui.onNodeWithText("Remove photo").assertDoesNotExist()
        fill("Display name", "Studio Demo")
        ui.onNodeWithContentDescription("Paw").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Paw").assertIsSelected()
        ui.onNodeWithContentDescription("Moon").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Moon").assertIsSelected()
        ui.onNodeWithContentDescription("Paw").assertIsNotSelected()
        shot("profile-editor")
        tap("Save")
        waitFor { !open }
        assertEquals(AccountProfile("Studio Demo", Artwork.MOON), saved)
        assertEquals(AccountProfile("Studio Demo", Artwork.MOON), store.readOwn(uid))
    }

    @Test
    fun accountShowsLocalNameAndEditButton() {
        val a = ui.activity
        store.saveOwn(uid, AccountProfile("Studio Demo", Artwork.SUN))
        val view = SharedView(uid, "studio_demo", emptyList(), 1L)
        screen { AccountSheet(a, GroupState(ready = true, view = view), view) {} }
        ready("Studio Demo")
        ui.onNodeWithText("@studio_demo").assertExists()
        ui.onNodeWithText("Delete account").assertExists()
        choose("Edit name & picture")
        ready("Display name")
        tap("Cancel")
        ready("Edit name & picture")
        assertEquals("Studio Demo", store.readOwn(uid).displayName)
    }

    @Test
    fun onlyPremiumAccountsShowTheBadge() {
        val a = ui.activity
        val service = a.groups()
        val before = service.state.value
        val premium = SharedView(uid, "studio_demo", emptyList(), 1L, premium = true)
        var sheet by mutableStateOf(true)
        fun show(view: SharedView) = GroupState(ready = true, view = view)
        val badges = { ui.onAllNodesWithText("Premium").fetchSemanticsNodes().size }
        try {
            service.state.value = show(premium)
            screen {
                val state by service.state.collectAsState()
                val view = checkNotNull(state.view)
                if (sheet) AccountSheet(a, state, view) { sheet = false }
                else
                    Box(Modifier.safeDrawingPadding()) {
                        GroupPage(a, ViewData(), a.readDeviceStatus()) {}
                    }
            }
            ready("Premium")
            ui.onNodeWithText("Premium includes", substring = true).assertExists()
            shot("account-premium")
            service.state.value = show(premium.copy(premium = false))
            waitFor { badges() == 0 }
            ui.onNodeWithText("@studio_demo").assertExists()
            tap("Close")
            ready("Alarm groups")
            assertEquals(0, badges())
            service.state.value = show(premium)
            waitFor { badges() == 1 }
            shot("groups-premium")
        } finally {
            service.state.value = before
        }
    }

    @Test
    fun transferDialogSendsAndOpensAFriendCard() {
        val a = ui.activity
        val imported = mutableListOf<Pair<String, AccountProfile>>()
        val card =
            PrivateEnvelope(
                "profile",
                friend,
                "Señora Ñandú",
                "See you at the studio.",
                Artwork.MOON.name,
                1_700_000_000_000L,
            )
        val encoded = PrivateTransfer.encrypt(card, secret)
        screen {
            PrivateTransferDialog(
                a,
                "studio_demo",
                AccountProfile("Studio Demo", Artwork.SUN),
                friend,
                { h, p -> imported += h to p },
            ) {}
        }
        ready("Encrypt & share")
        ui.onNodeWithText("Send").assertIsSelected()
        ui.onNodeWithText("Include my name and avatar").assertExists()
        ui.onNodeWithText(
                "Encrypted on this phone and shared directly via your own apps. Never sent to or stored in Alarmoment’s database.",
            )
            .assertExists()
        ui.onNodeWithText("Encrypt & share").assertIsNotEnabled()
        fill("Shared secret", "12345")
        ui.onNodeWithText("Encrypt & share").assertIsNotEnabled()
        fill("Shared secret", secret)
        ui.onNodeWithText("Encrypt & share").assertIsEnabled()
        choose("Receive")
        ready("Decrypt on this phone")
        fill("Paste the AMPRIV1 text", encoded)
        fill("Shared secret", "wrong secret")
        choose("Decrypt on this phone")
        appears("Couldn’t open it.", substring = true)
        fill("Shared secret", secret)
        choose("Decrypt on this phone")
        appears("Señora Ñandú", timeout = 20000)
        ui.onNodeWithText("See you at the studio.").assertExists()
        ui.onNodeWithText("@$friend").assertExists()
        shot("private-card")
        choose("Save your friend’s name and picture on this phone")
        ready("Saved on this phone")
        assertEquals(listOf(friend to AccountProfile("Señora Ñandú", Artwork.MOON)), imported)
    }

    @Test
    fun spanishLabelsForProfileAndPrivateTools() {
        switchLocale("es")
        try {
            val a = ui.activity
            var editor by mutableStateOf(true)
            screen {
                if (editor)
                    ProfileEditorDialog(
                        a,
                        "Nombre e imagen",
                        AccountProfile(),
                        "studio_demo",
                        store.ownKey(uid),
                        {},
                    ) {
                        editor = false
                    }
                else
                    PrivateTransferDialog(a, "studio_demo", AccountProfile(), friend, { _, _ -> }) {}
            }
            ready("Nombre visible")
            ui.onNodeWithText("Elegir foto").assertExists()
            ui.onNodeWithContentDescription("Huella").assertExists()
            ui.onNodeWithText(
                    "Se guarda solo en este teléfono; nunca se sube al servidor de Alarmoment.",
                )
                .assertExists()
            shot("profile-editor-es")
            tap("Cancelar")
            ready("Cifrar y compartir")
            ui.onNodeWithText("Enviar").assertIsSelected()
            ui.onNodeWithText("Mensaje o perfil privado").assertExists()
            ui.onNodeWithText(
                    "Se cifra en este teléfono y se comparte por tus propias apps. Nunca se envía ni se guarda en la base de datos de Alarmoment.",
                )
                .assertExists()
            choose("Recibir")
            ready("Descifrar en este teléfono")
            shot("private-transfer-es")
        } finally {
            switchLocale("")
        }
    }

    /** One window with a text field at a time, over a page without one. */
    private inner class TypingWindows {
        private var window by mutableStateOf("")
        val closed
            get() = window.isEmpty()

        init {
            val a = ui.activity
            val group = AlarmGroup("g", "Studio", "studio_demo", friend, 1, 3, true)
            val me = "studio_demo"
            val close = { window = "" }
            screen {
                when (window) {
                    "profile" -> {
                        val key = store.ownKey(uid)
                        ProfileEditorDialog(a, "Name & picture", AccountProfile(), me, key, {}, close)
                    }
                    "private" ->
                        PrivateTransferDialog(a, me, AccountProfile(), friend, { _, _ -> }, close)
                    "color" -> ColorPickerDialog(0xFF8800, {}, close)
                    "phone" -> HelperContact(a, group, me, "")
                    "early" -> AdvancePicker(0) {}
                    "form" ->
                        FormSheet("New alarm group", "Review", true, close, {}) {
                            OutlinedTextField("", {}, label = { Text("Group name") })
                        }
                    "filter" -> AlarmFilterDialog(ViewData(), HomeOptions(), {}, {}, close)
                    "category" -> CategorySheet(a, ViewData(), null, close = close)
                }
            }
        }

        fun open(name: String, first: String) {
            window = ""
            // With one right after the other, Android can lose the request for the keyboard.
            waitFor {
                val insets = ViewCompat.getRootWindowInsets(ui.activity.window.decorView)
                insets?.isVisible(WindowInsetsCompat.Type.ime()) != true && !keyboardIsWanted()
            }
            window = name
            ready(first)
        }
    }

    @Test
    fun typingWindowsKeepTheirButtonsAboveTheKeyboard() {
        val windows = TypingWindows()
        windows.open("profile", "Display name")
        staysAboveKeyboard("Display name", "Save", "Cancel")
        shot("keyboard-profile")
        windows.open("private", "Private note")
        staysAboveKeyboard("Private note", "Close")
        shot("keyboard-private")
        windows.open("color", "Color code")
        staysAboveKeyboard("Color code", "Use color", "Cancel")
        shot("keyboard-color")
        windows.open("phone", "Add a phone number")
        tap("Add a phone number")
        ready("Phone number")
        staysAboveKeyboard("Phone number", "Save on this phone", "Cancel")
        shot("keyboard-phone")
        windows.open("early", "Custom")
        tap("Custom")
        ready("Minutes")
        staysAboveKeyboard("Minutes", "Apply", "Cancel")
        windows.open("form", "Group name")
        staysAboveKeyboard("Group name", "Review", "Cancel")
        windows.open("filter", "Alarm name")
        staysAboveKeyboard("Alarm name", "Apply filters", "Show all")
        shot("keyboard-filter")
        windows.open("category", "Category name")
        staysAboveKeyboard("Category name", "Save category", "Cancel")
        shot("keyboard-category")
    }

    /** These windows are taller than the card people see, so they tell the two apart themselves. */
    @Test
    fun onlyATapBesideTheCardClosesATypingWindow() {
        val windows = TypingWindows()
        val dp = ui.activity.resources.displayMetrics.density
        fun open(name: String, title: String): SemanticsNode {
            windows.open(name, title)
            return ui.onNodeWithText(title).fetchSemanticsNode()
        }
        fun SemanticsNode.middle() = positionOnScreen + size.center.toOffset()
        // The card begins 24 dp above its title.
        val color = open("color", "Pick a color")
        val above = color.middle().copy(y = color.positionOnScreen.y - 36 * dp)
        touch(color.middle())
        assertFalse("A tap on the card closed its window", windows.closed)
        touch(above, color.middle())
        assertFalse("A swipe onto the card closed its window", windows.closed)
        touch(above, color.middle(), above)
        assertFalse("A swipe onto the card and back closed its window", windows.closed)
        touch(above)
        waitFor { windows.closed }
        // This one is as wide as the screen, with a card that begins 24 dp left of its title.
        val filter = open("filter", "Filter alarms")
        touch(filter.middle())
        assertFalse("A tap on the wide card closed its window", windows.closed)
        touch(filter.middle().copy(x = filter.positionOnScreen.x - 32 * dp))
        waitFor { windows.closed }
    }

    /** A finger on the screen. Android decides which window gets it. */
    private fun touch(from: Offset, to: Offset = from, end: Offset = to) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, at: Offset) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, at.x, at.y, 0)
            InstrumentationRegistry.getInstrumentation().sendPointerSync(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, from)
        if (to != from) send(MotionEvent.ACTION_MOVE, to)
        if (end != to) send(MotionEvent.ACTION_MOVE, end)
        send(MotionEvent.ACTION_UP, end)
        ui.waitForIdle()
    }

    private fun appears(what: String, substring: Boolean = false, timeout: Long = 10000) {
        ui.waitUntil(timeout) {
            ui.onAllNodesWithText(what, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
