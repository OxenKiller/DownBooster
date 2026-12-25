// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/** Recordings of the voice changer, kept as WAV files that only this app can see. */
class Voices(private val context: Context) {
    val folder = File(context.filesDir, "voices").apply { mkdirs() }

    /** Newest first. */
    val all get() = folder.listFiles { f -> f.extension == "wav" }.orEmpty().sortedByDescending { it.name }

    @Volatile private var recording = 0
    private var playing = 0
    /** The last one that really started. */
    private var heard = 0

    val isRecording get() = recording > 0

    /** Records until [stopRecording]. [done] gets the file, or null when it failed; not on the main thread. */
    @SuppressLint("MissingPermission") // The screen asks first; a refusal ends in the catch below.
    fun record(done: (File?) -> Unit) {
        val id = nextId()
        recording = id
        thread(name = "voice recorder") {
            val file = File(folder, "${System.currentTimeMillis()}.wav")
            var recorder: AudioRecord? = null
            val ok = try {
                val format = AudioFormat.CHANNEL_IN_MONO to AudioFormat.ENCODING_PCM_16BIT
                val size = maxOf(AudioRecord.getMinBufferSize(RATE, format.first, format.second), RATE / 5)
                recorder = AudioRecord(MediaRecorder.AudioSource.MIC, RATE, format.first, format.second, size * 2)
                check(recorder.state == AudioRecord.STATE_INITIALIZED) { "No microphone" }
                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone in use" }
                RandomAccessFile(file, "rw").use { out ->
                    out.write(header(0))
                    val buffer = ByteArray(size)
                    var total = 0
                    while (recording == id && total < LONGEST_S * RATE * 2) {
                        val count = recorder.read(buffer, 0, buffer.size)
                        check(count >= 0) { "Recording error $count" }
                        out.write(buffer, 0, count)
                        total += count
                    }
                    out.seek(0)
                    out.write(header(total))
                    total > RATE / 5 // Shorter than a tenth of a second is a slip.
                }
            } catch (e: RuntimeException) {
                Log.w(TAG, "Recording failed", e)
                false
            } catch (e: IOException) {
                Log.w(TAG, "Recording not saved", e)
                false
            } finally {
                recorder?.release()
            }
            if (recording == id) recording = 0
            if (!ok) file.delete()
            done(file.takeIf { ok })
        }
    }

    fun stopRecording() {
        recording = 0
    }

    private val handler = Handler(Looper.getMainLooper())
    private var onDone: (Boolean) -> Unit = {}
    private val out = SoundOut(context, RATE, AudioAttributes.CONTENT_TYPE_SPEECH) { failed ->
        if (heard == playing) { // Otherwise it was the one before, while the next is still being prepared.
            val done = onDone
            onDone = {}
            done(failed)
        }
    }

    /** Main thread only, like all about playing. [done] gets whether it failed. It doesn't run after [stopPlaying]. */
    fun play(file: File, effects: List<VoiceEffect>, done: (Boolean) -> Unit) = prepare({ ClipWave(changed(file, effects), loop = false) }, done)

    /** Plays it again and again, with [fx] free to change meanwhile. */
    fun listen(file: File, fx: LiveFx, done: (Boolean) -> Unit) = prepare({
        // The pause tells the end from the start.
        val sound = samples(file).soften() + FloatArray(RATE / 2)
        var at = 0
        Wave { block ->
            for (i in block.indices step 2) {
                val sample = fx.next(sound[at])
                block[i] = sample
                block[i + 1] = sample
                at = (at + 1) % sound.size
            }
            true
        }
    }, done)

    private fun prepare(make: () -> Wave, done: (Boolean) -> Unit) {
        stopPlaying()
        val id = nextId()
        playing = id
        onDone = done
        thread(name = "voice effect") {
            val wave = try {
                make()
            } catch (e: IOException) {
                Log.w(TAG, "Recording not readable", e)
                null
            }
            handler.post {
                if (playing != id) return@post
                heard = id
                if (wave == null || !out.play(wave)) {
                    stopPlaying()
                    done(true)
                }
            }
        }
    }

    fun stopPlaying() {
        playing = 0
        onDone = {}
        out.stop()
    }

    /** A complete WAV file with the effect applied. Slow for long recordings. */
    fun export(file: File, effects: List<VoiceEffect>): ByteArray = wav(changed(file, effects))

