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
            val c = Language.wrap(base)
            val manager = AppWidgetManager.getInstance(c) ?: return
            Booster.init(c)
            val views = RemoteViews(c.packageName, R.layout.widget).apply {
                setTextViewText(
                    R.id.widget_level,
                    if (Booster.on) c.getString(R.string.db, Booster.sound.boost) else c.getString(R.string.off)
                )
                setTextColor(R.id.widget_level, c.getColor(if (Booster.on) R.color.accent else R.color.text))
                setOnClickPendingIntent(R.id.widget_down, BoosterService.pending(c, BoosterService.DOWN))
                setOnClickPendingIntent(R.id.widget_up, BoosterService.pending(c, BoosterService.UP))
                setOnClickPendingIntent(R.id.widget_level, BoosterService.pending(c, BoosterService.TOGGLE))
            }
            manager.updateAppWidget(ComponentName(c, BoosterWidget::class.java), views)
        }
    }
}
