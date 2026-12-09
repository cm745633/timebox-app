package app.timebox.log

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Usage and error log, one JSON object per line. When the file grows past
 * [maxBytes] the oldest lines are dropped until it is at most half that size.
 * Every failure is swallowed: logging never affects the app.
 */
class EventLog(
    private val file: File,
    private val maxBytes: Long = 2L * 1024 * 1024,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()

    fun log(type: String, vararg fields: Pair<String, Any?>) {
        try {
            val line = buildJsonObject {
                put("t", clock())
                put("type", type)
                for ((key, value) in fields) {
                    when (value) {
                        null -> put(key, JsonNull)
                        is Number -> put(key, value)
                        is Boolean -> put(key, value)
                        else -> put(key, value.toString())
                    }
                }
            }.toString()
            synchronized(lock) {
                file.parentFile?.mkdirs()
                file.appendText(line + "\n")
                if (file.length() > maxBytes) trim()
            }
        } catch (_: Throwable) {
            // Logging must never affect the app.
        }
    }

    fun error(where: String, e: Throwable, vararg fields: Pair<String, Any?>) {
        log("error", "where" to where, "error" to e.stackTraceToString().take(8000), *fields)
    }

    fun readText(): String = try {
        synchronized(lock) { if (file.exists()) file.readText() else "" }
    } catch (_: Throwable) {
        ""
    }

    /** Whether a line of [type] has every one of [fields] (compared as JSON text). */
    fun contains(type: String, vararg fields: Pair<String, Any>): Boolean = try {
        val marker = "\"type\":\"$type\""
        readText().lineSequence().filter { marker in it }.any { line ->
            val obj = Json.parseToJsonElement(line).jsonObject
            fields.all { (key, value) -> obj[key]?.jsonPrimitive?.content == value.toString() }
        }
    } catch (_: Throwable) {
        false
    }

    private fun trim() {
        val lines = file.readLines()
        val target = maxBytes / 2
        var size = 0L
        var start = lines.size
        while (start > 0) {
            val next = size + lines[start - 1].toByteArray().size + 1
            if (next > target) break
            size = next
            start--
        }
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(lines.subList(start, lines.size).joinToString("") { it + "\n" })
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
