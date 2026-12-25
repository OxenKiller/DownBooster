// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.util.Date

/** Copies of the settings that the app makes by itself, in its own folder, before something could go wrong with them. */
object Copies {
    private const val KEPT = 4

    enum class Why(val label: Int) { UPDATE(R.string.copy_update), RESTORE(R.string.copy_restore) }

    class Copy(private val file: File, private val made: Long, private val why: Why) {
        fun name(c: Context): String = c.say(why.label, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(made)))
        fun read() = file.readText()
    }

    private fun folder(c: Context) = File(c.filesDir, "copies")

    /** @throws IOException for example when the storage is full. */
    fun make(c: Context, why: Why) {
        val folder = folder(c)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("No folder")
        val file = File(folder, "${System.currentTimeMillis()}-${why.name}")
        try {
            file.writeText(Backup.make(c))
        } catch (e: IOException) {
            file.delete()
            throw e
        }
        folder.listFiles().orEmpty().sortedByDescending { it.name }.drop(KEPT).forEach { it.delete() }
    }

    /** The newest first. */
    fun all(c: Context) = folder(c).listFiles().orEmpty().sortedByDescending { it.name }.mapNotNull { file ->
        val (time, name) = file.name.split("-").takeIf { it.size == 2 } ?: return@mapNotNull null
        Copy(file, time.toLongOrNull() ?: return@mapNotNull null, Why.entries.find { it.name == name } ?: return@mapNotNull null)
    }
}
