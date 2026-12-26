// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.AudioManager
import android.os.SystemClock
import kotlin.math.cos
import kotlin.math.sin

/** How a dial is drawn. The names are saved, so keep them. */
enum class KnobStyle(val label: Int) {
    PLAIN(R.string.knob_plain), VINTAGE(R.string.preset_old_radio), MINIMAL(R.string.knob_minimal),
    NEON(R.string.knob_neon), RECORD(R.string.icon_record), CHEESE(R.string.knob_cheese), TUBE(R.string.knob_tube), LIZARD(R.string.knob_lizard),
}

/** Draws every [KnobStyle] but the plain one, which [KnobView] does itself. */
class KnobPainter(context: Context, private val style: KnobStyle) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val track = context.themeColor(R.attr.obTrack)
    private val plain = context.themeColor(R.attr.obText)
    private val dim = context.themeColor(R.attr.obTextDim)
    private val box = RectF()
    private val wedge = Path()

    /** The color for the text in the middle. */
    var ink = plain
        private set
    /** The color for the small text. */
    var smallInk = dim
        private set

    private lateinit var canvas: Canvas
    private var x = 0f
    private var y = 0f
    private var r = 0f

    /** [part] of the way from the lowest to the highest value, with [color] for what is lit. */
    fun draw(canvas: Canvas, x: Float, y: Float, r: Float, part: Float, color: Int, on: Boolean) {
        this.canvas = canvas
        this.x = x
        this.y = y
        this.r = r
        ink = if (on) plain else dim
        smallInk = dim
        val angle = KnobView.START + KnobView.SWEEP * part
        when (style) {
            KnobStyle.PLAIN -> Unit
            KnobStyle.VINTAGE -> vintage(angle, color, on)
            KnobStyle.MINIMAL -> {
                arc(0.92f, 0.035f, KnobView.SWEEP, track)
                arc(0.92f, 0.035f, KnobView.SWEEP * part, color)
                dot(angle, 0.92f, 0.06f, color)
            }
            KnobStyle.NEON -> {
                arc(0.9f, 0.02f, KnobView.SWEEP, track)
                if (on) for ((width, strength) in GLOW) arc(0.9f, width, KnobView.SWEEP * part, faded(color, strength))
                arc(0.9f, 0.05f, KnobView.SWEEP * part, color)
                ring(0.7f, 0.05f, faded(color, if (on) 60 else 30))
                ring(0.7f, 0.015f, color)
            }
            KnobStyle.RECORD -> record(angle, part, color)
            KnobStyle.CHEESE -> cheese(part, on)
            KnobStyle.TUBE -> tube(angle, part, on)
            KnobStyle.LIZARD -> curled(angle, part, color, on)
        }
    }

    private fun vintage(angle: Float, color: Int, on: Boolean) {
        for (i in 0..10) ray(KnobView.START + KnobView.SWEEP * i / 10, 0.9f, 1.02f, 0.03f, dim)
        disc(0.8f, 0xFF2B211B.toInt())
        for (i in 0 until 36) ray(angle + i * 10, 0.72f, 0.79f, 0.035f, 0xFF4A3A30.toInt())
        val cap = if (on) 0xFFE8D9B5.toInt() else 0xFFB3AB98.toInt()
        disc(0.6f, cap)
        ring(0.6f, 0.03f, 0xFFB89B5E.toInt())
        ray(angle, 0.64f, 0.88f, 0.06f, color)
        ink = 0xFF2B1D10.toInt()
        smallInk = 0xFF4A3A2A.toInt()
    }

    private fun record(angle: Float, part: Float, color: Int) {
        arc(0.98f, 0.04f, KnobView.SWEEP, track)
        arc(0.98f, 0.04f, KnobView.SWEEP * part, color)
        disc(0.91f, 0xFF101010.toInt())
        for (i in 0 until 7) ring(0.55f + i * 0.05f, 0.008f, 0xFF3A3A3A.toInt())
        // Two gleams that turn with it.
        for (side in 0..1) for (i in 0 until 3) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = r * 0.03f
            paint.color = 0x40FFFFFF
            around(0.62f + i * 0.1f)
            canvas.drawArc(box, angle + side * 180 - 12, 24f, false, paint)
        }
        disc(0.48f, color)
        ray(angle, 0.42f, 0.47f, 0.05f, 0xFF101010.toInt())
        ink = Colors.strongest(color)
        smallInk = ink
    }

    /** A lizard curled up around the number. Its tail points at the boost. */
    private fun curled(angle: Float, part: Float, color: Int, on: Boolean) {
        arc(1f, 0.03f, KnobView.SWEEP, track)
        arc(1f, 0.03f, KnobView.SWEEP * part, color)
        val skin = if (on) color else dim
        // The body gets thinner towards the tail, which bends outward at the end.
        for (i in 0..CURLS) {
            val along = i / CURLS.toFloat()
            val out = 0.71f + if (along > 0.8f) (along - 0.8f) * 0.9f else 0f
            dot(angle - 250 * (1 - along), out, 0.1f * (1 - along) + 0.025f, skin)
        }
        val head = angle - 250
        dot(head - 7, 0.71f, 0.125f, skin)
        dot(head - 15, 0.7f, 0.09f, skin)
        dot(head - 10, 0.77f, 0.035f, 0xFFFFFFFF.toInt())
        dot(head - 11, 0.77f, 0.018f, 0xFF000000.toInt())
        for (foot in FEET) for (side in SIDES) dot(head + foot, 0.71f + side * 0.13f, 0.035f, skin)
    }

    /** An amplifier tube. It glows warmer the further it is turned. */
    private fun tube(angle: Float, part: Float, on: Boolean) {
        val heat = 0xFFFF9A3C.toInt()
        arc(0.98f, 0.04f, KnobView.SWEEP, track)
        arc(0.98f, 0.04f, KnobView.SWEEP * part, heat)
        disc(0.88f, 0xFF1B1512.toInt())
        if (on) for (i in 5 downTo 1) disc(0.14f * i + 0.1f, faded(heat, (12 + 30 * part).toInt()))
        ring(0.86f, 0.03f, 0xFF8C8078.toInt())
        ring(0.62f, 0.025f, if (on) faded(heat, (110 + 145 * part).toInt()) else 0xFF5A4A40.toInt())
        ray(angle, 0.72f, 0.84f, 0.05f, 0xFFF3E3D0.toInt())
        ink = 0xFFFFF1E0.toInt()
        smallInk = 0xFFD9C6B4.toInt()
    }

    private fun cheese(part: Float, on: Boolean) {
        val (yellow, dark) = if (on) 0xFFF5C542.toInt() to 0xFFD39A22.toInt() else 0xFFBDB08A.toInt() to 0xFF968B6C.toInt()
        disc(0.95f, track)
        wedge.rewind()
        wedge.moveTo(x, y)
        around(0.95f)
        wedge.arcTo(box, KnobView.START, KnobView.SWEEP * part)
        wedge.close()
        canvas.save()
        canvas.clipPath(wedge)
        disc(0.95f, yellow)
        for ((turn, from, size) in HOLES) dot(turn, from, size, dark)
        ring(0.93f, 0.04f, dark)
        canvas.restore()
        disc(0.52f, yellow)
        ink = 0xFF2B1D10.toInt()
        smallInk = ink
    }

    private fun around(size: Float) = box.set(x - r * size, y - r * size, x + r * size, y + r * size)

    private fun disc(size: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawCircle(x, y, r * size, paint)
    }

    private fun ring(size: Float, width: Float, color: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * width
        paint.color = color
        canvas.drawCircle(x, y, r * size, paint)
    }

    private fun arc(size: Float, width: Float, sweep: Float, color: Int) {
        if (sweep <= 0f) return
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * width
        paint.color = color
        around(size)
        canvas.drawArc(box, KnobView.START, sweep, false, paint)
    }

    private fun ray(angle: Float, from: Float, to: Float, width: Float, color: Int) {
        val turned = Math.toRadians(angle.toDouble())
        val dx = cos(turned).toFloat() * r
        val dy = sin(turned).toFloat() * r
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * width
        paint.color = color
        canvas.drawLine(x + dx * from, y + dy * from, x + dx * to, y + dy * to, paint)
    }

    private fun dot(angle: Float, from: Float, size: Float, color: Int) {
        val turned = Math.toRadians(angle.toDouble())
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawCircle(x + cos(turned).toFloat() * r * from, y + sin(turned).toFloat() * r * from, r * size, paint)
    }

    private fun faded(color: Int, strength: Int) = Color.argb(strength, Color.red(color), Color.green(color), Color.blue(color))

    private companion object {
        const val CURLS = 120
        /** In degrees behind the head. */
        val FEET = listOf(25f, 95f)
        val SIDES = listOf(-1, 1)
        /** Width and strength of each layer of light. */
        val GLOW = listOf(0.2f to 28, 0.14f to 46, 0.09f to 80)
        /** Angle, distance from the middle and size. */
        val HOLES = listOf(
            Triple(150f, 0.7f, 0.1f), Triple(178f, 0.83f, 0.05f), Triple(205f, 0.68f, 0.08f), Triple(236f, 0.8f, 0.09f),
            Triple(262f, 0.64f, 0.05f), Triple(288f, 0.76f, 0.11f), Triple(322f, 0.7f, 0.07f), Triple(345f, 0.84f, 0.05f),
            Triple(372f, 0.7f, 0.1f), Triple(396f, 0.8f, 0.06f),
        )
    }
}

/** The phone's own key sounds, for every step of a control. Quiet, and never when the phone is silent. */
object KnobSound {
    val LABELS = listOf(R.fraction.off, R.string.sound_click, R.string.sound_key, R.string.sound_soft, R.string.sound_squeak)
    private val EFFECTS = listOf(AudioManager.FX_KEY_CLICK, AudioManager.FX_KEYPRESS_STANDARD, AudioManager.FX_KEYPRESS_SPACEBAR)
    private const val EVERY_MS = 60L
    private const val VOLUME = 0.25f
    private var last = 0L

    fun turned(c: Context) {
        val chosen = Looks.knobSound
        if (chosen !in 1..LABELS.lastIndex) return
        val now = SystemClock.uptimeMillis()
        if (now - last < EVERY_MS) return
        last = now
        val effect = EFFECTS.getOrNull(chosen - 1) ?: return SillySound.SQUEAK.play(c)
        val audio = c.getSystemService(AudioManager::class.java)
        if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) audio.playSoundEffect(effect, VOLUME)
    }
}
