// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import java.io.IOException

/** Headphone correction: a measured curve beneath the user's own equalizer, saved for the device in use. */
class CorrectionActivity : PageActivity() {
    private val now get() = Booster.sound.layers.correction
    private fun put(new: Correction?) = set(Booster.sound.run { copy(layers = layers.copy(correction = new)) })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = openPage(R.fraction.correction)
        note(page, R.string.correction_about)
        val device = note(page, R.string.correction_about)
        val state = note(page, R.string.correction_about)
        button(page, { say(R.string.correction_paste) }) {
            val text = clipboard().primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text // Never opens a copied file or link.
            use(text?.toString().orEmpty(), say(R.string.correction_unnamed))
        }
        button(page, { say(R.string.correction_file) }) {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), FILE)
            } catch (e: ActivityNotFoundException) {
                toast(R.string.file_failed)
            }
        }
        note(page, R.string.correction_where)

        // Only once there is one.
        val its = LinearLayout(this).apply {
            id = View.generateViewId()
            orientation = LinearLayout.VERTICAL
        }
        findViewById<ViewGroup>(page).addView(its)
        toggle(its.id, R.string.correction_use, { now?.on == true }) { on -> now?.let { put(it.copy(on = on)) } }
        val graph = PointsView(this).apply {
            isEnabled = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO // The text above says what matters.
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (180 * resources.displayMetrics.density).toInt())
        }
        its.addView(graph)
        note(its.id, R.string.points_bass)
        button(its.id, { say(R.string.rename) }) {
            askName(R.string.rename, null, now?.name.orEmpty()) { name -> now?.let { put(it.copy(name = name.take(MAX_NAME))) } }
        }
        button(its.id, { say(R.string.correction_remove) }) { put(null) }

        updates += {
            val fix = now
            device.put(when {
                Booster.output == Output.SPEAKER -> say(R.string.correction_speaker)
                Booster.device == null -> say(R.string.correction_socket)
                else -> say(R.string.correction_device, Booster.device)
            })
            its.visibility = if (fix == null) View.GONE else View.VISIBLE
            graph.curve = if (fix == null) { _ -> 0.0 } else fix::db
            state.put(if (fix == null) say(R.string.correction_none_yet) else say(R.string.correction_state, fix.name, fix.points.size.coerceAtLeast(fix.filters.list.size), fix.lower))
        }
    }

    private fun use(text: String, name: String) {
        val (fix, unread) = Correction.read(text, name) ?: return toast(R.string.correction_unreadable)
        put(fix)
        if (unread > 0) message(R.fraction.correction, say(R.string.filters_unread, unread))
    }

    @Deprecated("The framework has no other way")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val file = data?.data?.takeIf { code == FILE && result == RESULT_OK } ?: return
        val before = Booster.output to Booster.device
        withFile({ name(file) to read(file) }) { (name, text) ->
            // Slow files may arrive after the headphones were taken off.
            if (isDestroyed || before != Booster.output to Booster.device) toast(R.string.file_failed) else use(text, name)
        }
    }

    private fun name(file: Uri): String {
        val name = contentResolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        return name?.substringBeforeLast('.')?.trim()?.take(MAX_NAME)?.ifEmpty { null } ?: say(R.string.correction_unnamed)
    }

    private fun read(file: Uri): String = (contentResolver.openInputStream(file) ?: throw IOException("No stream")).bufferedReader().use { reader ->
        val text = CharArray(MAX_TEXT)
        var size = 0
        while (size < text.size) size += reader.read(text, size, text.size - size).also { if (it < 0) return@use String(text, 0, size) }
        throw IOException("Too large")
    }

    private companion object {
        const val FILE = 1
        const val MAX_NAME = 60
        const val MAX_TEXT = 200_000
    }
}
