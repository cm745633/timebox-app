package app.timebox.cases

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/** Reads the example tables in src/test/resources/cases. */
object CaseFiles {
    val ZONE: ZoneId = ZoneId.of("Asia/Taipei")

    fun load(name: String): JsonObject {
        val stream = CaseFiles::class.java.classLoader!!.getResourceAsStream("cases/$name")
            ?: error("missing case file $name")
        return Json.parseToJsonElement(stream.bufferedReader(Charsets.UTF_8).use { it.readText() }).jsonObject
    }

    fun cases(name: String): List<JsonObject> = load(name).getValue("cases").jsonArray.map { it.jsonObject }

    /** ISO-8601 with offset to epoch milliseconds. */
    fun time(s: String): Long = OffsetDateTime.parse(s).toInstant().toEpochMilli()

    fun iso(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZONE).toOffsetDateTime().toString()

    fun date(s: String): LocalDate = LocalDate.parse(s)
}

val JsonObject.id: String get() = str("id")!!
val JsonObject.input: JsonObject get() = getValue("input").jsonObject
val JsonObject.expected: JsonObject get() = getValue("expected").jsonObject

fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
fun JsonObject.time(key: String): Long? = str(key)?.let(CaseFiles::time)

/** True if the key is present and its value is JSON null. */
fun JsonObject.isNull(key: String): Boolean = this[key] is JsonNull

fun JsonElement.asObject(): JsonObject = jsonObject
fun JsonElement.asString(): String = jsonPrimitive.content

/**
 * Collects failures across all cases of a table, so one run reports every
 * failing case instead of stopping at the first.
 */
class CaseChecker(private val table: String) {
    private val failures = mutableListOf<String>()
    var count = 0
        private set

    fun case(id: String, block: CaseScope.() -> Unit) {
        count++
        val scope = CaseScope()
        try {
            scope.block()
        } catch (e: Throwable) {
            scope.fail("threw ${e::class.simpleName}: ${e.message}")
        }
        scope.messages.forEach { failures += "$table / $id: $it" }
    }

    fun done() {
        check(count > 0) { "$table: no cases" }
        if (failures.isNotEmpty()) throw AssertionError(failures.joinToString("\n", "${failures.size} failure(s):\n"))
    }

    class CaseScope {
        val messages = mutableListOf<String>()
        fun fail(message: String) {
            messages += message
        }

        /**
         * Fails for each field of [obj] that is not in [fields], the ones this
         * test checks: a misspelt or added field fails instead of passing unread.
         */
        fun handled(what: String, obj: JsonObject, fields: Set<String>) {
            for (key in obj.keys) if (key !in fields) fail("$what.$key: field not checked by this test")
        }

        fun eq(what: String, expected: Any?, actual: Any?) {
            if (expected != actual) fail("$what: expected <$expected> but was <$actual>")
        }
    }
}
