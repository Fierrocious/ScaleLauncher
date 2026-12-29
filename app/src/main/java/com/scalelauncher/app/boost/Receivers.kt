package com.scalelauncher.app.boost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.scalelauncher.app.Shell

/** After a reboot or an update, finishes any restore that was interrupted. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = Boost.prefs(context)
        prefs.edit().remove("session").apply()
        if (prefs.getBoolean("monitor", false) || Boost.engine(context).pending().any { it.owner != Change.MANUAL }) {
            BoostService.check(context)
        }
    }
}

/** Quick Settings: restores if something is changed, otherwise turns automatic boost on or off. */
class BoostTile : TileService() {
    override fun onStartListening() = paint()

    override fun onClick() {
        Shell.init(this)
        val prefs = Boost.prefs(this)
        if (Boost.engine(this).pending().isNotEmpty()) {
            BoostService.restoreAll(this)
            // Restore here too, in case Android refuses to start the service from a tile.
            Boost.worker.execute { Boost.restoreAll(applicationContext) }
        }
        else {
            prefs.edit().putBoolean("monitor", !prefs.getBoolean("monitor", false)).commit()
            BoostService.check(this)
        }
        paint()
    }

    private fun paint() {
        val tile = qsTile ?: return
        val on = Boost.prefs(this).getBoolean("monitor", false)
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (Boost.engine(this).pending().isNotEmpty()) "Restore all" else "Game boost"
        tile.updateTile()
    }
}
