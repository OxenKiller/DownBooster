// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.TypedValue
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What the spectrum shows. The names are saved, so keep them. All of it comes from the music as it is before
 * the boost: [levels] are for how loud it is, the others for its deep to high notes.
 */
enum class SpectrumStyle(val label: Int, val height: Int = 64, val levels: Boolean = false, val alive: Boolean = false) {
    BARS(R.string.spectrum_bars), WAVE(R.string.spectrum_wave), CIRCLE(R.string.shape_circle, 160),
    DOTS(R.string.spectrum_dots), LAVA(R.string.spectrum_lava, 96, alive = true), SKYLINE(R.string.spectrum_skyline, 96),
    SONAR(R.string.spectrum_sonar, 160, alive = true),
    LEVELS(R.string.spectrum_levels, levels = true), NEEDLE(R.string.spectrum_needle, 150, levels = true),
    VOLCANO(R.string.spectrum_volcano, 140, levels = true, alive = true),
    POT(R.string.spectrum_pot, 120, levels = true, alive = true), BOSS(R.string.spectrum_boss, levels = true),
    WEATHER(R.string.spectrum_weather, 120, levels = true, alive = true),
    LIZARD(R.string.spectrum_lizard, 110, levels = true, alive = true), ORCHESTRA(R.string.spectrum_orchestra, 84, alive = true);

    val available get() = (this != LIZARD && this != ORCHESTRA) || Looks.lizard
}

