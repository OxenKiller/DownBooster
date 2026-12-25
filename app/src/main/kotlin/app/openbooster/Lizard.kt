// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import android.view.View
import android.widget.Button
import kotlin.math.abs
import kotlin.math.sin

/** The app's own lizard, drawn from a few curves in the accent color. */
class Lizard(context: Context, skin: Int? = null) {
    /** [step] moves the legs and the tail, [tongue] and [bow] go from 0 to 1. */
    class Mood(
        var asleep: Boolean = false, var muffs: Boolean = false, val headphones: Boolean = false, val hat: Boolean = false,
        var step: Float = 0f, var tongue: Float = 0f, var bow: Float = 0f,
    )

    /** Golden for those who have every award. */
    val accent = skin ?: if (Stats.complete) 0xFFD4A017.toInt() else context.themeColor(R.attr.obAccent)
    private val plain = context.themeColor(R.attr.obText)
    private val back = context.themeColor(R.attr.obBackground)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    /** In a box of [WIDE] by [HIGH], facing right. */
    private val body = Path().apply {
        moveTo(40f, 38f)
        cubicTo(52f, 28f, 72f, 28f, 84f, 30f)
        cubicTo(90f, 19f, 108f, 19f, 114f, 27f)
        cubicTo(119f, 32f, 117f, 38f, 108f, 39f)
        cubicTo(98f, 43f, 92f, 42f, 86f, 44f)
        cubicTo(72f, 50f, 52f, 50f, 40f, 46f)
        close()
    }
    private val crest = Path().apply {
        for (i in 0..5) {
            moveTo(46f + i * 6, 35f - i * 0.8f)
            lineTo(50f + i * 6, 27f - i * 0.5f)
            lineTo(53f + i * 6, 34f - i * 0.8f)
            close()
        }
    }
    private val tail = Path()
    /** Each theme has a lizard of its own. */
    private val pattern = Pattern.entries[Theme.chosen(context).ordinal % Pattern.entries.size]

    private enum class Pattern { NONE, SPOTS, STRIPES, ZIGZAG, SADDLE, RINGS }

    private fun drawPattern(canvas: Canvas) {
        if (pattern == Pattern.NONE) return
        canvas.save()
        canvas.clipPath(body)
        fill(back)
        paint.alpha = 110
        when (pattern) {
            Pattern.NONE -> Unit
            Pattern.SPOTS -> for (i in 0..5) canvas.drawCircle(46f + i * 8, if (i % 2 == 0) 36f else 42f, 2.4f, paint)
            Pattern.STRIPES -> for (i in 0..4) canvas.drawRect(46f + i * 9, 20f, 49f + i * 9, 52f, paint)
            Pattern.ZIGZAG -> {
                stroke(2.2f, back)
                paint.alpha = 110
                for (i in 0..5) {
                    val (from, to) = if (i % 2 == 0) 36f to 42f else 42f to 36f
                    canvas.drawLine(42f + i * 8, from, 50f + i * 8, to, paint)
                }
            }
            Pattern.SADDLE -> canvas.drawRect(40f, 20f, 90f, 36f, paint)
            Pattern.RINGS -> for (i in 0..2) {
                stroke(1.8f, back)
                paint.alpha = 110
                canvas.drawCircle(52f + i * 14, 39f, 4f, paint)
            }
        }
        canvas.restore()
    }

    /** With its feet at [ground] and its tail at [left]. */
    fun draw(canvas: Canvas, left: Float, ground: Float, width: Float, mood: Mood) {
        val scale = width / WIDE
        canvas.save()
        canvas.translate(left, ground - HIGH * scale)
        canvas.scale(scale, scale)
        if (mood.bow > 0) canvas.rotate(14 * mood.bow, 84f, 54f) // Its front goes down.
        val swing = sin(mood.step * 6.28f)
        stroke(5f, accent)
        for ((i, x) in FEET.withIndex()) {
            val reach = swing * if (i % 2 == 0) 4 else -4
            canvas.drawLine(x, 43f, x + 4 + reach, 50f, paint)
            canvas.drawLine(x + 4 + reach, 50f, x + 2 + reach, 56f, paint)
        }
        fill(accent)
        tail.rewind()
        tail.moveTo(44f, 37f)
        tail.cubicTo(30f, 42f, 22f, 52f + swing * 2, 4f, 46f - swing * 5)
        tail.cubicTo(20f, 60f + swing * 2, 32f, 52f, 46f, 47f)
        tail.close()
        canvas.drawPath(tail, paint)
        canvas.drawPath(crest, paint)
        canvas.drawPath(body, paint)
        drawPattern(canvas)

        if (mood.tongue > 0) {
            val end = 116f + 14 * mood.tongue
            stroke(1.8f, plain)
            canvas.drawLine(116f, 34f, end, 34f, paint)
            canvas.drawLine(end, 34f, end + 3, 31.5f, paint)
            canvas.drawLine(end, 34f, end + 3, 36.5f, paint)
        }
        if (mood.asleep && mood.bow == 0f) {
            stroke(1.8f, back)
            canvas.drawLine(101f, 28f, 108f, 28f, paint)
            stroke(1.8f, plain)
            for ((x, y, size) in SNORES) {
                canvas.drawLine(x, y, x + size, y, paint)
                canvas.drawLine(x + size, y, x, y + size, paint)
                canvas.drawLine(x, y + size, x + size, y + size, paint)
            }
        } else {
            fill(0xFFFFFFFF.toInt())
            canvas.drawCircle(104.5f, 27f, 3.8f, paint)
            fill(0xFF000000.toInt())
            canvas.drawCircle(105.5f, 27f, 1.9f, paint)
        }
        if (mood.muffs || mood.headphones) {
            stroke(if (mood.muffs) 3.5f else 2.2f, plain)
            canvas.drawArc(87f, 13f, 105f, 41f, 180f, 180f, false, paint)
            fill(plain)
            if (mood.muffs) canvas.drawRoundRect(82f, 23f, 93f, 38f, 4f, 4f, paint) else canvas.drawCircle(88f, 30f, 5f, paint)
        } else if (mood.hat) {
            fill(0xFFD32F2F.toInt())
            tail.rewind()
            tail.moveTo(90f, 21f)
            tail.lineTo(110f, 21f)
            tail.lineTo(88f, 5f)
            tail.close()
            canvas.drawPath(tail, paint)
            fill(0xFFFFFFFF.toInt())
            canvas.drawRoundRect(88f, 19f, 112f, 23.5f, 2f, 2f, paint)
            canvas.drawCircle(88f, 5f, 3.5f, paint)
        }
        canvas.restore()
    }

