package app.bridgealarm

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Event
import java.time.Instant
import java.time.MonthDay
import java.time.ZoneId
import java.time.ZoneOffset

/** The source id of the birthdays in the phone's contacts, listed like a calendar. */
internal const val CONTACT_BIRTHDAYS = "contacts:birthdays"

internal data class ContactBirthday(val key: String, val name: String, val day: MonthDay)

private val BIRTHDAY = Regex("""(?:\d{4}-?|--)(\d{2})-?(\d{2})""")

/** Contacts store "1990-12-26", "--12-26" or the same without dashes. */
internal fun parseBirthday(text: String): MonthDay? {
    val match = BIRTHDAY.matchEntire(text.trim().substringBefore('T')) ?: return null
    val (month, day) = match.destructured
    return runCatching { MonthDay.of(month.toInt(), day.toInt()) }.getOrNull()
}

/**
 * The next birthdays as all-day dates, encoded like Android's calendar (UTC midnight), so the
 * calendar rules apply to them unchanged. A leap-day birthday falls on 28 February otherwise.
 */
internal fun birthdayEvents(
    people: List<ContactBirthday>,
    now: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): List<Occurrence> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val last = today.plusDays(45)
    return people
        .distinctBy { it.key to it.day }
        .flatMap { person ->
            listOf(today.year, today.year + 1)
                .map { person.day.atYear(it) }
                .filter { it in today..last }
                .map { date ->
                    val start = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    Occurrence(
                        digest("birthday\u0000" + person.key),
                        start,
                        tr("${person.name}'s birthday", "Cumpleaños de ${person.name}"),
                        start,
                        allDay = true,
                    )
                }
        }
}

/** Reads names and birthdays on this phone. Nothing is written or sent anywhere. */
private fun ContentResolver.birthdays(): List<ContactBirthday> {
    val rows =
        checkNotNull(
            query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    ContactsContract.Data.LOOKUP_KEY,
                    ContactsContract.Data.DISPLAY_NAME_PRIMARY,
                    Event.START_DATE,
                ),
                "${ContactsContract.Data.MIMETYPE} = ? AND ${Event.TYPE} = ?",
                arrayOf(Event.CONTENT_ITEM_TYPE, Event.TYPE_BIRTHDAY.toString()),
                null,
            ),
        )
    return rows.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val key = cursor.getString(0) ?: continue
                val name = cursor.getString(1)?.trim().orEmpty()
                val day = parseBirthday(cursor.getString(2).orEmpty()) ?: continue
                if (name.isNotEmpty()) add(ContactBirthday(key, name, day))
            }
        }
    }
}

private fun birthdayCalendar() =
    CalendarChoice(
        CONTACT_BIRTHDAYS,
        -1L,
        tr("Birthdays from contacts", "Cumpleaños de contactos"),
        tr("This phone", "Este teléfono"),
        sync = true,
        primary = false,
        deviceOnly = true,
        accountTypeBucket = AccountTypeBucket.LOCAL,
    )

/** Either permission lets something be read into the schedule. */
internal fun Context.canReadFeeds() =
    has(Manifest.permission.READ_CALENDAR) || has(Manifest.permission.READ_CONTACTS)

/** The calendars on this phone, plus contact birthdays when Contacts access is allowed. */
internal class PhoneFeed(private val app: Context) : InventoryFeed {
    private val calendars = CalendarFeed(app.contentResolver)

    override fun choices() = inventory().choices

    override fun inventory(): CalendarInventory {
        val found =
            if (app.has(Manifest.permission.READ_CALENDAR)) calendars.inventory()
            else CalendarInventory(emptyList())
        return if (app.has(Manifest.permission.READ_CONTACTS))
            found.copy(choices = found.choices + birthdayCalendar())
        else found
    }

    override fun read(calendar: CalendarChoice, now: Long, previous: List<Alarm>): CalendarScan =
        if (calendar.id != CONTACT_BIRTHDAYS) calendars.read(calendar, now, previous)
        else CalendarScan(birthdayEvents(app.contentResolver.birthdays(), now))
}

/** 9:00 on the day, with a simple dismiss. Both can be changed on the calendar's row. */
internal fun birthdaySource() =
    Source(CONTACT_BIRTHDAYS, Mode.TIMED, 0, Task.SIMPLE, allDayMinutes = 9 * 60)
