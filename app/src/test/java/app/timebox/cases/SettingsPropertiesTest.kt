package app.timebox.cases

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.data.AppDatabase
import app.timebox.data.CategoryEntity
import app.timebox.data.Repository
import app.timebox.log.EventLog
import app.timebox.logic.Category
import app.timebox.logic.CategoryDefaults
import app.timebox.logic.CategoryName
import app.timebox.logic.CategoryRules
import app.timebox.logic.ColorHex
import app.timebox.logic.Day
import app.timebox.logic.DayEnd
import app.timebox.logic.DayRules
import app.timebox.logic.DefaultLengthField
import app.timebox.ui.HomeChoice
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random

/** The properties of settings_properties.json, checked with kotest-property. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SettingsPropertiesTest {

    // Generators.

    private val spaces = listOf(" ", "　", " ", "\t", "\n")
    private val nameChars = "abcdefgHIJKLMxyz0123456789讀書運動畫遊戲ＡＢｃ１２-_"

    private fun customColor(r: Random): Int = (0xFF000000.toInt()) or r.nextInt(0x1000000)

    private fun anyColor(r: Random): Int =
        if (r.nextBoolean()) CategoryDefaults.PALETTE.random(r) else customColor(r)

    private fun anyNote(r: Random): String? = when (r.nextInt(3)) {
        0 -> null
        1 -> ""
        else -> "note" + r.nextInt(100)
    }

    private fun randomName(r: Random): String = (1..r.nextInt(1, 7)).map { nameChars.random(r) }.joinToString("")

    /** 1 to 12 categories with different names, at least one on the home screen. */
    private fun categories(r: Random, min: Int = 1): List<Category> {
        val n = r.nextInt(min, 13)
        val names = mutableListOf<String>()
        while (names.size < n) {
            val s = randomName(r)
            if (names.none { CategoryName.same(it, s) }) names += s
        }
        val list = names.mapIndexed { i, s -> Category(i + 1L, s, anyColor(r), anyNote(r), r.nextBoolean(), isDefault = false) }
        if (list.any { it.onHome }) return list
        val k = r.nextInt(n)
        return list.mapIndexed { i, c -> if (i == k) c.copy(onHome = true) else c }
    }

    private fun padded(r: Random, s: String): String =
        (0 until r.nextInt(3)).joinToString("") { spaces.random(r) } + s + (0 until r.nextInt(3)).joinToString("") { spaces.random(r) }

    /** A list and a home category with a target position other than its own (or null when only one is on the home screen). */
    data class Drag(val all: List<Category>, val id: Long, val from: Int, val to: Int)

    private val drags = arbitrary { rs ->
        val r = rs.random
        var all = categories(r)
        while (CategoryRules.home(all).size < 2) all = categories(r)
        val home = CategoryRules.home(all)
        val from = r.nextInt(home.size)
        var to = r.nextInt(home.size)
        while (to == from) to = r.nextInt(home.size)
        Drag(all, home[from].id, from, to)
    }

    private fun data(c: Category) = listOf(c.name, c.color, c.note, c.onHome, c.isDefault)

    // Dragging.

    @Test
    fun dragKeepsSetsAndOrder() = runBlocking<Unit> {
        checkAll(300, drags) { d ->
            val after = CategoryRules.drag(d.all, d.id, d.to)
            assertNotNull(after)
            after!!
            // drag_keeps_sets
            assertEquals(CategoryRules.home(d.all).map { it.name }.toSet(), CategoryRules.home(after).map { it.name }.toSet())
            assertEquals(d.all.map { it.name }.toSet(), after.map { it.name }.toSet())
            assertEquals(d.all.associate { it.id to data(it) }, after.associate { it.id to data(it) })
            // drag_home_order
            val home = CategoryRules.home(d.all).toMutableList()
            val moved = home.removeAt(d.from)
            home.add(d.to, moved)
            assertEquals(home.map { it.id }, CategoryRules.home(after).map { it.id })
            // drag_others_relative_order
            assertEquals(d.all.filter { it.id != d.id }.map { it.id }, after.filter { it.id != d.id }.map { it.id })
        }
    }

    @Test
    fun dragToSamePositionChangesNothing() = runBlocking<Unit> {
        checkAll(300, drags) { d -> assertNull(CategoryRules.drag(d.all, d.id, d.from)) }
    }

    // Deleting and adding.

    @Test
    fun deleteOnlyFlipsHome() = runBlocking<Unit> {
        checkAll(300, arbitrary { rs -> categories(rs.random).let { it to CategoryRules.home(it).random(rs.random).id } }) { (all, id) ->
            val after = CategoryRules.delete(all, id)
            assertEquals(all.map { it.id }, after.map { it.id })
            all.zip(after).forEach { (b, a) ->
                if (b.id == id) assertEquals(data(b.copy(onHome = false)), data(a)) else assertEquals(data(b), data(a))
            }
        }
    }

    @Test
    fun addNewAppends() = runBlocking<Unit> {
        val gen = arbitrary { rs ->
            val r = rs.random
            val all = categories(r)
            var s = randomName(r)
            while (all.any { CategoryName.same(it.name, s) }) s = randomName(r)
            val note = if (r.nextBoolean()) padded(r, "") else padded(r, "n" + r.nextInt(50))
            Triple(all, padded(r, s), note)
        }
        checkAll(300, gen) { (all, typed, note) ->
            val after = CategoryRules.add(all, typed, null, note)
            assertNotNull(after)
            after!!
            assertEquals(all.size + 1, after.size)
            val added = after.last()
            assertTrue(added.onHome)
            assertFalse(added.isDefault)
            assertEquals(typed.trim(), added.name)
            assertEquals(note.trim().ifEmpty { null }, added.note)
            assertEquals(all.map(::data), after.dropLast(1).map(::data))
            assertTrue(added.color in CategoryDefaults.PALETTE)
        }
    }

    /** Full-width forms of ASCII letters and digits, which NFKC turns back. */
    private fun fullWidth(s: String): String = s.map { if (it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9') (it + 0xFEE0) else it }.joinToString("")

    @Test
    fun addDeletedNameRestoresIt() = runBlocking<Unit> {
        val gen = arbitrary { rs ->
            val r = rs.random
            var all = categories(r, min = 2)
            while (all.none { !it.onHome }) all = categories(r, min = 2)
            val target = all.filter { !it.onHome }.random(r)
            val typed = if (r.nextBoolean()) padded(r, target.name) else fullWidth(target.name)
            Triple(all, target, typed)
        }
        checkAll(300, gen) { (all, target, typed) ->
            val after = CategoryRules.add(all, typed, null, "")
            assertNotNull(after)
            after!!
            assertEquals(all.size, after.size)
            val back = after.last()
            assertEquals(target.id, back.id)
            assertTrue(back.onHome)
            assertEquals(listOf(target.name, target.color, target.note), listOf(back.name, back.color, back.note))
            assertEquals(all.filter { it.id != target.id }.map(::data), after.dropLast(1).map(::data))
        }
    }

    @Test
    fun identityNormalization() = runBlocking<Unit> {
        val pool = "abcXYZ019 ＡＢＣｘｙｚ０１９讀書ﾃｽﾄ①-"
        val gen = arbitrary { rs ->
            val r = rs.random
            var s = ""
            while (CategoryName.key(s).isEmpty()) s = (1..r.nextInt(1, 9)).map { pool.random(r) }.joinToString("")
            s to padded(r, s)
        }
        checkAll(500, gen) { (s, p) ->
            val nfkc = Normalizer.normalize(s, Normalizer.Form.NFKC)
            assertTrue(CategoryName.same(p, s))
            assertTrue(CategoryName.same(nfkc, s))
            val i = nfkc.indexOfFirst { it in 'a'..'z' || it in 'A'..'Z' }
            if (i >= 0) {
                val ch = nfkc[i]
                val t = nfkc.substring(0, i) + (if (ch.isUpperCase()) ch.lowercaseChar() else ch.uppercaseChar()) + nfkc.substring(i + 1)
                assertFalse(CategoryName.same(t, s))
            }
        }
    }

    // Colours.

    @Test
    fun autoColorMinimum() = runBlocking<Unit> {
        val gen = arbitrary { rs ->
            val r = rs.random
            val home = (0 until r.nextInt(21)).map { anyColor(r) }
            val deleted = (0 until r.nextInt(6)).map { anyColor(r) }
            home to deleted
        }
        val palette = CategoryDefaults.PALETTE
        checkAll(500, gen) { (home, deleted) ->
            val c = CategoryRules.nextColor(home)
            assertTrue(c in palette)
            val counts = palette.map { p -> home.count { it == p } }
            val n = counts[palette.indexOf(c)]
            assertTrue(counts.all { it >= n })
            assertEquals(counts.indexOfFirst { it == n }, palette.indexOf(c))
            // Custom colours on the home screen and deleted categories' colours change nothing.
            assertEquals(c, CategoryRules.nextColor(home.filter { it in palette }))
            val cats = home.mapIndexed { i, col -> Category(i + 1L, "h$i", col, null, true, false) } +
                deleted.mapIndexed { i, col -> Category(100L + i, "d$i", col, null, false, false) }
            assertEquals(c, CategoryRules.addView(cats, "brand new", null).swatch)
        }
    }

    @Test
    fun restoreDefaultsCompletes() = runBlocking<Unit> {
        val gen = arbitrary { rs ->
            val r = rs.random
            val off = r.nextInt(4)
            val defaults = CategoryDefaults.DEFAULTS.mapIndexed { i, d ->
                Category(i + 1L, d.name, anyColor(r), anyNote(r), onHome = i != off && r.nextBoolean(), isDefault = true)
            }
            val own = (0 until r.nextInt(6)).map { i -> Category(10L + i, "own$i", anyColor(r), anyNote(r), r.nextBoolean(), false) }
            (defaults + own).shuffled(r)
        }
        checkAll(300, gen) { all ->
            val after = CategoryRules.restoreDefaults(all)
            val names = CategoryDefaults.DEFAULTS.map { it.name }
            assertTrue(after.filter { it.isDefault }.all { it.onHome })
            assertFalse(CategoryRules.restoreShown(after))
            val back = all.filter { it.isDefault && !it.onHome }.sortedBy { names.indexOf(it.name) }
            assertEquals(back.map { it.id }, after.takeLast(back.size).map { it.id })
            back.zip(after.takeLast(back.size)).forEach { (b, a) -> assertEquals(listOf(b.color, b.note), listOf(a.color, a.note)) }
            val rest = all.filter { c -> back.none { it.id == c.id } }
            assertEquals(rest.map(::data), after.dropLast(back.size).map(::data))
        }
    }

    @Test
    fun hexValidIff() = runBlocking<Unit> {
        val hexDigits = "0123456789abcdefABCDEF"
        val other = "#＃ＦＡ０１gG xz-　 \t\n"
        val trimmable = setOf(' ', '　', ' ', '\t', '\n')
        val gen = arbitrary { rs ->
            val r = rs.random
            if (r.nextBoolean()) {
                padded(r, (if (r.nextBoolean()) "#" else "") + (1..6).map { hexDigits.random(r) }.joinToString(""))
            } else {
                (0 until r.nextInt(13)).map { (hexDigits + other).random(r) }.joinToString("")
            }
        }
        checkAll(1000, gen) { s ->
            val t = s.trim { it in trimmable }
            val body = t.removePrefix("#")
            val valid = body.length == 6 && body.all { it in hexDigits } && (t.length == 6 || t.startsWith("#"))
            val color = ColorHex.parse(s)
            assertEquals(s, valid, color != null)
            assertEquals(s, if (valid) null else ColorHex.HINT, ColorHex.hint(s))
            if (color != null) {
                val shown = ColorHex.format(color)
                assertTrue(shown, Regex("#[0-9A-F]{6}").matches(shown))
                assertEquals(color, ColorHex.parse(shown))
            }
        }
    }

    // Default length and the bedtime bar.

    @Test
    fun defaultLengthValidIff() = runBlocking<Unit> {
        checkAll(500, arbitrary { rs -> (0 until rs.random.nextInt(4)).map { "0123456789".random(rs.random) }.joinToString("") }) { s ->
            val v = DefaultLengthField.confirm(s)
            val valid = s.isNotEmpty() && s.toInt() in 1..300
            assertEquals(s, valid, v != null)
            if (v != null) {
                assertEquals(s.toInt(), v)
                assertEquals(v, HomeChoice.initial(v).length.minutes)
            }
        }
    }

    data class BarCase(val minute: Int, val date: LocalDate, val start: Long, val t1: Long, val t2: Long)

    @Test
    fun bedtimeBarMonotonic() = runBlocking<Unit> {
        val zone = CaseFiles.ZONE
        val gen = arbitrary { rs ->
            val r = rs.random
            val date = LocalDate.of(2027, 1, 1).plusDays(r.nextLong(400))
            val start = date.atTime(LocalTime.of(4, 0)).atZone(zone).toInstant().toEpochMilli() + r.nextLong(8 * 3_600_000L)
            val limit = date.plusDays(1).atTime(LocalTime.of(6, 0)).atZone(zone).toInstant().toEpochMilli()
            val a = start + r.nextLong(limit - start)
            val b = start + r.nextLong(limit - start)
            BarCase(r.nextInt(24 * 60), date, start, minOf(a, b), maxOf(a, b))
        }
        checkAll(500, gen) { c ->
            val rules = DayRules(zone, c.minute)
            val days = listOf(Day(c.date, c.start))
            val at1 = rules.bedtimeBar(days, c.t1)?.date == c.date
            val at2 = rules.bedtimeBar(days, c.t2)?.date == c.date
            if (at1) assertTrue(at2)
            if (at2) assertTrue(rules.canFill(days, c.date, c.t2))
            // Filled at t1: the bar for that day is gone afterwards.
            val filled = listOf(
                Day(c.date, c.start, end = c.t1, endReason = DayEnd.FILLED, bedtimeFilledAt = c.t1),
                Day(c.date.plusDays(1), c.t1),
            )
            assertNotEquals(c.date, rules.bedtimeBar(filled, c.t2)?.date)
        }
    }

    // Through the repository (drag, add, delete, add a deleted name again, restore defaults, edit):
    // the stored order and positions 0..N-1.

    @Test
    fun repositoryRenumbers() = runBlocking<Unit> {
        val gen = arbitrary { rs ->
            val r = rs.random
            val all = categories(r)
            // Increasing with gaps of 1 to 4, so no two are the same.
            var value = r.nextInt(3)
            val sorts = all.indices.map { i -> if (i > 0) value += r.nextInt(1, 5); value }
            Triple(all, sorts, r.nextLong())
        }
        checkAll(120, gen) { (all, sorts, seed) ->
            val r = Random(seed)
            val db = AppDatabase.open(ApplicationProvider.getApplicationContext(), name = null)
            val log = File.createTempFile("log", ".jsonl")
            try {
                val repo = Repository(db, EventLog(log), { CaseFiles.ZONE })
                db.categories().insertAll(
                    all.mapIndexed { i, c -> CategoryEntity(c.id, c.name, CategoryName.key(c.name), c.color, c.note, sorts[i], c.onHome, c.isDefault) },
                )
                val before = repo.categoryOrder()
                val home = CategoryRules.home(before)
                val target = home.random(r)
                val to = r.nextInt(home.size)
                // A deleted category's name typed again (padded), or a home one when none is deleted.
                val again = padded(r, (before.filter { !it.onHome }.randomOrNull(r) ?: target).name)
                val color = customColor(r)
                val note = anyNote(r).orEmpty()
                val expected = when (r.nextInt(6)) {
                    0 -> CategoryRules.drag(before, target.id, to).also { repo.moveCategory(target.id, to) }
                    1 -> CategoryRules.add(before, "new one", null, "").also { repo.addCategory("new one", null, "") }
                    2 -> CategoryRules.delete(before, target.id).also { repo.deleteCategory(target.id) }
                    3 -> CategoryRules.add(before, again, null, note).also { repo.addCategory(again, null, note) }
                    4 -> CategoryRules.restoreDefaults(before).also { repo.restoreDefaultCategories() }
                    else -> CategoryRules.edit(before, target.id, color, note).also { repo.editCategory(target.id, color, note) }
                }
                val stored = db.categories().all()
                if (expected == null) {
                    assertEquals(sorts, stored.map { it.position })
                } else {
                    assertEquals(stored.indices.toList(), stored.map { it.position })
                    assertEquals(expected.map(::data), repo.categoryOrder().map(::data))
                }
            } finally {
                db.close()
                log.delete()
            }
        }
    }

    /** Every property of the table has a test above (drag_renumbers: repositoryRenumbers). */
    @Test
    fun allPropertiesAreCovered() {
        val ids = CaseFiles.cases("settings_properties.json").map { it.id }.toSet()
        val covered = setOf(
            "drag_keeps_sets", "drag_renumbers", "drag_home_order", "drag_others_relative_order", "delete_only_flips_home",
            "add_new_appends", "add_existing_deleted_restores", "identity_normalization", "auto_color_minimum",
            "restore_defaults_completes", "hex_valid_iff", "default_length_valid_iff", "bedtime_bar_monotonic",
            "drag_same_position_noop",
        )
        assertEquals(ids, covered)
    }
}
