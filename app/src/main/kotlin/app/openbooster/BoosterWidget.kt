// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.widget.RemoteViews

/** The widget in one row. The other sizes differ only in their layout. */
open class BoosterWidget : AppWidgetProvider() {

    override fun onUpdate(c: Context, manager: AppWidgetManager, ids: IntArray) = refresh(c)

    companion object {
        private val LAYOUTS = mapOf(
            BoosterWidget::class.java to R.layout.widget,
            SmallWidget::class.java to R.layout.widget_small,
            LargeWidget::class.java to R.layout.widget_large,
            LightWidget::class.java to R.layout.widget_light,
        )

        fun refresh(base: Context) {
            val manager = AppWidgetManager.getInstance(base) ?: return
            val used = LAYOUTS.mapKeys { ComponentName(base, it.key) }.filterKeys { manager.getAppWidgetIds(it).isNotEmpty() }
            if (used.isEmpty()) return // Most people don't have one.
            val c = Language.wrap(base)
            Booster.init(c)
            for ((name, layout) in used) manager.updateAppWidget(name, views(c, layout))
        }

        private fun views(c: Context, layout: Int) = RemoteViews(c.packageName, layout).apply {
            val text = Theme.exact(c, Part.WIDGET_TEXT) ?: c.getColor(R.color.text)
            fun button(id: Int, action: String) {
                setTextColor(id, text)
                setOnClickPendingIntent(id, BoosterService.pending(c, action))
            }
            setTextViewText(
                R.id.widget_level,
                if (Booster.on) c.boostTexts(Booster.sound.boost).first else c.say(R.fraction.off)
            )
            setTextColor(R.id.widget_level, if (Booster.on) Theme.exact(c, Part.WIDGET_LEVEL) ?: c.getColor(R.color.accent) else text)
            if (layout == R.layout.widget_light) return@apply showLight(c)
            setInt(R.id.widget_back, "setColorFilter", Theme.exact(c, Part.WIDGET_BACK) ?: c.getColor(R.color.surface))
            setInt(R.id.widget_back, "setImageAlpha", 255 * Controls.widgetSolid.coerceIn(0, 100) / 100)
            setOnClickPendingIntent(R.id.widget_level, TurnOff.pending(c, BoosterService.TOGGLE))
            if (layout == R.layout.widget_small) return@apply
            button(R.id.widget_down, BoosterService.DOWN)
            button(R.id.widget_up, BoosterService.UP)
            if (layout != R.layout.widget_large) return@apply
            button(R.id.widget_preset, BoosterService.PRESET)
            button(R.id.widget_too_loud, BoosterService.TOO_LOUD)
            button(R.id.widget_cant_hear, BoosterService.CANT_HEAR)
            setTextViewText(R.id.widget_preset, QuickPresets.current(c))
            if (Booster.on && Booster.sound.clearVoices && Booster.sound.eqOn) {
                setTextColor(R.id.widget_cant_hear, Theme.exact(c, Part.WIDGET_LEVEL) ?: c.getColor(R.color.accent))
            }
        }
    }
}

/** Only the level, which turns the booster on and off. */
class SmallWidget : BoosterWidget()

/** How hard the limiter has to work, as a color. */
class LightWidget : BoosterWidget()

private fun RemoteViews.showLight(c: Context) {
    val strain = Strain.now(c)
    setInt(R.id.widget_back, "setColorFilter", strain.color)
    setTextColor(R.id.widget_level, if (strain == Strain.OFF) Color.WHITE else Color.BLACK)
    val level = if (Booster.on) c.boostTexts(Booster.sound.boost).first else c.say(R.fraction.off)
    setContentDescription(R.id.widget_level, if (strain == Strain.HARD) level + ". " + c.say(R.fraction.limit_note) else level)
    setOnClickPendingIntent(R.id.widget_level, PendingIntent.getActivity(c, 0, Intent(c, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
}

/**
 * How much the limiter has to hold back while something plays. Worked out from the boost and the equalizer for music
 * as loud as most is: Android doesn't tell what the limiter does, and a widget must not listen all the time.
 */
enum class Strain(private val usual: Int, private val safe: Int) {
    OFF(0xFF616161.toInt(), 0xFF616161.toInt()), LITTLE(0xFF43A047.toInt(), 0xFF56B4E9.toInt()),
    SOME(0xFFFFB300.toInt(), 0xFFF0E442.toInt()), HARD(0xFFE53935.toInt(), 0xFFE07B00.toInt());

    /** The second ones can be told apart by nearly everyone. */
    val color get() = if (Looks.safeMeters) safe else usual

    companion object {
        private const val SOME_DB = 6f

        fun now(c: Context): Strain {
            if (!Booster.on || Booster.bypassed || !c.getSystemService(AudioManager::class.java).isMusicActive) return OFF
            // Only a part of the music is in the range that is lifted most.
            val lift = Booster.finalCurve?.maxOf { (_, left, right) -> maxOf(left, right) }?.coerceAtLeast(0f) ?: 0f
            val db = Booster.sound.boost + lift / 2
            return if (db > Booster.WARN_ABOVE_DB) HARD else if (db > SOME_DB) SOME else LITTLE
        }
    }
}

/** Two rows, the second with the preset and the two quick helps. */
class LargeWidget : BoosterWidget()
