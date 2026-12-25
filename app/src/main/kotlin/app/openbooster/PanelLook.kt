// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.sin

/** The panel's background, with the texture and light chosen by the user. All drawn, no pictures. */
class PanelLook(private val c: Context) : Drawable() {
    private val density = c.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    private val again = Runnable { invalidateSelf() }

    override fun draw(canvas: Canvas) {
        val edge = GLOW * density
        val l = bounds.left + edge
        val t = bounds.top + edge
        val r = bounds.right - edge
        val b = bounds.bottom - edge
        val round = 24 * density
        paint.style = Paint.Style.FILL
        paint.color = c.themeColor(R.attr.obBackground)
        canvas.drawRoundRect(l, t, r, b, round, round, paint)

        canvas.save()
        shape.rewind()
        shape.addRoundRect(l, t, r, b, round, round, Path.Direction.CW)
        canvas.clipPath(shape)
        paint.color = c.themeColor(R.attr.obTextDim)
        paint.alpha = 38
        paint.strokeWidth = density
        when (Options.panelTexture) {
            LINES -> {
                var y = t
                while (y < b) { canvas.drawLine(l, y, r, y, paint); y += 5 * density }
            }
            WEAVE -> {
                val h = b - t
                var x = l - h
                while (x < r) {
                    canvas.drawLine(x, b, x + h, t, paint)
                    canvas.drawLine(x, t, x + h, b, paint)
                    x += 9 * density
                }
            }
            DOTS -> {
                var y = t + 5 * density
                while (y < b) {
                    var x = l + 5 * density
                    while (x < r) { canvas.drawCircle(x, y, density, paint); x += 10 * density }
                    y += 10 * density
                }
            }
        }
        canvas.restore()

        paint.style = Paint.Style.STROKE
        paint.color = accent(c)
        val light = Options.panelLight.let { if (it == BREATHE && Stillness.wanted()) GLOWING else it }
        if (light != NO_LIGHT) {
            val strength = if (light == BREATHE) 0.65f + 0.35f * sin(SystemClock.uptimeMillis() % 3000 / 3000f * 2 * PI).toFloat() else 1f
            for (i in 1..RINGS) {
                paint.strokeWidth = edge * 2 * i / RINGS
                paint.alpha = (strength * 22).toInt()
                canvas.drawRoundRect(l, t, r, b, round, round, paint)
            }
        }
        paint.alpha = 255
        paint.strokeWidth = density
        canvas.drawRoundRect(l, t, r, b, round, round, paint)
        if (light == BREATHE) {
            unscheduleSelf(again)
            scheduleSelf(again, SystemClock.uptimeMillis() + 50)
        }
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Required by Drawable")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        /** Room around the panel for its light, in dp. */
        const val GLOW = 8
        private const val RINGS = 5
        private const val NO_LIGHT = 0
        private const val GLOWING = 1
        private const val BREATHE = 2
        private const val LINES = 1
        private const val WEAVE = 2
        private const val DOTS = 3

        /** In the order of R.array.panel_colors; the first is the theme's own. */
        private val COLORS = listOf(0, 0xFFFF3B3B, 0xFFFF9100, 0xFFFFD600, 0xFF2ECC71, 0xFF29B6F6, 0xFFAB6BFF, 0xFFE0E0E0)

        /** [plain] is used when neither the panel nor its list of colors has one chosen. */
        fun accent(c: Context, plain: Int = c.themeColor(R.attr.obAccent)) = Theme.exact(c, Part.PANEL_ACCENT)
            ?: COLORS.getOrNull(Options.panelColor)?.toLong()?.toInt()?.takeIf { it != 0 } ?: plain
    }
}
