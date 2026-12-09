package app.timebox.cases

import app.timebox.data.SoundFiles
import app.timebox.logic.SoundChoice
import app.timebox.logic.SoundRules
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test
import java.nio.file.Files

/**
 * sound_choice.json and sound_choice_decisions.json: the names on the sound
 * page and the settings row, which source rings, and adding and deleting
 * custom sounds (with the copies in a temporary folder). Which sources can
 * be read comes from the table; the ringing tries them in
 * SoundRules.attempts order, and the record stores the source's logName.
 */
class SoundCasesTest {

    @Test
    fun soundChoice() = run("sound_choice.json")

    @Test
    fun soundChoiceDecisions() = run("sound_choice_decisions.json")

    /** The table's source names and the names the reminder record stores. */
    private val tableName = mapOf(
        SoundRules.Source.SELECTED to "selected",
        SoundRules.Source.PHONE_DEFAULT to "phoneDefaultAlarm",
        SoundRules.Source.BUILT_IN to "appBuiltIn",
    )
    private val loggedName = mapOf("selected" to "selected", "default_alarm" to "phoneDefaultAlarm", "bundled" to "appBuiltIn")

    private fun run(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val dir = Files.createTempDirectory("sounds").toFile()
            try {
                val i = c.input
                val files = SoundFiles(dir)
                i.arr("customFiles")!!.forEach { add(files, it.asString()) }
                val sel = i.obj("selected")!!
                var choice: SoundChoice = when (sel.str("kind")) {
                    "none", "phoneDefaultAlarm" -> SoundChoice.PhoneDefault
                    "system" -> SoundChoice.Phone(sel.str("category")!!, "content://media/test/${sel.str("title")}", sel.str("title")!!)
                    "custom" -> files.list().first { it.name == sel.str("fileName") }.let { SoundChoice.Custom(it.id, it.name) }
                    else -> error("unknown kind ${sel.str("kind")}")
                }
                // Stored and read back, as the settings do.
                choice = SoundRules.decode(SoundRules.encode(choice))
                i.str("addCustom")?.let { add(files, it) }
                i.str("deleteCustom")?.let { name ->
                    // The row tapped: the chosen one if it has that name, otherwise the last with that name.
                    val list = files.list()
                    val target = list.firstOrNull { choice is SoundChoice.Custom && it.id == (choice as SoundChoice.Custom).id && it.name == name }
                        ?: list.last { it.name == name }
                    files.delete(target.id)
                    choice = SoundRules.afterDelete(choice, target.id)
                }
                var selectedReadable = i.bool("selectedReadable")!!
                if (choice is SoundChoice.Custom) selectedReadable = selectedReadable && files.file((choice as SoundChoice.Custom).id) != null
                val phoneDefaultReadable = i.bool("phoneDefaultReadable")!!

                val e = c.expected
                val now = SoundRules.now(choice, selectedReadable)
                handled("expected", e, setOf("nowName", "nowHint", "settingsValue", "alarmSource", "loggedSource", "customFilesAfter"))
                e.str("nowName")?.let { eq("nowName", it, now.name) }
                if ("nowHint" in e) eq("nowHint", e.nullableStr("nowHint"), now.hint)
                // The settings row: the name, or "讀不到" (SettingsHome, checked by settings_home_rows.json).
                e.str("settingsValue")?.let {
                    val readable = choice == SoundChoice.PhoneDefault || selectedReadable
                    eq("settingsValue", it, app.timebox.logic.SettingsHome.soundValue(SoundRules.name(choice), readable))
                }
                // The same choice AlarmPlayer makes: a source "starts" when it can be read.
                val rang = SoundRules.firstStarted(choice) { s ->
                    when (s) {
                        SoundRules.Source.SELECTED -> selectedReadable
                        SoundRules.Source.PHONE_DEFAULT -> phoneDefaultReadable
                        SoundRules.Source.BUILT_IN -> true
                    }
                }
                e.str("alarmSource")?.let { eq("alarmSource", it, rang?.let { r -> tableName[r] }) }
                e.str("loggedSource")?.let { eq("loggedSource", it, loggedName[SoundRules.logName(rang)]) }
                e.arr("customFilesAfter")?.let { eq("customFilesAfter", it.map { n -> n.asString() }, files.list().map { s -> s.name }) }
            } finally {
                dir.deleteRecursively()
            }
        }
        checker.done()
    }

    private fun add(files: SoundFiles, name: String) {
        checkNotNull(files.add(name, "audio".byteInputStream(), playable = { true }))
    }
}

private fun JsonObject.nullableStr(key: String): String? = this[key].takeUnless { it is JsonNull }?.let { (it as JsonPrimitive).content }