    private fun wav(samples: FloatArray): ByteArray {
        val sound = ShortArray(samples.size) { (samples[it] * 32767).toInt().coerceIn(-32768, 32767).toShort() }
        val data = ByteBuffer.allocate(sound.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.asShortBuffer().put(sound)
        return header(sound.size * 2) + data.array()
    }

    /** Soft at both ends, as a recording can start in the middle of a sound. */
    private fun changed(file: File, effects: List<VoiceEffect>) =
        effects.fold(samples(file)) { sound, fx -> fx.apply(sound, RATE) }.copyOf().soften()

    private fun samples(file: File): FloatArray {
        val bytes = file.readBytes()
        if (bytes.size <= HEADER) throw IOException("Empty recording")
        val samples = ShortArray((bytes.size - HEADER) / 2)
        ByteBuffer.wrap(bytes, HEADER, samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
        return FloatArray(samples.size) { samples[it] / 32768f }
    }

    /** Changes and returns itself. */
    private fun FloatArray.soften(): FloatArray {
        val edge = minOf(RATE / 200, size / 2)
        for (i in 0 until edge) {
            this[i] *= i / edge.toFloat()
            this[size - 1 - i] *= i / edge.toFloat()
        }
        return this
    }

    /** Keeps the part between two tenths of a second as a new recording. Not on the main thread. */
    fun cut(file: File, from: Int, to: Int): File {
        val all = samples(file)
        val part = all.copyOfRange((from * RATE / 10).coerceIn(0, all.size), (to * RATE / 10).coerceIn(0, all.size)).soften()
        if (part.isEmpty()) throw IOException("Nothing left")
        return File(folder, "${System.currentTimeMillis()}.wav").also { it.writeBytes(wav(part)) }
    }

    /** Plays only a part, to choose it with. */
    fun playPart(file: File, from: Int, to: Int, done: (Boolean) -> Unit) = prepare({
        val all = samples(file)
        ClipWave(all.copyOfRange((from * RATE / 10).coerceIn(0, all.size), (to * RATE / 10).coerceIn(0, all.size)).soften(), loop = false)
    }, done)

    /** Its length in tenths of a second. */
    fun tenths(file: File) = ((file.length() - HEADER) * 5 / RATE).toInt().coerceAtLeast(0)

    fun seconds(file: File) = ((file.length() - HEADER) / 2 / RATE).toInt().coerceAtLeast(0)

    private fun nextId() = ++lastId

    /** For sharing: [ShareProvider] hands out only what is in here. */
    fun shareable(file: File, effects: List<VoiceEffect>, name: String): Uri {
        val out = File(shareFolder(context).apply { mkdirs() }, name)
        deleteShared()
        out.writeBytes(export(file, effects))
        return Uri.Builder().scheme("content").authority(context.packageName + ".share").appendPath(name).build()
    }

    /** The copy made for the last share, so that nothing stays after a recording is deleted. */
    fun deleteShared() = shareFolder(context).listFiles().orEmpty().forEach { it.delete() }

    private fun header(bytes: Int): ByteArray = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()).putInt(36 + bytes).put("WAVEfmt ".toByteArray()).putInt(16)
        putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        put("data".toByteArray()).putInt(bytes)
    }.array()

    companion object {
        private const val TAG = "OpenBooster"
        const val RATE = 44_100
        private const val HEADER = 44
        private const val LONGEST_S = 180
        private var lastId = 0

        fun shareFolder(c: Context) = File(c.cacheDir, "share")
    }
}

/** Lets an app chosen by the user read the one file being shared. */
class ShareProvider : ContentProvider() {
    private fun file(uri: Uri): File {
        val name = uri.lastPathSegment.orEmpty()
        val file = File(Voices.shareFolder(context ?: throw FileNotFoundException()), name)
        // The name must not lead out of the folder.
        if (name.isEmpty() || File(name).name != name || name.startsWith(".") || !file.isFile) throw FileNotFoundException(name)
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read only")
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, columns: Array<out String>?, where: String?, args: Array<out String>?, order: String?): Cursor {
        val file = file(uri)
        val wanted = columns?.filter { it == OpenableColumns.DISPLAY_NAME || it == OpenableColumns.SIZE }
            ?: listOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(wanted.toTypedArray()).apply {
            addRow(wanted.map { if (it == OpenableColumns.SIZE) file.length() else file.name })
        }
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = "audio/wav"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, where: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<out String>?) = 0
}
