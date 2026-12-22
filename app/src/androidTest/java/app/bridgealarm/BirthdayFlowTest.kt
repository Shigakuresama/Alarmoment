package app.bridgealarm

import android.Manifest
import android.app.job.JobScheduler
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import androidx.compose.ui.test.*
import androidx.core.content.edit
import androidx.test.platform.app.InstrumentationRegistry
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

/** Only this isolated fixture writes a contact. The app has read access only. */
class BirthdayFlowTest : ToolFlow() {
    private fun <T> withContactWrite(block: () -> T): T {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.adoptShellPermissionIdentity(Manifest.permission.WRITE_CONTACTS)
        try {
            return block()
        } finally {
            automation.dropShellPermissionIdentity()
        }
    }

    private fun addContact(name: String, birthday: String): Long = withContactWrite {
        fun row(type: String) =
            ContentProviderOperation.newInsert(Data.CONTENT_URI)
                .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                .withValue(Data.MIMETYPE, type)
        val made =
            ui.activity.contentResolver.applyBatch(
                ContactsContract.AUTHORITY,
                arrayListOf(
                    ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                        .withValue(RawContacts.ACCOUNT_TYPE, null)
                        .withValue(RawContacts.ACCOUNT_NAME, null)
                        .build(),
                    row(StructuredName.CONTENT_ITEM_TYPE)
                        .withValue(StructuredName.DISPLAY_NAME, name)
                        .build(),
                    row(Event.CONTENT_ITEM_TYPE)
                        .withValue(Event.START_DATE, birthday)
                        .withValue(Event.TYPE, Event.TYPE_BIRTHDAY)
                        .build(),
                ),
            )
        ContentUris.parseId(checkNotNull(made[0].uri))
    }

    private fun removeContact(id: Long) = withContactWrite {
        ui.activity.contentResolver.delete(
            ContentUris.withAppendedId(RawContacts.CONTENT_URI, id)
                .buildUpon()
                .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
                .build(),
            null,
            null,
        )
    }

    private fun birthdays() = engine.data.value.alarms.filter { it.source == CONTACT_BIRTHDAYS }

    @Test
    fun allowingContactsLaterStartsWatchingThem() {
        skipGuide()
        assertTrue(ui.activity.has(Manifest.permission.READ_CALENDAR))
        assertFalse(ui.activity.has(Manifest.permission.READ_CONTACTS))
        val jobs = ui.activity.getSystemService(JobScheduler::class.java)
        // What the waiting background job wakes up for.
        fun watched() =
            jobs.allPendingJobs.flatMap { it.triggerContentUris?.toList().orEmpty() }.map { it.uri }
        engine.connect(birthdaySource())
        try {
            waitFor {
                CalendarContract.CONTENT_URI in watched() &&
                    ContactsContract.AUTHORITY_URI !in watched()
            }
            InstrumentationRegistry.getInstrumentation()
                .uiAutomation
                .grantRuntimePermission(ui.activity.packageName, Manifest.permission.READ_CONTACTS)
            engine.refresh()
            waitFor { ContactsContract.AUTHORITY_URI in watched() }
        } finally {
            engine.data.value.sources
                .filter { it.id == CONTACT_BIRTHDAYS }
                .forEach { engine.disconnect(it) }
        }
    }

    @Test
    fun hiddenBirthdaysStayHiddenWithoutCalendarAccess() {
        skipGuide()
        assertTrue(ui.activity.has(Manifest.permission.READ_CONTACTS))
        assertFalse(ui.activity.has(Manifest.permission.READ_CALENDAR))
        engine.connect(birthdaySource())
        try {
            waitFor { engine.data.value.choices.any { it.id == CONTACT_BIRTHDAYS } }
            engine.prefs.edit(commit = true) {
                putStringSet(HIDDEN_CALENDARS, setOf(CONTACT_BIRTHDAYS))
            }
            ui.activityRule.scenario.recreate()
            tab("Calendars")
            reveal(hasText("Hidden · 1"))
            ui.onNodeWithText("Birthdays from contacts").assertDoesNotExist()
            shot("birthdays-hidden")
        } finally {
            engine.prefs.edit(commit = true) { remove(HIDDEN_CALENDARS) }
            engine.data.value.sources
                .filter { it.id == CONTACT_BIRTHDAYS }
                .forEach { engine.disconnect(it) }
        }
    }

    @Test
    fun birthdayAlarmsCanBeTurnedOffWithoutContactsAccess() {
        skipGuide()
        assertFalse(ui.activity.has(Manifest.permission.READ_CONTACTS))
        engine.connect(birthdaySource())
        try {
            waitFor { engine.data.value.sources.any { it.id == CONTACT_BIRTHDAYS } }
            tab("Calendars")
            reveal(hasText("Turn off birthday alarms"))
            shot("birthdays-turn-off")
            tap("Turn off birthday alarms")
            ready("Disconnect calendar?")
            tap("Disconnect")
            waitFor { engine.data.value.sources.none { it.id == CONTACT_BIRTHDAYS } }
        } finally {
            engine.data.value.sources
                .filter { it.id == CONTACT_BIRTHDAYS }
                .forEach { engine.disconnect(it) }
        }
    }

    @Test
    fun birthdaysFromContactsRingWithoutCalendarAccess() {
        skipGuide()
        assertTrue(ui.activity.has(Manifest.permission.READ_CONTACTS))
        assertFalse(ui.activity.has(Manifest.permission.READ_CALENDAR))
        val soon = LocalDate.now().plusDays(3)
        val id =
            addContact("Robin Rivera", "--%02d-%02d".format(soon.monthValue, soon.dayOfMonth))
        try {
            tab("Calendars")
            reveal(hasText("Birthday alarms"))
            choose("Birthday alarms")
            ready("Turn on birthday alarms")
            shot("birthdays-turn-on")
            tap("Turn on birthday alarms")
            waitFor { birthdays().any { it.state == State.ARMED } }
            val alarm = birthdays().single()
            assertEquals("Robin Rivera's birthday", alarm.title)
            assertEquals(Task.SIMPLE, alarm.task)
            val fire = Instant.ofEpochMilli(alarm.fire).atZone(ZoneId.systemDefault())
            assertEquals(soon, fire.toLocalDate())
            assertEquals(9, fire.hour)
            assertEquals(0, fire.minute)
            ready("Birthday alarms are on")
            shot("birthdays-on")
        } finally {
            engine.data.value.sources
                .filter { it.id == CONTACT_BIRTHDAYS }
                .forEach { engine.disconnect(it) }
            waitFor { birthdays().isEmpty() }
            removeContact(id)
        }
    }
}
