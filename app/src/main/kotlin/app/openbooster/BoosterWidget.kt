// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews

class BoosterWidget : AppWidgetProvider() {

    override fun onUpdate(c: Context, manager: AppWidgetManager, ids: IntArray) = refresh(c)

    companion object {
        fun refresh(base: Context) {
            val manager = AppWidgetManager.getInstance(base) ?: return
            val name = ComponentName(base, BoosterWidget::class.java)
            if (manager.getAppWidgetIds(name).isEmpty()) return // Most people don't have one.
            val c = Language.wrap(base)
            Booster.init(c)
            val views = RemoteViews(c.packageName, R.layout.widget).apply {
                setTextViewText(
                    R.id.widget_level,
                    if (Booster.on) c.getString(R.string.db, Booster.sound.boost) else c.getString(R.string.off)
                )
                val text = Theme.exact(c, Part.WIDGET_TEXT) ?: c.getColor(R.color.text)
                for (id in listOf(R.id.widget_down, R.id.widget_up)) setTextColor(id, text)
                setTextColor(R.id.widget_level, if (Booster.on) Theme.exact(c, Part.WIDGET_LEVEL) ?: c.getColor(R.color.accent) else text)
                setInt(R.id.widget_back, "setColorFilter", Theme.exact(c, Part.WIDGET_BACK) ?: c.getColor(R.color.surface))
                setOnClickPendingIntent(R.id.widget_down, BoosterService.pending(c, BoosterService.DOWN))
                setOnClickPendingIntent(R.id.widget_up, BoosterService.pending(c, BoosterService.UP))
                setOnClickPendingIntent(R.id.widget_level, BoosterService.pending(c, BoosterService.TOGGLE))
            }
            manager.updateAppWidget(name, views)
        }
    }
}
