// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Android asks a tile again only when the panel opens, so a visible one is also told about changes. */
abstract class LiveTile : TileService() {

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Language.wrap(base))

    override fun onStartListening() {
        visible += this
        show()
    }

    override fun onStopListening() {
        visible -= this
    }

    override fun onDestroy() {
        visible -= this
        super.onDestroy()
    }

    private fun show() {
        Booster.init(this)
        val tile = qsTile ?: return
        draw(tile)
        tile.updateTile()
    }

    protected abstract fun draw(tile: Tile)

    companion object {
        private val visible = mutableSetOf<LiveTile>()

        fun refresh(c: Context) {
            visible.forEach { it.show() }
            listOf(BoosterTile::class.java, PresetTile::class.java).forEach {
                requestListeningState(c, ComponentName(c, it))
            }
        }
    }
}

class BoosterTile : LiveTile() {

    override fun draw(tile: Tile) {
        tile.state = if (Booster.on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        val scene = if (Booster.on && !Booster.bypassed) Scenes.current(this) else null
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = listOfNotNull(BoosterService.levelText(this), scene).joinToString(" · ")
    }

    override fun onClick() {
        Booster.init(this)
        if (!TurnOff.askFrom(this)) BoosterService.send(this, BoosterService.TOGGLE)
    }
}

/** Shows the equalizer preset, and goes on to the next one with each tap. */
class PresetTile : LiveTile() {

    override fun draw(tile: Tile) {
        tile.state = if (Booster.on && Booster.sound.eqOn) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        val name = QuickPresets.current(this)
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = name else tile.label = name
    }

    override fun onClick() = BoosterService.send(this, BoosterService.PRESET)
}

@SuppressLint("StartActivityAndCollapseDeprecated") // Only where the new way doesn't exist yet.
fun TileService.openAndCollapse(screen: PendingIntent, intent: Intent) {
    if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(screen)
    else @Suppress("DEPRECATION") startActivityAndCollapse(intent)
}
