package app.timebox.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.timebox.log.EventLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.ZoneId

/**
 * Database upgrades. Each new version adds a case that creates the previous
 * version from its exported schema, fills it with sample rows, and runs the
 * migration with validation. The first case also checks that a database built
 * from the exported version-1 schema opens with the current code and keeps its rows.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class MigrationTest {
    private val name = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun version1SchemaOpensWithSampleWeeks() {
        val day = 24 * 3600_000L
        val start = 1_800_000_000_000L
        helper.createDatabase(name, 1).use { db ->
            db.execSQL("INSERT INTO category (id, name, nameKey, color, note, position, onHome, isDefault) VALUES (1, '被動娛樂', '被動娛樂', -14320160, NULL, 0, 1, 1)")
            for (i in 0 until 21) {
                val t = start + i * day
                db.execSQL(
                    "INSERT INTO session (categoryId, lengthMinutes, startAt, scheduledAt, status, firedAt, endAt, endMethod, q1, q2, isTest) " +
                        "VALUES (1, 90, $t, ${t + 5_400_000}, 'recorded', ${t + 5_400_000}, ${t + 5_700_000}, 'answer', 'yes', 'no', 0)",
                )
            }
        }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppDatabase.MIGRATIONS)
            .build()
        try {
            val repo = Repository(db, EventLog(File.createTempFile("log", ".jsonl")), { ZoneId.of("Asia/Taipei") })
            runBlocking {
                repo.initialize(start + 22 * day)
                assertEquals(1, db.categories().all().size)
                assertEquals("recorded", db.sessions().latest()?.status)
            }
        } finally {
            db.close()
        }
    }

    /** Version 2 adds day.smallThing; the old bedtime answers stay and the new one is empty. */
    @Test
    fun version1To2AddsSmallThing() {
        val name2 = "migration-1-2.db"
        helper.createDatabase(name2, 1).use { db ->
            db.execSQL(
                "INSERT INTO day (date, startAt, endAt, endReason, sleep, meals, duties, bedtimeNote, bedtimeFilledAt) " +
                    "VALUES ('2026-12-08', 1000, 2000, 'filled', 'yes', 'no', 'yes', 'abc', 2000)",
            )
        }
        helper.runMigrationsAndValidate(name2, 2, true, AppDatabase.MIGRATION_1_2).use { db ->
            db.query("SELECT sleep, meals, duties, bedtimeNote, smallThing FROM day WHERE date = '2026-12-08'").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals("yes", c.getString(0))
                assertEquals("no", c.getString(1))
                assertEquals("yes", c.getString(2))
                assertEquals("abc", c.getString(3))
                assertEquals(true, c.isNull(4))
            }
            db.execSQL("UPDATE day SET smallThing = 'yes' WHERE date = '2026-12-08'")
        }
    }
}
