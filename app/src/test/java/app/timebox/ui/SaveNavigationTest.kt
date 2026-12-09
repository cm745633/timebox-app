package app.timebox.ui

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.TimeboxApp
import app.timebox.data.Repository
import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.Mark
import app.timebox.logic.Question
import app.timebox.logic.SegmentEdit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Saving goes back to the page it came from, through the view model. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SaveNavigationTest {
    private val app = ApplicationProvider.getApplicationContext<TimeboxApp>()

    /** Runs the main looper until [done], for up to 10 seconds. */
    private fun idleUntil(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < end) { "timed out: $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun today(): LocalDate = runBlocking {
        app.repo.initialize(System.currentTimeMillis())
        app.repo.today(System.currentTimeMillis()).date
    }

    @Test
    fun savingASegmentReturnsToTheRecordPageItWasOpenedFrom() {
        val date = today()
        val (id, other) = runBlocking {
            val categories = app.db.categories().all()
            val t = System.currentTimeMillis()
            val id = (app.repo.start(categories[0].id, 30, t) as Repository.StartResult.Started).session.id
            app.repo.stop(id, t + 2)
            app.repo.answer(id, Question.Q1, Mark.YES, t + 3)
            app.repo.save(id)
            id to categories[1].id
        }
        Thread.sleep(10)
        val vm = MainViewModel(app)
        vm.selectTab(Tab.WEEK)
        vm.openRecord(date)
        vm.openEditor(id)
        val draft = runBlocking { SegmentEdit.draft(app.repo.get(id)!!.toSession()) }.copy(categoryId = other)

        vm.saveSegment(id, draft)
        idleUntil("editor closed") { vm.nav.value.editing == null }

        assertEquals(Tab.WEEK, vm.nav.value.tab)
        assertEquals(date, vm.nav.value.recordDate)
        assertEquals(other, runBlocking { app.repo.get(id)!!.categoryId })
    }

    @Test
    fun savingTheBedtimePageGoesBackOnlyOnceSaved() {
        val date = today()
        val vm = MainViewModel(app)
        vm.selectTab(Tab.WEEK)
        vm.openRecord(date)

        // A day that does not exist cannot be saved: the page stays and says so.
        val missing = date.minusDays(30)
        var failed = false
        vm.openBedtime(missing)
        vm.saveBedtime(missing, BedtimeAnswers(sleep = Mark.YES)) { failed = true }
        idleUntil("save refused") { failed }
        assertEquals(missing, vm.nav.value.bedtimeDate)
        vm.closeBedtime()

        failed = false
        vm.openBedtime(date)
        vm.saveBedtime(date, BedtimeAnswers(sleep = Mark.YES)) { failed = true }
        idleUntil("bedtime page closed") { vm.nav.value.bedtimeDate == null || failed }

        assertFalse(failed)
        assertNull(vm.nav.value.bedtimeDate)
        assertEquals(date, vm.nav.value.recordDate)
        assertTrue(runBlocking { app.repo.days(System.currentTimeMillis()) }.first { it.date == date }.filled)
    }
}
