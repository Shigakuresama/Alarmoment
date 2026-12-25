package app.bridgealarm

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.time.Instant
import java.time.ZoneId

internal fun Records.expireHistory(now: Long, zone: ZoneId = ZoneId.systemDefault()) {
    // The answer can fall on a different date than the alarm. A local day can also last 25 hours.
    val before = now - 86_400_000L
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val midnight = today.atStartOfDay(zone).toInstant().toEpochMilli()
    val completedBefore = minOf(before, midnight)
    prune(before, completedBefore)
    forgetCompletions(completedBefore)
}

@Dao
interface Records {
    @Query("SELECT * FROM Category ORDER BY name COLLATE NOCASE, id")
    fun categories(): List<Category>

    @Query("SELECT * FROM CategoryLink") fun links(): List<CategoryLink>

    @Upsert fun put(c: Category)

    @Upsert fun put(l: CategoryLink)

    @Query("DELETE FROM Category WHERE id=:id") fun deleteCategory(id: String)

    @Query("UPDATE Alarm SET categoryId = '' WHERE categoryId = :id") fun ungroupAlarms(id: String)

    @Query("UPDATE Alarm SET categoryId = :category WHERE id = :id AND source = ''")
    fun group(id: String, category: String)

    @Query("UPDATE Alarm SET categoryId = '' WHERE id = :id AND categoryId = :category")
    fun ungroup(id: String, category: String)

    @Query("UPDATE Alarm SET completedAt = 0 WHERE completedAt > 0 AND completedAt < :before")
    fun forgetCompletions(before: Long)

    @Query("DELETE FROM CategoryLink WHERE category=:id") fun detachCategory(id: String)

    @Query("DELETE FROM CategoryLink WHERE source=:source") fun unassign(source: String)

    @Query("SELECT * FROM Alarm ORDER BY fire, id") fun alarms(): List<Alarm>

    @Query("SELECT * FROM Alarm WHERE id=:id") fun get(id: String): Alarm?

    @Query("SELECT * FROM Source") fun sources(): List<Source>

    @Upsert fun put(a: Alarm)

    @Upsert fun put(s: Source)

    @Delete fun remove(a: Alarm)

    @Delete fun remove(s: Source)

    @Query(
        "DELETE FROM Alarm WHERE fire < :before AND completedAt < :completedBefore " +
            "AND (stopped=0 OR source='') AND state IN ('DONE','SKIP','CANCELLED','MISSED')",
    )
    fun prune(before: Long, completedBefore: Long)
}

@Database(
    entities = [Alarm::class, Source::class, Category::class, CategoryLink::class],
    version = 15,
)
abstract class Store : RoomDatabase() {
    abstract fun records(): Records