/** Draws every [SpectrumStyle] but the bars, which [SpectrumView] does itself. */
class SpectrumPainter(private val context: Context, private val style: SpectrumStyle, private val color: Int) {
    private val calm get() = Stillness.wanted()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.themeColor(R.attr.obText)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, context.resources.displayMetrics)
    }
    private val density = context.resources.displayMetrics.density
    private val back = context.themeColor(R.attr.obBackground)
    private val track = context.themeColor(R.attr.obTrack)
    private val dim = context.themeColor(R.attr.obTextDim)
    private val path = Path()
    private val box = RectF()
    private val lizard by lazy { Lizard(context) }
    private val mood = Lizard.Mood(headphones = true)
    private val peakName = context.say(R.string.level_peak)
    private val bossName = context.say(R.string.boss_name)
    private val averageName = context.say(R.string.level_average)

    /** Blue and orange can be told apart by nearly everyone, and the stripes by all. */
    private val quiet: Int
    private val loud: Int

    init {
        val dark = Color.luminance(back) < 0.18f
        quiet = if (!Looks.safeMeters) color else if (dark) 0xFF56B4E9.toInt() else 0xFF0072B2.toInt()
        loud = if (!Looks.safeMeters) context.themeColor(R.attr.obText) else if (dark) 0xFFE69F00.toInt() else 0xFF9A4F00.toInt()
    }

    /** [notes] from deep to high, each from 0 to 1. [peak] and [average] in dB below the loudest that is possible. */
    fun draw(canvas: Canvas, w: Float, h: Float, notes: FloatArray, peak: Float, average: Float, time: Long) {
        paint.style = Paint.Style.FILL
        paint.color = color
        val seconds = if (calm) 0f else time % 3_600_000 / 1000f
        when (style) {
            SpectrumStyle.BARS -> Unit
            SpectrumStyle.WAVE -> wave(canvas, w, h, notes)
            SpectrumStyle.CIRCLE -> circle(canvas, w, h, notes)
            SpectrumStyle.DOTS -> dots(canvas, w, h, notes)
            SpectrumStyle.LAVA -> lava(canvas, w, h, notes, seconds)
            SpectrumStyle.SKYLINE -> skyline(canvas, w, h, notes)
            SpectrumStyle.SONAR -> sonar(canvas, w, h, notes, seconds)
            SpectrumStyle.LEVELS -> levels(canvas, w, h, peak, average)
            SpectrumStyle.NEEDLE -> needle(canvas, w, h, peak, average)
            SpectrumStyle.VOLCANO -> volcano(canvas, w, h, strength(average), seconds)
            SpectrumStyle.POT -> pot(canvas, w, h, strength(average), seconds)
            SpectrumStyle.BOSS -> boss(canvas, w, h, strength(average))
            SpectrumStyle.WEATHER -> weather(canvas, w, h, strength(average), seconds)
            SpectrumStyle.ORCHESTRA -> orchestra(canvas, w, h, notes, seconds)
            SpectrumStyle.LIZARD -> {
                val level = strength(average)
                val hop = if (calm) 0f else level * h * 0.22f * (0.5f + 0.5f * sin(seconds * 9))
                mood.asleep = level == 0f
                mood.step = if (calm) 0f else seconds * 2 * level
                lizard.draw(canvas, w / 2 - h * 0.8f, h * 0.98f - hop, h * 1.6f, mood)
            }
        }
    }

    /** One lizard for each part of the music, from the deep notes to the high ones. */
    private fun orchestra(canvas: Canvas, w: Float, h: Float, notes: FloatArray, seconds: Float) {
        val slot = w / PLAYERS
        for (i in 0 until PLAYERS) {
            val from = notes.size * i / PLAYERS
            var note = 0f
            for (n in from until notes.size * (i + 1) / PLAYERS) note = maxOf(note, notes[n])
            mood.asleep = note < 0.05f
            mood.step = if (calm) 0f else seconds * 2 * note + i * 0.2f
            val size = minOf(slot * 0.94f, h * 1.3f)
            lizard.draw(canvas, i * slot + (slot - size) / 2, h * 0.98f - if (calm) 0f else note * h * 0.4f, size, mood)
        }
    }

    /** The louder the music, the higher the lid. */
    private fun pot(canvas: Canvas, w: Float, h: Float, level: Float, seconds: Float) {
        val x = w / 2
        val wide = h * 0.55f
        val top = h * 0.5f
        val rattle = if (calm) 0f else sin(seconds * 40) * level * h * 0.012f
        val lid = top - level * level * h * 0.22f + rattle
        paint.color = color
        if (level > 0) for (i in 0 until BUBBLES) {
            val rise = if (calm) (i + 0.5f) / BUBBLES else (seconds * 0.6f + i * 0.37f) % 1f
            val side = ((i * 4 % BUBBLES) / (BUBBLES - 1f) - 0.5f) * 1.9f
            // Under the lid until it boils over, then down both sides.
            if (level > BOILING) canvas.drawCircle(x + side * wide * (1 + 0.15f * rise), top + rise * h * 0.35f, h * 0.035f, paint)
            else canvas.drawCircle(x + side * wide * 0.8f, top - rise * (top - lid), h * 0.02f, paint)
        }
        paint.color = dim
        box.set(x - wide, top, x + wide, h * 0.97f)
        canvas.drawRoundRect(box, h * 0.1f, h * 0.1f, paint)
        for (side in SIDES) {
            box.set(x + side * wide - h * 0.07f, h * 0.6f, x + side * wide + h * 0.07f, h * 0.68f)
            canvas.drawRoundRect(box, h * 0.04f, h * 0.04f, paint)
        }
        box.set(x - wide * 1.04f, lid - h * 0.07f, x + wide * 1.04f, lid)
        canvas.drawRoundRect(box, h * 0.035f, h * 0.035f, paint)
        canvas.drawCircle(x, lid - h * 0.1f, h * 0.045f, paint)
    }

    /** Loud music hurts the boss. It feels better in every pause. */
    private fun boss(canvas: Canvas, w: Float, h: Float, level: Float) {
        letters.textAlign = Paint.Align.LEFT
        canvas.drawText(bossName, 0f, -letters.ascent(), letters)
        val top = letters.textSize * 1.4f
        val left = 1 - level
        paint.color = track
        box.set(0f, top, w, h * 0.92f)
        canvas.drawRoundRect(box, 4 * density, 4 * density, paint)
        paint.color = if (left < 0.3f) loud else quiet
        box.right = w * left
        canvas.drawRoundRect(box, 4 * density, 4 * density, paint)
        if (left < 0.3f && Looks.safeMeters) stripes(canvas, box.left, box.top, box.right, box.bottom)
        paint.color = back
        for (i in 1 until 10) canvas.drawRect(w * i / 10 - density, top, w * i / 10 + density, h * 0.92f, paint)
    }

    /** Sun for quiet music, clouds and rain for more, and lightning when it is loud. */
    private fun weather(canvas: Canvas, w: Float, h: Float, level: Float, seconds: Float) {
        val x = w / 2
        val y = h * 0.4f
        val cloudy = ((level - 0.35f) / 0.3f).coerceIn(0f, 1f)
        paint.color = 0xFFFFB300.toInt()
        val sun = x - h * 0.28f * cloudy
        canvas.drawCircle(sun, y, h * 0.2f, paint)
        paint.strokeWidth = h * 0.03f
        for (i in 0 until 8) {
            val turned = PI * i / 4 + seconds * 0.2f
            val dx = cos(turned).toFloat() * h
            val dy = sin(turned).toFloat() * h
            canvas.drawLine(sun + dx * 0.25f, y + dy * 0.25f, sun + dx * 0.32f, y + dy * 0.32f, paint)
        }
        if (cloudy == 0f) return
        paint.color = faded(dim, (255 * cloudy).toInt())
        for ((side, up, size) in CLOUD) canvas.drawCircle(x + side * h, y + up * h, size * h, paint)
        box.set(x - h * 0.34f, y + h * 0.02f, x + h * 0.4f, y + h * 0.2f)
        canvas.drawRoundRect(box, h * 0.09f, h * 0.09f, paint)
        if (level > 0.6f) {
            paint.color = color
            for (i in 0 until 6) {
                val fall = if (calm) 0.4f else (seconds * 1.4f + i * 0.37f) % 1f
                val at = x + (i - 2.5f) * h * 0.11f
                canvas.drawLine(at, y + h * (0.24f + 0.26f * fall), at - h * 0.02f, y + h * (0.31f + 0.26f * fall), paint)
            }
        }
        if (level > 0.85f) {
            paint.color = 0xFFFFC107.toInt()
            path.rewind()
            path.moveTo(x + h * 0.08f, y + h * 0.18f)
            path.lineTo(x - h * 0.06f, y + h * 0.38f)
            path.lineTo(x + h * 0.02f, y + h * 0.38f)
            path.lineTo(x - h * 0.03f, y + h * 0.56f)
            path.lineTo(x + h * 0.13f, y + h * 0.32f)
            path.lineTo(x + h * 0.05f, y + h * 0.32f)
            path.close()
            canvas.drawPath(path, paint)
        }
    }

    private fun faded(color: Int, strength: Int) = Color.argb(strength, Color.red(color), Color.green(color), Color.blue(color))

    private fun strength(db: Float) = ((db - SILENT) / -SILENT).coerceIn(0f, 1f)

    private fun wave(canvas: Canvas, w: Float, h: Float, notes: FloatArray) {
        val slot = w / (notes.size - 1)
        val middle = h / 2
        path.rewind()
        path.moveTo(0f, middle - notes[0] * middle)
        fun to(i: Int, before: Int, side: Int) {
            val y = middle - side * (notes[i] * middle).coerceAtLeast(density)
            val old = middle - side * (notes[before] * middle).coerceAtLeast(density)
            path.cubicTo((i + before) / 2f * slot, old, (i + before) / 2f * slot, y, i * slot, y)
        }
        for (i in 1 until notes.size) to(i, i - 1, 1)
        path.lineTo(w, middle + notes.last() * middle)
        for (i in notes.size - 2 downTo 0) to(i, i + 1, -1)
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun circle(canvas: Canvas, w: Float, h: Float, notes: FloatArray) {
        val inner = h * 0.22f
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = h * 0.025f
        // The same on both sides, from the deep notes below to the high ones above.
        for ((i, note) in notes.withIndex()) for (side in SIDES) {
            val turned = PI / 2 + side * PI * (i + 0.5) / notes.size
            val dx = cos(turned).toFloat()
            val dy = sin(turned).toFloat()
            val end = inner + (0.02f + note * 0.24f) * h
            canvas.drawLine(w / 2 + dx * inner, h / 2 + dy * inner, w / 2 + dx * end, h / 2 + dy * end, paint)
        }
    }

    private fun dots(canvas: Canvas, w: Float, h: Float, notes: FloatArray) {
        val slot = w / notes.size
        val each = h / ROWS
        val size = minOf(slot, each) * 0.36f
        for ((i, note) in notes.withIndex()) for (row in 0 until ROWS) {
            val on = note * ROWS > row + 0.4f
            paint.color = if (on) color else track
            canvas.drawCircle((i + 0.5f) * slot, h - (row + 0.5f) * each, if (on) size else size * 0.6f, paint)
        }
    }

    private fun lava(canvas: Canvas, w: Float, h: Float, notes: FloatArray, seconds: Float) {
        val blobs = notes.size / 3
        val slot = w / blobs
        box.set(0f, h * 0.9f, w, h * 1.1f)
        canvas.drawRoundRect(box, h * 0.1f, h * 0.1f, paint)
        for (i in 0 until blobs) {
            val level = maxOf(notes[i * 3], notes[i * 3 + 1], notes[i * 3 + 2])
            val size = minOf(slot * 0.55f, h * (0.06f + 0.16f * level))
            val y = h * (0.9f - level * 0.6f) + sin(seconds * 1.7f + i * 1.3f) * h * 0.05f * level
            val x = (i + 0.5f) * slot + sin(seconds + i) * slot * 0.15f * level
            canvas.drawCircle(x, y.coerceAtLeast(size), size, paint)
            if (level > 0.45f) canvas.drawCircle(x, (y + h * 0.9f) / 2, size * 0.5f, paint) // A drop on its way.
        }
    }

    private fun skyline(canvas: Canvas, w: Float, h: Float, notes: FloatArray) {
        val slot = w / notes.size
        val window = slot * 0.2f
        for ((i, note) in notes.withIndex()) {
            val left = i * slot + slot * 0.06f
            val top = h * (1 - 0.06f - 0.9f * note)
            paint.color = color
            canvas.drawRect(left, top, left + slot * 0.88f, h, paint)
            if (i % 5 == 2) canvas.drawRect(left + slot * 0.4f, top - h * 0.05f, left + slot * 0.48f, top, paint)
            paint.color = back
            var y = top + window
            var floor = 0
            while (y + window < h) {
                for (side in 0..1) if ((i * 7 + floor * 3 + side * 5) % 4 != 0) {
                    val x = left + slot * (0.16f + side * 0.36f)
                    canvas.drawRect(x, y, x + window, y + window, paint)
                }
                y += window * 2
                floor++
            }
        }
    }

    private fun sonar(canvas: Canvas, w: Float, h: Float, notes: FloatArray, seconds: Float) {
        val x = w / 2
        val y = h / 2
        val r = h * 0.48f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density
        paint.color = track
        for (i in 1..3) canvas.drawCircle(x, y, r * i / 3, paint)
        val sweep = seconds * 90 % 360
        if (!calm) {
            val turned = Math.toRadians(sweep.toDouble())
            paint.color = color
            paint.strokeWidth = 2 * density
            canvas.drawLine(x, y, x + cos(turned).toFloat() * r, y + sin(turned).toFloat() * r, paint)
        }
        paint.style = Paint.Style.FILL
        for ((i, note) in notes.withIndex()) {
            if (note <= 0f) continue
            val angle = i * 360f / notes.size
            val far = r * (0.3f + 0.65f * (i * 7 % notes.size) / notes.size)
            val passed = (sweep - angle + 360) % 360 / 360
            paint.color = color
            paint.alpha = if (calm) 255 else (255 * (1 - passed * 0.8f)).toInt()
            val turned = Math.toRadians(angle.toDouble())
            canvas.drawCircle(x + cos(turned).toFloat() * far, y + sin(turned).toFloat() * far, r * 0.11f * note, paint)
        }
    }

    private val written = mutableMapOf<Int, String>()

    /** Kept, because the same few hundred texts are drawn again and again. */
    private fun db(value: Float) = if (value <= SILENT) "–" else written.getOrPut((value * 10).roundToInt()) { context.say(R.string.db, value) }

    private fun levels(canvas: Canvas, w: Float, h: Float, peak: Float, average: Float) {
        val label = maxOf(letters.measureText(peakName), letters.measureText(averageName)) + 12 * density
        val value = letters.measureText(db(-88.8f)) + 12 * density
        val each = h / 2
        for (i in 0..1) {
            val name = if (i == 0) peakName else averageName
            val level = if (i == 0) peak else average
            val top = (i + 0.2f) * each
            val bottom = (i + 0.8f) * each
            val line = (top + bottom) / 2 - (letters.ascent() + letters.descent()) / 2
            letters.textAlign = Paint.Align.LEFT
            canvas.drawText(name, 0f, line, letters)
            letters.textAlign = Paint.Align.RIGHT
            canvas.drawText(db(level), w, line, letters)
            val left = label
            val room = (w - label - value).coerceAtLeast(1f)
            paint.color = track
            canvas.drawRect(left, top, left + room, bottom, paint)
            val end = left + room * strength(level)
            val limit = left + room * strength(LOUD)
            paint.color = quiet
            canvas.drawRect(left, top, minOf(end, limit), bottom, paint)
            if (end > limit) {
                paint.color = loud
                canvas.drawRect(limit, top, end, bottom, paint)
                if (Looks.safeMeters) stripes(canvas, limit, top, end, bottom)
            }
        }
    }

    private fun stripes(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        canvas.save()
        canvas.clipRect(left, top, right, bottom)
        paint.color = back
        paint.strokeWidth = 2 * density
        var x = left - (bottom - top)
        while (x < right) {
            canvas.drawLine(x, bottom, x + bottom - top, top, paint)
            x += 6 * density
        }
        canvas.restore()
    }

    private fun needle(canvas: Canvas, w: Float, h: Float, peak: Float, average: Float) {
        val r = minOf(h * 0.95f, w * 0.6f)
        val x = w / 2
        val y = h * 1.02f
        fun angle(db: Float) = 270 - SPREAD + 2 * SPREAD * strength(db)
        box.set(x - r * 0.8f, y - r * 0.8f, x + r * 0.8f, y + r * 0.8f)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeWidth = 3 * density
        paint.color = quiet
        canvas.drawArc(box, angle(SILENT), angle(LOUD) - angle(SILENT), false, paint)
        paint.color = loud
        paint.strokeWidth = 8 * density // Thicker too, not only another color.
        canvas.drawArc(box, angle(LOUD), angle(0f) - angle(LOUD), false, paint)
        letters.textAlign = Paint.Align.CENTER
        for (mark in MARKS) {
            val turned = Math.toRadians(angle(mark.toFloat()).toDouble())
            canvas.drawText(mark.toString(), x + cos(turned).toFloat() * r * 0.92f, y + sin(turned).toFloat() * r * 0.9f, letters)
        }
        fun hand(db: Float, width: Float, color: Int, from: Float) {
            val turned = Math.toRadians(angle(db).toDouble())
            val dx = cos(turned).toFloat()
            val dy = sin(turned).toFloat()
            paint.strokeWidth = width * density
            paint.color = color
            canvas.drawLine(x + dx * r * from, y + dy * r * from, x + dx * r * 0.78f, y + dy * r * 0.78f, paint)
        }
        hand(peak, 2f, dim, 0.62f) // Short: the loudest moments. Long: the average.
        hand(average, 3f, letters.color, 0.12f)
        canvas.drawText(averageName + " " + db(average), x, y - r * 0.3f, letters)
    }

    private fun volcano(canvas: Canvas, w: Float, h: Float, level: Float, seconds: Float) {
        val x = w / 2
        val top = h * 0.55f
        // Stones fly in curves of their own, further when it is louder.
        if (level > 0) for (i in 0 until STONES) {
            val flight = if (calm) (i + 0.5f) / STONES else (seconds * 0.8f + i * 0.37f) % 1f
            val side = ((i * 5 % STONES) / (STONES - 1f) - 0.5f) * 2
            val up = 4 * flight * (1 - flight) * level * h * 0.55f
            paint.color = if (i % 3 == 0) loud else color
            canvas.drawCircle(x + side * flight * level * w * 0.22f, top - up, h * (0.015f + 0.02f * level), paint)
        }
        paint.color = dim
        path.rewind()
        path.moveTo(x - h * 0.75f, h)
        path.lineTo(x - h * 0.14f, top)
        path.lineTo(x + h * 0.14f, top)
        path.lineTo(x + h * 0.75f, h)
        path.close()
        canvas.drawPath(path, paint)
        paint.color = color
        box.set(x - h * 0.12f, top - h * 0.03f, x + h * 0.12f, top + h * 0.03f)
        canvas.drawOval(box, paint)
        for ((i, at) in STREAMS.withIndex()) {
            val long = level * h * (0.4f - i * 0.08f)
            box.set(x + at * h - h * 0.025f, top, x + at * h + h * 0.025f, top + long)
            canvas.drawRoundRect(box, h * 0.025f, h * 0.025f, paint)
        }
    }

    companion object {
        /** In dB: the quietest and the start of the loud part of the meters. */
        const val SILENT = -60f
        private const val LOUD = -6f
        private const val SPREAD = 50f
        private const val ROWS = 8
        private const val STONES = 11
        private const val PLAYERS = 6
        private const val BUBBLES = 9
        private const val BOILING = 0.8f
        /** To the side, up and size of each part. */
        private val CLOUD = listOf(Triple(-0.2f, 0.06f, 0.14f), Triple(0f, -0.04f, 0.2f), Triple(0.22f, 0.04f, 0.16f))
        private val SIDES = listOf(-1, 1)
        private val MARKS = listOf(-60, -40, -20, -6, 0)
        private val STREAMS = listOf(0f, -0.07f, 0.075f)
    }
}
