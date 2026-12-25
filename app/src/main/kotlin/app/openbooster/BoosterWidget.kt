// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews

/** The widget in one row. The other sizes differ only in their layout. */
open class BoosterWidget : AppWidgetProvider() {

    override fun onUpdate(c: Context, manager: AppWidgetManager, ids: IntArray) = refresh(c)

    companion object {
        private val LAYOUTS = mapOf(
            BoosterWidget::class.java to R.layout.widget,
            SmallWidget::class.java to R.layout.widget_small,
            LargeWidget::class.java to R.layout.widget_large,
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
                if (Booster.on) c.boostTexts(Booster.sound.boost).first else c.say(R.string.off)
            )
            setTextColor(R.id.widget_level, if (Booster.on) Theme.exact(c, Part.WIDGET_LEVEL) ?: c.getColor(R.color.accent) else text)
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

/** Two rows, the second with the preset and the two quick helps. */
class LargeWidget : BoosterWidget()
