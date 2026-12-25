// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.Toast
import java.time.LocalDate
import java.time.MonthDay
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Days with a small touch of their own. By date only, so they are the same everywhere. */
enum class Season {
    NEW_YEAR, WINTER, HEARTS, BATS,
    /** Of this app. */
    BIRTHDAY;

    companion object {
        fun now(day: LocalDate = LocalDate.now()): Season? {
            val today = MonthDay.from(day)
            fun between(month: Int, from: Int, to: Int) = today.monthValue == month && today.dayOfMonth in from..to
            return when {
                between(12, 31, 31) || between(1, 1, 1) -> NEW_YEAR
                between(12, 23, 23) -> BIRTHDAY
                between(12, 1, 30) || between(1, 2, 6) -> WINTER
                between(2, 14, 14) -> HEARTS
                between(10, 25, 31) -> BATS
                else -> null
            }
        }
    }
}

/** Short pictures on top of a screen. They never take a touch, and are gone when they end. */
object Overlay {
    /** Draws on top of [screen] with the time from 0 to 1. */
    private fun play(screen: Activity, ms: Long, draw: (Canvas, Float, Float, Float) -> Unit) {
        if (Stillness.wanted()) return
        val window = screen.window.decorView
        window.post { // Its size is known by then.
            if (screen.isDestroyed || window.width == 0) return@post
            var time = 0f
            val picture = object : Drawable() {
                override fun draw(canvas: Canvas) = draw(canvas, bounds.width().toFloat(), bounds.height().toFloat(), time)
                override fun setAlpha(alpha: Int) = Unit
                override fun setColorFilter(filter: ColorFilter?) = Unit
                @Deprecated("Android still asks for it.")
                override fun getOpacity() = PixelFormat.TRANSLUCENT
            }
            picture.setBounds(0, 0, window.width, window.height)
            window.overlay.add(picture)
            ValueAnimator.ofFloat(0f, 1f).setDuration(ms).apply {
                interpolator = LinearInterpolator()
                addUpdateListener {
                    time = it.animatedValue as Float
                    picture.invalidateSelf()
                    if (window.windowVisibility != View.VISIBLE) it.cancel() // Nobody would see the rest.
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) = window.overlay.remove(picture)
                })
                start()
            }
        }
    }

    /** The bars of the app's icon grow and fade. */
    fun intro(screen: Activity) {
        val paint = Paint().apply { color = screen.themeColor(R.attr.obAccent) }
        val back = screen.themeColor(R.attr.obBackground)
        play(screen, 700) { canvas, w, h, time ->
            val left = 1 - ((time - 0.6f) / 0.4f).coerceIn(0f, 1f)
            canvas.drawColor(Color.argb((255 * left).toInt(), Color.red(back), Color.green(back), Color.blue(back)))
            paint.alpha = (255 * left).toInt()
            val each = minOf(w, h) * 0.09f
            for (i in 0..2) {
                val grown = ((time - i * 0.12f) / 0.3f).coerceIn(0f, 1f)
                val x = w / 2 + (i - 1) * each * 1.5f
                canvas.drawRect(x - each / 2, h / 2 + each * 2 - each * (1.5f + i) * grown, x + each / 2, h / 2 + each * 2, paint)
            }
        }
    }

    fun season(screen: Activity) {
        val dark = Color.luminance(screen.themeColor(R.attr.obBackground)) < 0.18f
        when (Season.now() ?: return) {
            Season.NEW_YEAR -> fireworks(screen)
            Season.BIRTHDAY -> {
                confetti(screen)
                Toast.makeText(screen, screen.say(R.string.birthday), Toast.LENGTH_LONG).show()
            }
            Season.WINTER -> fall(screen, listOf(if (dark) 0xFFFFFFFF.toInt() else 0xFF7FA6C9.toInt())) { canvas, size, _, paint -> canvas.drawCircle(0f, 0f, size * 0.4f, paint) }
            Season.HEARTS -> fall(screen, listOf(0xFFE53950.toInt(), 0xFFFF8FA3.toInt())) { canvas, size, _, paint -> shape(canvas, HEART, size, paint) }
            Season.BATS -> fall(screen, listOf(if (dark) 0xFFFF8A1F.toInt() else 0xFF3A2A4A.toInt())) { canvas, size, turn, paint ->
                canvas.scale(1f, 0.6f + 0.4f * sin(turn * 12))
                shape(canvas, BAT, size * 1.6f, paint)
            }
        }
    }

    private val PARTY = listOf(0xFFFFC107.toInt(), 0xFF29B6F6.toInt(), 0xFFEC407A.toInt(), 0xFF66BB6A.toInt())

    fun confetti(screen: Activity) = fall(screen, PARTY) { canvas, size, turn, paint ->
        canvas.rotate(turn * 90)
        canvas.scale(1f, sin(turn * 5))
        canvas.drawRect(-size * 0.5f, -size * 0.3f, size * 0.5f, size * 0.3f, paint)
    }

    private class Rocket(val x: Float, val y: Float, val start: Float, val color: Int)

    /** Rockets that rise and burst one after the other. Each spark only fades, so nothing flashes. */
    private fun fireworks(screen: Activity) {
        val density = screen.resources.displayMetrics.density
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rockets = List(ROCKETS) { Rocket(0.15f + 0.7f * Random.nextFloat(), 0.12f + 0.35f * Random.nextFloat(), it * 0.7f / ROCKETS, PARTY[it % PARTY.size]) }
        play(screen, 5000) { canvas, w, h, time ->
            for (rocket in rockets) {
                val age = (time - rocket.start) / 0.3f
                if (age !in 0f..1f) continue
                paint.color = rocket.color
                if (age < RISE) {
                    canvas.drawCircle(w * rocket.x, h * (1 - (1 - rocket.y) * age / RISE), 3 * density, paint)
                    continue
                }
                val burst = (age - RISE) / (1 - RISE)
                paint.alpha = (255 * (1 - burst)).toInt()
                val far = 110 * density * (1 - (1 - burst) * (1 - burst))
                for (i in 0 until SPARKS) {
                    val angle = i * 2 * Math.PI.toFloat() / SPARKS
                    val reach = if (i % 2 == 0) far else far * 0.6f
                    canvas.drawCircle(w * rocket.x + cos(angle) * reach, h * rocket.y + sin(angle) * reach + 40 * density * burst * burst, 2.5f * density, paint)
                }
            }
        }
    }

    private const val ROCKETS = 7
    private const val SPARKS = 20
    /** The part of its time that a rocket needs to get up. */
    private const val RISE = 0.35f

    /** Spots of light from a mirror ball at the top. */
    fun disco(screen: Activity) {
        val density = screen.resources.displayMetrics.density
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        play(screen, 3500) { canvas, w, h, time ->
            val shown = minOf(time, 1 - time, 0.12f) / 0.12f
            for (i in 0 until SPOTS) {
                paint.color = PARTY[i % PARTY.size]
                paint.alpha = (90 * shown).toInt()
                val x = (i * 0.383f + time * 0.5f) % 1f
                canvas.drawCircle(w * x, h * ((i * 0.617f) % 1f), 16 * density, paint)
            }
            val r = 26 * density
            val y = r * 3 * shown
            paint.color = 0xFF9E9E9E.toInt()
            canvas.drawRect(w / 2 - density, 0f, w / 2 + density, y - r, paint)
            canvas.drawCircle(w / 2, y, r, paint)
            paint.color = 0xFFFFFFFF.toInt()
            for (row in -2..2) for (at in -2..2) if (row * row + at * at < 6 && (row + at + (time * 12).toInt()) and 1 == 0) {
                val side = r * 0.13f
                canvas.drawRect(w / 2 + at * r * 0.36f - side, y + row * r * 0.36f - side, w / 2 + at * r * 0.36f + side, y + row * r * 0.36f + side, paint)
            }
        }
    }

    private const val SPOTS = 14

    private class Flake(val x: Float, val start: Float, val speed: Float, val size: Float, val phase: Float, val color: Int)

    private fun fall(screen: Activity, colors: List<Int>, one: (Canvas, Float, Float, Paint) -> Unit) {
        val flakes = List(FLAKES) {
            Flake(Random.nextFloat(), Random.nextFloat() * 0.5f, 1.4f + Random.nextFloat(), 6 + 8 * Random.nextFloat(), Random.nextFloat() * 6, colors[it % colors.size])
        }
        val density = screen.resources.displayMetrics.density
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        play(screen, 5000) { canvas, w, h, time ->
            for (flake in flakes) {
                val y = (time - flake.start) * flake.speed
                if (y !in 0f..1.05f) continue
                paint.color = flake.color
                canvas.save()
                canvas.translate(w * flake.x + sin(time * 9 + flake.phase) * 14 * density, h * y)
                one(canvas, flake.size * density, time * 5 + flake.phase, paint)
                canvas.restore()
            }
        }
    }

    private fun shape(canvas: Canvas, path: Path, size: Float, paint: Paint) {
        canvas.scale(size, size)
        canvas.drawPath(path, paint)
    }

    private const val FLAKES = 45

    /** About one unit wide, around the middle. */
    private val HEART = Path().apply {
        moveTo(0f, 0.45f)
        cubicTo(-0.9f, -0.1f, -0.45f, -0.65f, 0f, -0.22f)
        cubicTo(0.45f, -0.65f, 0.9f, -0.1f, 0f, 0.45f)
        close()
    }
    private val BAT = Path().apply {
        moveTo(0f, -0.12f)
        lineTo(0.07f, -0.22f)
        lineTo(0.1f, -0.08f)
        cubicTo(0.2f, -0.3f, 0.35f, -0.3f, 0.5f, -0.2f)
        cubicTo(0.42f, -0.1f, 0.42f, 0f, 0.42f, 0.1f)
        cubicTo(0.3f, 0f, 0.2f, 0.05f, 0f, 0.25f)
        cubicTo(-0.2f, 0.05f, -0.3f, 0f, -0.42f, 0.1f)
        cubicTo(-0.42f, 0f, -0.42f, -0.1f, -0.5f, -0.2f)
        cubicTo(-0.35f, -0.3f, -0.2f, -0.3f, -0.1f, -0.08f)
        lineTo(-0.07f, -0.22f)
        close()
    }
}
