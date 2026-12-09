package app.timebox.data

import java.io.File
import java.io.InputStream
import java.util.Locale

/** One added audio file: its copy inside the app and the original file name. */
data class CustomSound(val id: String, val name: String, val file: File)

/**
 * The copies of added audio files: each in its own folder under [dir],
 * named by a number that grows with every file added, so the list keeps the
 * order they were added in and the same file can be added twice.
 */
class SoundFiles(private val dir: File) {

    fun list(): List<CustomSound> =
        (dir.listFiles() ?: emptyArray())
            .filter { it.isDirectory && it.name.all(Char::isDigit) }
            .sortedBy { it.name }
            .mapNotNull { folder -> folder.listFiles()?.firstOrNull { it.isFile }?.let { CustomSound(folder.name, it.name, it) } }

    /** The copy of [id], or null when it is gone or empty. */
    fun file(id: String): File? = list().firstOrNull { it.id == id }?.file?.takeIf { it.length() > 0 }

    /**
     * Copies [input] in as [name]; keeps it only when [playable] says it can
     * be played. Returns the new sound, or null (and nothing kept); a failed
     * copy removes what was written and throws.
     */
    fun add(name: String, input: InputStream, playable: (File) -> Boolean): CustomSound? {
        dir.mkdirs()
        val next = (list().maxOfOrNull { it.id.toLong() } ?: 0L) + 1
        val folder = File(dir, String.format(Locale.ROOT, "%08d", next))
        folder.mkdirs()
        val file = File(folder, safeName(name))
        try {
            input.use { src -> file.outputStream().use { src.copyTo(it) } }
            if (file.length() > 0 && playable(file)) return CustomSound(folder.name, file.name, file)
        } catch (e: Exception) {
            folder.deleteRecursively()
            throw e
        }
        folder.deleteRecursively()
        return null
    }

    fun delete(id: String): Boolean = File(dir, id).takeIf { it.isDirectory && id.all(Char::isDigit) }?.deleteRecursively() ?: false

    private fun safeName(name: String): String =
        name.replace('/', '_').replace('\n', ' ').replace('\r', ' ').trim().ifEmpty { "sound" }
}
