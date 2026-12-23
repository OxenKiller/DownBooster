// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.Manifest
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.format.DateFormat
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.IOException
import java.util.Date

/** Records a voice in the app and changes it afterwards. */
class VoiceActivity : PageActivity() {
    private val voices by lazy { Voices(this) }
    private lateinit var list: LinearLayout
    private var fx = VoiceFx.ROBOT
    private var playing: File? = null
    private var saving: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getString("fx")?.let { fx = VoiceFx.valueOf(it) }
        savedInstanceState?.getString("saving")?.let { saving = File(voices.folder, File(it).name) }
        val page = openPage(R.string.voice_title)
        note(page, R.string.voice_hint)
        button(page, { getString(if (voices.isRecording) R.string.voice_stop else R.string.voice_record) }) { toggleRecording() }
        choice(page, R.string.voice_effect, VoiceFx.entries.indices.toList(), { fx.ordinal }, {
            fx = VoiceFx.entries[it]
            stopPlaying()
            show()
        }) { getString(VoiceFx.entries[it].label) }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(page).addView(list)
        button(page, { getString(R.string.voice_delete_all) }, { voices.all.isNotEmpty() && !voices.isRecording }) {
            confirm(R.string.voice_delete_all) {
                stopPlaying()
                voices.all.forEach { it.delete() }
                voices.deleteShared()
            }
        }
        note(page, R.string.voice_privacy)
        listVoices()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("fx", fx.name)
        out.putString("saving", saving?.name)
    }

    override fun onStop() {
        voices.stopRecording() // Never listen in the background.
        stopPlaying()
        super.onStop()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) toggleRecording() else toast(R.string.voice_no_microphone)
    }

    private fun toggleRecording() {
        if (voices.isRecording) {
            voices.stopRecording()
        } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 0)
        } else {
            stopPlaying()
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            voices.record { file ->
                runOnUiThread {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    if (file == null) toast(R.string.voice_failed)
                    listVoices()
                    show()
                }
            }
        }
        show()
    }

    private fun listVoices() {
        list.removeAllViews()
        for (file in voices.all) {
            val row = layoutInflater.inflate(R.layout.voice_row, list, false)
            list.addView(row)
            val time = Date(file.nameWithoutExtension.toLongOrNull() ?: file.lastModified())
            val name = DateFormat.getMediumDateFormat(this).format(time) + ", " + DateFormat.getTimeFormat(this).format(time)
            val seconds = voices.seconds(file)
            row.findViewById<TextView>(R.id.voice_name).text = getString(R.string.voice_name, name, seconds / 60, seconds % 60)
            fun action(id: Int, label: Int, action: () -> Unit) = row.findViewById<Button>(id).apply {
                contentDescription = getString(label) + ", " + name
                setOnClickListener { action() }
            }
            action(R.id.voice_play, if (file == playing) R.string.stop else R.string.voice_play) { play(file) }
                .setText(if (file == playing) R.string.stop else R.string.voice_play)
            action(R.id.voice_save, R.string.save) { save(file) }
            action(R.id.voice_share, R.string.voice_share) { share(file) }
            action(R.id.voice_delete, R.string.delete) {
                confirm(R.string.delete) {
                    if (file == playing) stopPlaying()
                    file.delete()
                    voices.deleteShared()
                }
            }
        }
    }

    private fun confirm(title: Int, action: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(R.string.voice_delete_sure)
            .setPositiveButton(R.string.delete) { _, _ ->
                action()
                listVoices()
                show()
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun play(file: File) {
        val again = file == playing
        stopPlaying()
        if (again || voices.isRecording) return
        playing = file
        voices.play(file, fx) {
            runOnUiThread {
                playing = null
                listVoices()
            }
        }
        listVoices()
    }

    private fun stopPlaying() {
        voices.stopPlaying()
        if (playing == null) return
        playing = null
        listVoices()
    }

    private fun fileName() = "voice-${fx.name.lowercase()}.wav"

    private fun save(file: File) {
        saving = file
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/wav")
            .putExtra(Intent.EXTRA_TITLE, fileName())
        try {
            startActivityForResult(intent, 0)
        } catch (e: ActivityNotFoundException) {
            toast(R.string.file_failed)
        }
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val target = data?.data ?: return
        val file = saving ?: return
        if (result != RESULT_OK) return
        val effect = fx
        withFile({
            (contentResolver.openOutputStream(target, "wt") ?: throw IOException("No stream")).use { it.write(voices.export(file, effect)) }
        }) { toast(R.string.voice_saved) }
    }

    private fun share(file: File) {
        val effect = fx
        val name = fileName()
        withFile({ voices.shareable(file, effect, name) }) { uri ->
            val send = Intent(Intent.ACTION_SEND).setType("audio/wav").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri(name, uri) // Carries the permission to the chosen app.
            startActivity(Intent.createChooser(send, getString(R.string.voice_share)))
        }
    }
}