    private fun fill(color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
    }

    private fun stroke(width: Float, color: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.color = color
    }

    companion object {
        const val WIDE = 135f
        const val HIGH = 58f
        private val FEET = listOf(48f, 56f, 76f, 84f)
        private val SNORES = listOf(Triple(112f, 14f, 5f), Triple(121f, 5f, 7f))
    }
}

/**
 * The lizard below the Boost page. It walks to where the boost is, sleeps while the booster is off, wears
 * ear protection above the warning level, and likes to be tapped.
 */
@SuppressLint("ViewConstructor") // Made in code only.
class LizardView(context: Context, private val high: Int = 64, private val music: Boolean = false) : View(context) {
    private val lizard = Lizard(context)
    private val mood = Lizard.Mood(asleep = true, headphones = music, hat = Looks.seasons && Season.now() == Season.WINTER)
    /** What it leaves behind after the theme was changed. */
    private val oldSkin = shownIn?.takeIf { !music && it != lizard.accent && !Stillness.wanted() }?.let { Lizard(context, it) }
    private val oldMood = Lizard.Mood(asleep = true)
    private var shed = 0f
    private var shedding: ValueAnimator? = null
    private val density = resources.displayMetrics.density
    private var place = 0f
    private var lick: ValueAnimator? = null
    private var walk: ValueAnimator? = null
    private var bow: ValueAnimator? = null
    private var goal = 0f

    init {
        contentDescription = context.say(R.string.lizard)
        if (!music) shownIn = lizard.accent // The panel can have colors of its own.
        isFocusable = true
        setOnClickListener {
            Stats.add(Stats.Count.PATS)
            if (Stillness.wanted()) return@setOnClickListener
            lick?.cancel()
            lick = ValueAnimator.ofFloat(0f, 1f, 0f, 1f, 0f).setDuration(500).apply {
                addUpdateListener { mood.tongue = it.animatedValue as Float; invalidate() }
                start()
            }
        }
    }

    fun show(on: Boolean, part: Float, loud: Boolean) {
        val target = if (on) part.coerceIn(0f, 1f) else goal
        if (target == goal && mood.asleep == !on && mood.muffs == loud) return
        if (!on && !mood.asleep && isLaidOut && !Stillness.wanted()) bow()
        mood.asleep = !on
        mood.muffs = loud
        goal = target
        if (Build.VERSION.SDK_INT >= 30) stateDescription = context.say(if (!on) R.string.lizard_asleep else if (loud) R.string.lizard_muffs else R.string.lizard_awake)
        walk?.cancel()
        if (Stillness.wanted() || !isLaidOut) place = goal
        else walk = ValueAnimator.ofFloat(place, goal).setDuration((200 + 900 * abs(goal - place)).toLong()).apply {
            addUpdateListener { place = it.animatedValue as Float; invalidate() }
            start()
        }
        invalidate()
    }

    /** Thanks for listening, and good night. */
    private fun bow() {
        bow?.cancel()
        bow = ValueAnimator.ofFloat(0f, 1f, 1f, 0f).setDuration(900).apply {
            addUpdateListener { mood.bow = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        bow?.end()
        shedding?.end()
        walk?.cancel()
        lick?.end()
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (oldSkin == null || shedding != null) return
        shedding = ValueAnimator.ofFloat(1f, 0f).setDuration(1800).apply {
            addUpdateListener { shed = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) = setMeasuredDimension(MeasureSpec.getSize(widthSpec), (high * density).toInt())

    override fun onDraw(canvas: Canvas) {
        val size = height * 0.9f / Lizard.HIGH * Lizard.WIDE
        val left = (width - size).coerceAtLeast(0f) * place
        mood.step = place * 12
        if (oldSkin != null && shed > 0) { // It walks out of it.
            canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (150 * shed).toInt())
            oldSkin.draw(canvas, left - (1 - shed) * size * 0.8f, height - density, size, oldMood)
            canvas.restore()
        }
        lizard.draw(canvas, left, height - density, size, mood)
        if (isFocused && !isInTouchMode) drawFocus(canvas)
    }

    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * density
        color = context.themeColor(R.attr.obText)
    }

    private fun drawFocus(canvas: Canvas) = canvas.drawRoundRect(edge.strokeWidth, edge.strokeWidth, width - edge.strokeWidth, height - edge.strokeWidth, 12 * density, 12 * density, edge)

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    private companion object {
        /** The color of the lizard that was shown last. */
        var shownIn: Int? = null
    }
}
