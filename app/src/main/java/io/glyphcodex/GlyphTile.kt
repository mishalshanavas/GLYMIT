package io.glyphcodex

import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

class GlyphTile : TileService() {
    private val app get() = application as GlyphApp

    override fun onStartListening() {
        super.onStartListening()
        display(app.running && app.model.monitoring)
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { toggle() } else toggle()
    }

    private fun toggle() {
        if (!app.model.signedIn || app.model.expired) {
            openApp()
            return
        }
        val enable = !(app.running && app.model.monitoring)
        app.model.enableMonitoring(enable)
        val started = app.syncMonitoring()
        display(started)
        // Some Android builds require a visible activity for a cold service start.
        if (enable && !started) openApp()
    }

    private fun display(active: Boolean) {
        val tile = qsTile ?: return
        tile.state = when {
            !app.strip.supported || app.motion == null -> Tile.STATE_UNAVAILABLE
            active -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.subtitle = when {
            !app.model.signedIn || app.model.expired -> "Sign in"
            !active -> "Off"
            else -> app.model.title(app.model.monitoredPage)
        }
        tile.updateTile()
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
    }
}

internal fun requestGlyphTile(context: Context) {
    val component = ComponentName(context, GlyphTile::class.java)
    val manager = context.getSystemService(StatusBarManager::class.java)
    manager.requestAddTileService(component, "GLYMIT",
        Icon.createWithResource(context, R.drawable.ic_glyph), context.mainExecutor) { result ->
        val message = when (result) {
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "GLYMIT is already in Quick Settings"
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Added to Quick Settings"
            else -> "You can add GLYMIT from Quick Settings → Edit"
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
}
