package app.timebox.cases

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.alarm.Sounds
import app.timebox.data.AppDatabase
import app.timebox.data.GateStage
import app.timebox.data.Repository
import app.timebox.data.SessionEntity
import app.timebox.export.BackupService
import app.timebox.logic.BackupKind
import app.timebox.logic.BackupRules
import app.timebox.logic.SoundChoice
import app.timebox.logic.SoundRules
import app.timebox.ui.SessionView
import app.timebox.ui.sessionView
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

/** Restore checks that the tables do not cover. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class RestoreExtrasTest {
    private val now = BackupWorld.t("2026-12-09T10:00")

    private fun <T> world(block: suspend (BackupWorld) -> T): T {
        val w = BackupWorld()
        try {
            return runBlocking { block(w) }
        } finally {
            w.close()
        }
    }

    /**
     * Writes the database copy of the example records to build/fixtures. The
     * committed copy in src/test/resources/backup/timebox-v1.db was made this
     * way once and is not made again: it is the backup of database version 1.
     */
    @Test
    fun writeVersionOneFixture(): Unit = world { w ->
        w.seed()
        val out = File("build/fixtures/timebox-v1.db")
        out.parentFile!!.mkdirs()
        out.writeBytes(w.databaseCopy())
    }

    /** The committed version 1 database restores to exactly its rows. */
    @Test
    fun versionOneBackupRestoresEveryRow(): Unit = world { w ->
        val stream = javaClass.classLoader!!.getResourceAsStream("backup/timebox-v1.db")
        assertNotNull("src/test/resources/backup/timebox-v1.db is missing: commit build/fixtures/timebox-v1.db from writeVersionOneFixture", stream)
        val bytes = stream!!.use { it.readBytes() }
        val header = java.nio.ByteBuffer.wrap(bytes, 60, 4).int
        assertEquals(1, header)

        val copy = File(w.dir, "fixture.db").apply { writeBytes(bytes) }
        val room = AppDatabase.open(w.context, copy.absolutePath)
        val expected = try {
            Repository.Snapshot(room.categories().all(), room.days().all(), room.sessions().everything(), room.alarmRecords().all())
        } finally {
            room.close()
        }
        assertTrue(expected.categories.any { !it.onHome })
        assertTrue(expected.sessions.any { it.status == "skipped" })
        assertTrue(expected.days.any { it.bedtimeFilledAt != null })
        assertTrue(expected.alarmRecords.isNotEmpty())

        w.seedOther()
        val accepted = w.accepted(bytes)
        assertEquals(BackupKind.DATABASE, accepted.kind)
        assertEquals(1, accepted.dbVersion)
        assertEquals(BackupRules.RESTORED, w.service.restore(accepted, now))
        assertEquals(expected, w.rows())
    }

    private suspend fun backupWith(source: BackupWorld, status: String): ByteArray {
        source.seed()
        source.db.sessions().insert(
            SessionEntity(
                categoryId = 2, lengthMinutes = 60, startAt = BackupWorld.t("2026-12-09T09:30"),
                scheduledAt = BackupWorld.t("2026-12-09T10:30"), status = status,
            ),
        )
        return source.fullBackup(BackupWorld.t("2026-12-09T09:40"))
    }

    /** After a restore with a timing session the timer shows; with one waiting for answers, the answer page. */
    @Test
    fun restoredSessionOpensItsScreen() {
        for ((status, view) in listOf("timing" to SessionView.TIMING, "time_up_unanswered" to SessionView.ANSWER)) {
            world { source ->
                val zip = backupWith(source, status)
                world { w ->
                    w.seedOther()
                    assertEquals(BackupRules.RESTORED, w.service.restore(w.accepted(zip), now))
                    val active = w.db.sessions().observeActive().first()
                    assertNotNull(active)
                    assertEquals(status, view, sessionView(active!!, now, sawTiming = false))
                    val gate = w.settings.current().gateStage
                    assertTrue(gate == GateStage.DONE || gate == GateStage.SKIPPED)
                }
            }
        }
    }

    /** Checking a file and then cancelling saves nothing and changes nothing. */
    @Test
    fun cancelLeavesNoFileAndNoChange(): Unit = world { w ->
        val zip = world { source ->
            source.seed()
            source.fullBackup(now)
        }
        w.seedOther()
        val rows = w.rows()
        val values = w.settings.current()
        assertTrue(w.inspect(zip) is BackupService.Inspection.Accepted)
        assertEquals(emptyList<String>(), w.downloads.names(BackupRules.FOLDER).filter { it.startsWith("時間盒還原前-") })
        assertEquals(emptyList<String>(), w.downloads.names(""))
        assertEquals(rows, w.rows())
        assertEquals(values, w.settings.current())
    }

    /** The custom sound copies on this phone stay after a restore, whatever sound the backup chose. */
    @Test
    fun restoreKeepsCustomSounds(): Unit = world { w ->
        val files = Sounds.files(w.context)
        val added = files.add("木魚.ogg", ByteArrayInputStream(ByteArray(128) { 1 })) { true }!!
        w.settings.setSound(SoundRules.encode(SoundChoice.Custom(added.id, added.name)))
        val zip = world { source ->
            source.seed()
            source.fullBackup(now)
        }
        w.seedOther()
        assertEquals(BackupRules.RESTORED, w.service.restore(w.accepted(zip), now))
        assertEquals(listOf(added.id to added.name), files.list().map { it.id to it.name })
        assertTrue(files.file(added.id)!!.readBytes().contentEquals(ByteArray(128) { 1 }))
        files.delete(added.id)
    }
}
