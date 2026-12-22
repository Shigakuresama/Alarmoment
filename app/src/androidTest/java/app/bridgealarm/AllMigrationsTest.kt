package app.bridgealarm

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Exercise the production migration chain without opening or replacing anyone's alarms. */
class AllMigrationsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = instrumentation.targetContext.createDeviceProtectedStorageContext()

    @Test
    fun saveAlarmResponsesDurably() {
        val name = "bridge-durability-${UUID.randomUUID()}.db"
        try {
            val db = Store.open(device, name)
            try {
                val connection = db.openHelper.writableDatabase
                val mode =
                    connection.query("PRAGMA synchronous").use {
                        check(it.moveToFirst())
                        it.getInt(0)
                    }
                assertTrue("Expected FULL or stronger durability, got $mode", mode >= 2)
                db.records()
                    .put(Alarm("test", "Example", 123456L, Task.PHRASE, state = State.RINGING))
                db.records().put(checkNotNull(db.records().get("test")).copy(state = State.DONE))
            } finally {
                db.close()
            }
            val reopened = Store.open(device, name)
            try {
                assertEquals(State.DONE, reopened.records().get("test")?.state)
            } finally {
                reopened.close()
            }
        } finally {
            device.deleteDatabase(name)
        }
    }

    @Test fun completedTodayOnALongSunday() = keepAnswersFrom("2026-11-01")

    @Test fun anAlarmAnsweredAfterMidnightBelongsToTheNewDay() = keepAnswersFrom("2026-07-22")

    private fun keepAnswersFrom(day: String) {
        val zone = ZoneId.of("America/Los_Angeles")
        val today = LocalDate.parse(day)
        val midnight = today.atStartOfDay(zone)
        val tomorrow = today.plusDays(1).atStartOfDay(zone)
        val answered = midnight.plusMinutes(5).toInstant().toEpochMilli()
        val now = tomorrow.minusMinutes(1).toInstant().toEpochMilli()
        val next = tomorrow.plusMinutes(5).toInstant().toEpochMilli()
        val once =
            Alarm(
                "once",
                "Read",
                midnight.minusMinutes(2).toInstant().toEpochMilli(),
                Task.MATH,
                state = State.DONE,
                completedAt = answered,
            )
        val daily =
            Alarm(
                "daily",
                "Run",
                next,
                Task.MATH,
                clock = "00:05",
                days = 127,
                daily = true,
                state = State.ARMED,
                completedAt = answered,
            )
        val dbName = "bridge-history-${UUID.randomUUID()}.db"
        try {
            val db = Store.open(device, dbName)
            try {
                val alarms = db.records()
                alarms.put(once)
                alarms.put(daily)
                alarms.put(once.copy(id = "older", completedAt = 0L))
                alarms.expireHistory(now, zone)
                assertEquals("Daily completion lost on $day", daily, alarms.get(daily.id))
                assertEquals("Midnight answer lost on $day", once, alarms.get(once.id))
                assertNull(alarms.get("older"))
                alarms.expireHistory(next + 1, zone)
                assertEquals(daily.copy(completedAt = 0L), alarms.get(daily.id))
                assertNull(alarms.get(once.id))
            } finally {
                db.close()
            }
        } finally {
            device.deleteDatabase(dbName)
        }
    }

    @Test fun schema1() = upgrade(1)

    @Test fun schema2() = upgrade(2)

    @Test fun schema3() = upgrade(3)

    @Test fun schema4() = upgrade(4)

    @Test fun schema5() = upgrade(5)

    @Test fun schema6() = upgrade(6)

    @Test fun schema7() = upgrade(7)

    @Test fun schema8() = upgrade(8)

    @Test fun schema9() = upgrade(9)

    @Test fun schema10() = upgrade(10)

    @Test fun schema11() = upgrade(11)

    @Test fun schema12() = upgrade(12)

    @Test fun schema13() = upgrade(13)

    @Test fun schema14() = upgrade(14)

    private fun upgrade(version: Int) {
        // The first exported schema is v2. Its only addition over v1 was the armed timestamp.
        val file = "app.bridgealarm.Store/${maxOf(2,version)}.json"
        val schema =
            instrumentation.context.assets.open(file).bufferedReader().use {
                JSONObject(it.readText()).getJSONObject("database").getJSONArray("entities")
            }
        val name = "bridge-migration-${UUID.randomUUID()}.db"
        val preserved = "My saved answer " + "x".repeat(70)
        val whenDue = 1797600000000L
        try {
            device.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                for (i in 0 until schema.length()) {
                    val table = schema.getJSONObject(i)
                    val id = table.getString("tableName")
                    fun sql(raw: String) = raw.replace("\${TABLE_NAME}", id)
                    var create = sql(table.getString("createSql"))
                    if (version == 1)
                        create = create.replace("`armed` INTEGER NOT NULL DEFAULT 0, ", "")
                    db.execSQL(create)
                    val indices = table.optJSONArray("indices") ?: continue
                    for (j in 0 until indices.length()) db.execSQL(
                        sql(indices.getJSONObject(j).getString("createSql")),
                    )
                }
                // Version 10 already stores the advance in seconds.
                val scale = if (version >= 10) 60 else 1
                db.execSQL(
                    "INSERT INTO Source (id,mode,lead,task) VALUES('work','PREFIX',?,'CODE')",
                    arrayOf<Any>(10 * scale),
                )
                db.execSQL(
                    "INSERT INTO Alarm (id,title,start,task,source,event,slot,lead,fire,state,custom,daily,clock,detected,phrase) " +
                        "VALUES('early','Walk',?,'PHRASE','','',0,0,?,'ARMED',0,1,'08:10',1,?)",
                    arrayOf<Any>(whenDue, whenDue, preserved),
                )
                db.execSQL(
                    "INSERT INTO Alarm (id,title,start,task,source,event,slot,lead,fire,state,custom,daily,clock,detected,phrase) " +
                        "VALUES('appointment','Meeting',?,'CODE','work','sample',0,?,?,'ARMED',1,0,'',1,'Ready')",
                    arrayOf<Any>(whenDue, 15 * scale, whenDue - 900_000L),
                )
                if (version >= 4) db.execSQL("UPDATE Alarm SET days=127,snoozes=1")
                if (version >= 6) db.execSQL("UPDATE Alarm SET sound='bell',skippedDay=221")
                db.version = version
            }
            val current = Store.open(device, name)
            try {
                val records = current.records()
                val row = checkNotNull(records.get("early"))
                current.openHelper.writableDatabase.query("PRAGMA synchronous").use {
                    assertTrue(it.moveToFirst())
                    assertEquals(2, it.getInt(0))
                }
                assertEquals(0, row.hours)
                assertEquals(-1, row.pickedMinute)
                assertEquals(State.ARMED, row.state)
                assertEquals(whenDue, row.fire)
                assertEquals(0L, row.scheduledDay)
                assertEquals("", row.categoryId)
                assertEquals(0L, row.completedAt)
                // Version 11: nothing is paused and no wake-up check is turned on by an update.
                assertEquals(0L, row.pausedUntil)
                assertFalse(row.awakeCheck)
                // Version 12: an update never locks edits or turns on strict accountability.
                assertEquals(0, row.lockEditsMinutes)
                assertFalse(row.strictAccountability)
                assertFalse(row.editsLocked(whenDue - 1))
                assertEquals(127, row.days)
                assertEquals("08:10", row.clock)
                assertEquals(ManualPhrase.FIXED, row.phraseMode)
                assertEquals(preserved, row.phrase)
                assertEquals(if (version >= 4) 1 else 0, row.snoozes)
                if (version >= 6) {
                    assertEquals("bell", row.sound)
                    assertEquals(221L, row.skippedDay)
                }
                val feed = records.sources().single()
                assertEquals("", row.after)
                assertEquals("", feed.after)
                assertEquals(-1, feed.allDayMinutes)
                assertEquals(Mode.PREFIX, feed.mode)
                assertEquals(600, feed.leadSeconds)
                val appointment = checkNotNull(records.get("appointment"))
                assertEquals(900, appointment.leadSeconds)
                assertEquals(0, appointment.lockEditsMinutes)
                assertFalse(appointment.strictAccountability)
                assertEquals(whenDue - 900_000L, appointment.fire)
                assertEquals(0, row.leadSeconds)
                assertNull(feed.prefix)
                assertTrue(feed.acceptsTitle("Bridge Alarm: Call"))
                assertTrue(feed.acceptsTitle("Alarma Reto: Trabajo"))
                assertTrue(records.categories().isEmpty() && records.links().isEmpty())
            } finally {
                current.close()
            }
        } finally {
            device.deleteDatabase(name)
        }
    }
}
