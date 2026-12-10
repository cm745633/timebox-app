package app.timebox.export

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** The app's own files in the phone's Download folder. [folder] is "" for the top, or one folder below it. */
interface DownloadStore {
    data class Entry(val id: Long, val name: String)

    /** Writes [file] there as [name]; the phone adds a number when the name is taken. */
    fun write(folder: String, name: String, mime: String, file: File)

    /** The app's own files in [folder]. */
    fun list(folder: String): List<Entry>

    fun delete(id: Long): Boolean
}

/** MediaStore needs no storage permission for files the app wrote itself. */
class MediaStoreDownloads(private val context: Context) : DownloadStore {
    private fun relativePath(folder: String) =
        if (folder.isEmpty()) Environment.DIRECTORY_DOWNLOADS else "${Environment.DIRECTORY_DOWNLOADS}/$folder"

    override fun write(folder: String, name: String, mime: String, file: File) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath(folder))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore insert returned null")
        try {
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    override fun list(folder: String): List<DownloadStore.Entry> {
        val out = mutableListOf<DownloadStore.Entry>()
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
            arrayOf(relativePath(folder) + "/"),
            null,
        )?.use { c ->
            while (c.moveToNext()) out += DownloadStore.Entry(c.getLong(0), c.getString(1).orEmpty())
        }
        return out
    }

    override fun delete(id: Long): Boolean =
        context.contentResolver.delete(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id), null, null) > 0
}
