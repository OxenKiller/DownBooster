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
import android.view.View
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
    private val notes by lazy { VoiceNotes(this) }
    private var first: VoiceEffect = VoiceFx.ROBOT
    private var second: VoiceEffect = VoiceFx.NONE
    private val chosen get() = listOf(first, second)
    /** What the sliders say, and what is heard while they are moved. */
    private var draft = OwnFx("", pitch = 4)
        set(value) {
            field = value
            live?.wanted = value
            show()
        }
    private var live: LiveFx? = null
    private var playing: File? = null
    private var saving: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getString("fx")?.let { first = effect(it) }
        savedInstanceState?.getString("fx2")?.let { second = effect(it) }
        savedInstanceState?.getString("saving")?.let { saving = File(voices.folder, File(it).name) }
        val page = openPage(R.string.voice_title)
        note(page, R.string.voice_hint)
        button(page, { say(if (voices.isRecording) R.string.voice_stop else R.string.voice_record) }) { toggleRecording() }
        effectChoice(page, R.string.voice_effect, { first }) { first = it }
        effectChoice(page, R.string.voice_second, { second }) { second = it }
        addOwn(page)
        choice(page, R.string.voice_sort, VoiceSort.entries.indices.toList(), { notes.sort.ordinal }, {
            notes.sort = VoiceSort.entries[it]
            listVoices()
            show()
        }) { say(VoiceSort.entries[it].label) }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        findViewById<ViewGroup>(page).addView(list)
        button(page, { say(R.string.voice_delete_all) }, { voices.all.isNotEmpty() && !voices.isRecording }) {
            confirm(R.string.voice_delete_all) {
                stopPlaying()
                voices.all.forEach { it.delete() }
                notes.forgetNames()
                voices.deleteShared()
            }
        }
        note(page, R.string.voice_privacy)
        listVoices()
    }

    private fun label(fx: VoiceEffect) = when (fx) {
        is VoiceFx -> say(fx.label)
        is OwnFx -> fx.name
        else -> ""
    }

    /** Finds an effect again by [name]. */
    private fun effect(name: String): VoiceEffect =
        VoiceFx.entries.find { it.name == name } ?: notes.effects.find { "own:${it.name}" == name } ?: VoiceFx.NONE

    private fun name(fx: VoiceEffect) = if (fx is VoiceFx) fx.name else "own:${label(fx)}"

    private fun effectChoice(page: Int, title: Int, get: () -> VoiceEffect, set: (VoiceEffect) -> Unit) {
        button(page, { setting(title, label(get())) }) {
            val all = VoiceFx.entries + notes.effects
            AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(all.map(::label).toTypedArray(), all.indexOf(get())) { dialog, i ->
                    set(all[i])
                    stopPlaying()
                    show()
                    dialog.dismiss()
                }.showHere()
        }
    }

    /** The card to make effects with. */
    private fun addOwn(page: Int) {
        val card = group(page, "voice.own", R.string.voice_own, R.drawable.ic_microphone) { say(R.string.voice_own_about) }
        whenOpen(card) {
            button(card, { say(if (live != null) R.string.stop else R.string.voice_own_listen) }, { voices.all.isNotEmpty() && !voices.isRecording }) {
                if (live != null) stopPlaying() else listen()
            }
            slider(card, R.string.voice_own_pitch, -12..12, 1, { draft.pitch }, { draft = draft.copy(pitch = it) }) { if (it > 0) "+$it" else "$it" }
            slider(card, R.string.voice_robot, 0..100, 5, { draft.robot }, { draft = draft.copy(robot = it) }) { "$it%" }
            slider(card, R.string.voice_echo, 0..100, 5, { draft.echo }, { draft = draft.copy(echo = it) }) { "$it%" }
            slider(card, R.string.voice_own_rough, 0..100, 5, { draft.rough }, { draft = draft.copy(rough = it) }) { "$it%" }
            button(card, { say(R.string.voice_own_save) }) {
                askName(R.string.voice_own_save, R.string.save_hint, draft.name) { name ->
                    val made = draft.copy(name = name.take(60))
                    notes.effects = notes.effects.filter { it.name != made.name } + made
                    if ((second as? OwnFx)?.name == made.name) second = made
                    draft = made
                    first = made
                    show()
                }
            }
            button(card, { say(R.string.voice_own_change) }, { notes.effects.isNotEmpty() }) { pickOwn(R.string.voice_own_change) { draft = it } }
            button(card, { say(R.string.voice_own_delete) }, { notes.effects.isNotEmpty() }) {
                pickOwn(R.string.voice_own_delete) { gone ->
                    confirm(R.string.voice_own_delete) {
                        notes.effects -= gone
                        if (first == gone) first = VoiceFx.NONE
                        if (second == gone) second = VoiceFx.NONE
                    }
                }
            }
        }
    }

    private fun pickOwn(title: Int, action: (OwnFx) -> Unit) {
        val all = notes.effects
        AlertDialog.Builder(this).setTitle(title).setItems(all.map { it.name }.toTypedArray()) { _, i -> action(all[i]) }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    /** Plays the recording at the top of the list with the effect of the sliders. */
    private fun listen() {
        val file = sorted().firstOrNull() ?: return
        stopPlaying()
        val fx = LiveFx(Voices.RATE, draft)
        live = fx
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        voices.listen(file, fx, ::ended)
        show()
    }

    /** Playing has ended by itself, or because it [failed]. */
    private fun ended(failed: Boolean) {
        if (failed && started) toast(R.string.tools_failed)
        stopPlaying()
        show()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("fx", name(first))
        out.putString("fx2", name(second))
        out.putString("saving", saving?.name)
    }

    override fun onStop() {
        voices.stopRecording() // Never listen in the background.
        stopPlaying()
        super.onStop()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (code != ASK_MICROPHONE || results.isEmpty()) return // Empty when the question was interrupted.
        if (results[0] == PackageManager.PERMISSION_GRANTED) toggleRecording() else toast(R.string.voice_no_microphone)
    }

    private fun toggleRecording() {
        if (voices.isRecording) {
            voices.stopRecording()
        } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ASK_MICROPHONE)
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

    private fun sorted() = voices.all.let { all ->
        when (notes.sort) {
            VoiceSort.NEWEST -> all
            VoiceSort.OLDEST -> all.reversed()
            VoiceSort.NAME -> all.sortedBy { nameOf(it).lowercase() }
            VoiceSort.LONGEST -> all.sortedByDescending { it.length() }
        }
    }

    /** What the user called it, or when it was made. */
    private fun nameOf(file: File): String {
        notes.name(file)?.let { return it }
        val time = Date(file.nameWithoutExtension.toLongOrNull() ?: file.lastModified())
        return DateFormat.getMediumDateFormat(this).format(time) + ", " + DateFormat.getTimeFormat(this).format(time)
    }

    private fun listVoices() {
        list.removeAllViews()
        for (file in sorted()) {
            val row = layoutInflater.inflate(R.layout.voice_row, list, false)
            list.addView(row)
            val name = nameOf(file)
            val seconds = voices.seconds(file)
            row.findViewById<TextView>(R.id.voice_name).text = say(R.string.voice_name, name, seconds / 60, seconds % 60)
            fun action(id: Int, label: Int, action: () -> Unit) = row.findViewById<Button>(id).apply {
                contentDescription = say(label) + ", " + name
                setOnClickListener { action() }
            }
            action(R.id.voice_more, R.string.voice_more) { more(file) }
            action(R.id.voice_play, if (file == playing) R.string.stop else R.string.voice_play) { play(file) }
                .setText(if (file == playing) R.string.stop else R.string.voice_play)
            action(R.id.voice_save, R.string.save) { save(file) }
            action(R.id.voice_share, R.string.voice_share) { share(file) }
            action(R.id.voice_delete, R.string.delete) {
                confirm(R.string.delete) {
                    if (file == playing) stopPlaying()
                    file.delete()
                    notes.rename(file, null)
                    voices.deleteShared()
                }
            }
        }
    }

    private fun more(file: File) {
        val names = arrayOf(say(R.string.rename), say(R.string.voice_trim))
        AlertDialog.Builder(this).setTitle(nameOf(file)).setItems(names) { _, i ->
            if (i == 1) trim(file) else askName(R.string.rename, null, nameOf(file)) {
                notes.rename(file, it)
                listVoices()
            }
        }.setNegativeButton(android.R.string.cancel, null).showHere()
    }

    /** Asks for the part to keep. The original stays. */
    private fun trim(file: File) {
        stopPlaying()
        val length = voices.tenths(file)
        if (length < 2) return toast(R.string.voice_trim_short)
        var from = 0
        var to = length
        val space = (16 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, 0, space, 0)
        }
        val shows = mutableListOf<() -> Unit>()
        fun bar(label: Int, get: () -> Int, set: (Int) -> Unit) {
            val row = layoutInflater.inflate(R.layout.slider, box, false)
            box.addView(row)
            val bar = row.findViewById<LevelBar>(R.id.bar)
            bar.form = LevelBar.Form.WIDE
            bar.name = say(label)
            bar.contentDescription = bar.name
            bar.max = length
            fun change(new: Int) {
                set(new)
                shows.forEach { it() }
            }
            bar.onSlide = ::change
            for ((id, by, about) in listOf(Triple(R.id.less, -1, R.string.less), Triple(R.id.more, 1, R.string.more))) row.findViewById<View>(id).run {
                contentDescription = say(about, bar.name)
                setOnClickListener { change(get() + by) }
                countEveryTap()
            }
            shows += {
                bar.value = get()
                bar.text = say(R.string.voice_seconds, get() / 10f)
            }
        }
        bar(R.string.voice_trim_from, { from }) { from = it.coerceIn(0, to - 1) }
        bar(R.string.voice_trim_to, { to }) { to = it.coerceIn(from + 1, length) }
        shows.forEach { it() }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.voice_trim).setMessage(say(R.string.voice_trim_hint)).setView(box)
            .setPositiveButton(R.string.save) { _, _ ->
                val name = say(R.string.voice_trimmed, nameOf(file))
                withFile({ voices.cut(file, from, to) }) {
                    notes.rename(it, name)
                    listVoices()
                    show()
                }
            }
            .setNeutralButton(R.string.voice_play, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { stopPlaying() }
            .showHere() ?: return
        // Set here, as it would close the dialog otherwise.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { voices.playPart(file, from, to, ::ended) }
    }

    private fun confirm(title: Int, action: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(say(R.string.voice_delete_sure))
            .setPositiveButton(R.string.delete) { _, _ ->
                action()
                listVoices()
                show()
            }
            .setNegativeButton(android.R.string.cancel, null).showHere()
    }

    private fun play(file: File) {
        val again = file == playing
        stopPlaying()
        if (again || voices.isRecording) return
        playing = file
        voices.play(file, chosen, ::ended)
        listVoices()
        show()
    }

    private fun stopPlaying() {
        voices.stopPlaying()
        if (live != null) {
            live = null
            if (!voices.isRecording) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (playing == null) return
        playing = null
        listVoices()
    }

    private fun fileName() = chosen.filter { it != VoiceFx.NONE }.map { it.key }.ifEmpty { listOf(VoiceFx.NONE.key) }.joinToString("-", "voice-", ".wav")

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
        val effects = chosen
        withFile({
            (contentResolver.openOutputStream(target, "wt") ?: throw IOException("No stream")).use { it.write(voices.export(file, effects)) }
        }) { toast(R.string.voice_saved) }
    }

    private fun share(file: File) {
        val effects = chosen
        val name = fileName()
        withFile({ voices.shareable(file, effects, name) }) { uri ->
            val send = Intent(Intent.ACTION_SEND).setType("audio/wav").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri(name, uri) // Carries the permission to the chosen app.
            startActivity(Intent.createChooser(send, say(R.string.voice_share)))
        }
    }

    private companion object {
        /** Not 0, which the question about notifications uses. */
        const val ASK_MICROPHONE = 1
    }
}