    companion object {
        val migration =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE Alarm ADD COLUMN armed INTEGER NOT NULL DEFAULT 0")
                }
            }
        val calendarIdentity =
            object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE Alarm ADD COLUMN series TEXT NOT NULL DEFAULT ''")
                    db.execSQL(
                        "ALTER TABLE Alarm ADD COLUMN missingSince INTEGER NOT NULL DEFAULT 0",
                    )
                    db.execSQL("ALTER TABLE Alarm ADD COLUMN rowId INTEGER NOT NULL DEFAULT 0")
                }
            }

        val repeats =
            object : Migration(3, 4) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE Alarm ADD COLUMN snoozes INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("ALTER TABLE Alarm ADD COLUMN days INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("UPDATE Alarm SET days=127 WHERE daily=1")
                }
            }

        val calendarPhrases =
            object : Migration(4, 5) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE Source ADD COLUMN phraseStyle TEXT NOT NULL DEFAULT 'CALENDAR'",
                    )
                    db.execSQL(
                        "ALTER TABLE Source ADD COLUMN customPhrase TEXT NOT NULL DEFAULT ''",
                    )
                    db.execSQL("ALTER TABLE Alarm ADD COLUMN transfer TEXT NOT NULL DEFAULT ''")
                }
            }

        val playback =
            object : Migration(5, 6) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE Source ADD COLUMN sound TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE Alarm ADD COLUMN sound TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE Alarm ADD COLUMN skippedDay INTEGER NOT NULL DEFAULT 0")
                }
            }

        val personal =
            object : Migration(6, 7) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE Source ADD COLUMN prefix TEXT")
                    db.execSQL(
                        "ALTER TABLE Alarm ADD COLUMN phraseMode TEXT NOT NULL DEFAULT 'FIXED'",
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS Category (id TEXT NOT NULL, name TEXT NOT NULL, tone INTEGER NOT NULL, glyph TEXT NOT NULL, PRIMARY KEY(id))",
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS CategoryLink (source TEXT NOT NULL, category TEXT NOT NULL, PRIMARY KEY(source))",
                    )
                }
            }

        val datedAlarms =
            object : Migration(7, 8) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE Alarm ADD COLUMN scheduledDay INTEGER NOT NULL DEFAULT 0",
                    )
                }
            }

        private val personalCategories =
            object : Migration(8, 9) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE Alarm ADD COLUMN categoryId TEXT NOT NULL DEFAULT ''")
                    db.execSQL(
                        "ALTER TABLE Alarm ADD COLUMN completedAt INTEGER NOT NULL DEFAULT 0",
                    )
                }
            }

        // Keep the legacy column name for Android 9 SQLite. The migration runs just once.
        // The absolute event, alarm and snooze instants remain unchanged.
        private val preciseAlarms =
            object : Migration(9, 10) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("UPDATE Source SET lead = lead * 60")
                    db.execSQL("UPDATE Alarm SET lead = lead * 60")
                }
            }

        // A pause date and the optional wake-up check. Existing alarms keep ringing as before.
        private val pauseAndCheck =
            object : Migration(10, 11) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE Alarm ADD COLUMN pausedUntil INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("ALTER TABLE Alarm ADD COLUMN awakeCheck INTEGER NOT NULL DEFAULT 0")
                }
            }

        // Edit locks and strict accountability start off for every existing alarm.
        private val editLocks =
            object : Migration(11, 12) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE Alarm ADD COLUMN lockEditsMinutes INTEGER NOT NULL DEFAULT 0",
                    )
                    db.execSQL(
                        "ALTER TABLE Alarm ADD COLUMN strictAccountability INTEGER NOT NULL DEFAULT 0",
                    )
                }
            }

        val MIGRATION_12_13 =
            object : Migration(12, 13) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE Source ADD COLUMN allDayMinutes INTEGER NOT NULL DEFAULT -1",
                    )
                }
            }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (name in listOf("anchor", "hours", "endDay", "ticks", "spanEnd", "followSpan", "bypassQuiet", "skipFire")) {
                    db.execSQL("ALTER TABLE Alarm ADD COLUMN $name INTEGER NOT NULL DEFAULT 0")
                }
                db.execSQL("ALTER TABLE Alarm ADD COLUMN pickedMinute INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE Alarm ADD COLUMN stopped INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Alarm ADD COLUMN `after` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE Source ADD COLUMN `after` TEXT NOT NULL DEFAULT ''")
            }
        }

        // Alarm responses must survive a sudden restart. The default WAL mode may leave
        // acknowledged changes in memory until its next checkpoint. On older Android
        // use one connection so the same durability setting covers every write.
        private val durableWrites =
            object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    val sql = "PRAGMA synchronous = FULL"
                    if (db.isExecPerConnectionSQLSupported)
                        db.execPerConnectionSQL(sql, emptyArray())
                    else db.execSQL(sql)
                }
            }

        fun open(context: Context, name: String = "bridge.db") =
            Room.databaseBuilder(context, Store::class.java, name)
                .apply {
                    if (android.os.Build.VERSION.SDK_INT < 30)
                        setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                }
                .addCallback(durableWrites)
                .addMigrations(
                    migration,
                    calendarIdentity,
                    repeats,
                    calendarPhrases,
                    playback,
                    personal,
                    datedAlarms,
                    personalCategories,
                    preciseAlarms,
                    pauseAndCheck,
                    editLocks,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                )
                .build()
    }
}
