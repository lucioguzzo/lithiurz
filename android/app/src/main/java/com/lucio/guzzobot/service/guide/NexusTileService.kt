package com.lucio.guzzobot.service.guide

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.lucio.guzzobot.R

/**
 * Il riquadro NEXUS nella tendina delle impostazioni rapide: un tocco lo
 * accende, un altro lo spegne, senza aprire GUZZOBOT.
 */
class NexusTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        if (ScreenGuideService.isRunning.value) {
            ScreenGuideService.stop(this)
            qsTile?.let {
                it.state = Tile.STATE_INACTIVE
                it.updateTile()
            }
            return
        }
        if (isLocked) unlockAndRun { open() } else open()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun open() {
        val intent = NexusLaunchActivity.intent(this, toggle = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun refresh() {
        val tile = qsTile ?: return
        tile.state = if (ScreenGuideService.isRunning.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.guide_title)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(
                if (ScreenGuideService.isRunning.value) R.string.nexus_tile_on else R.string.nexus_tile_off,
            )
        }
        tile.updateTile()
    }

    private companion object {
        const val REQUEST_CODE = 4713
    }
}
