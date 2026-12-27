// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONException
import org.json.JSONObject

/** What was recorded with the voice changer, which the app had up to version 4.8. Only to save or delete it. */
class OldRecordings(private val context: Context) {
    private val folder = File(context.filesDir, "voices")
    private val all get() = folder.listFiles { f -> f.extension == "wav" }.orEmpty().sortedBy { it.name }

    val exist get() = all.isNotEmpty()

    /** All of them in one ZIP file, with the names that the user gave them. Not on the main thread. */
    fun save(to: Uri) {
        val names = try {
            JSONObject(context.getSharedPreferences("voices", Context.MODE_PRIVATE).getString("names", null) ?: "{}")
        } catch (e: JSONException) {
            JSONObject()
        }
        val out = context.contentResolver.openOutputStream(to, "wt") ?: throw IOException("No stream")
        ZipOutputStream(out).use { zip ->
            for ((i, file) in all.withIndex()) {
                val name = names.optString(file.name).ifEmpty { file.nameWithoutExtension }.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
                zip.putNextEntry(ZipEntry("${i + 1} $name.wav")) // The number, because two can have the same name.
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    fun delete() {
        folder.deleteRecursively()
        context.deleteSharedPreferences("voices")
    }
}
