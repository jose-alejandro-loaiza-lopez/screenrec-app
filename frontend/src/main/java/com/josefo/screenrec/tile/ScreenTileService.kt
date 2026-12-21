package com.josefo.screenrec.tile

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.josefo.screenrec.CollapseActivity
import com.josefo.screenrec.backend.ScreenRecorder
import com.josefo.screenrec.backend.model.RecordingState

class ScreenTileService : TileService() {

    override fun onStartListening() {
        updateTile(ScreenRecorder.getInstance(this).state.value)
    }

    override fun onClick() {
        val recorder = ScreenRecorder.getInstance(this)
        val targetRecording = !recorder.state.value.isActive
        updateTile(if (targetRecording) RecordingState.Starting() else RecordingState.Stopping(0L, ""))
        if (targetRecording) recorder.start() else recorder.stop()
        collapsePanel()
    }

    private fun updateTile(state: RecordingState) {
        val tile = qsTile ?: return
        val active = state.isActive
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (active) "Grabando pantalla" else "Grabar pantalla"
        tile.contentDescription = if (active) "Detener grabación" else "Grabar pantalla"
        if (Build.VERSION.SDK_INT >= 30) {
            val config = ScreenRecorder.getInstance(this).config.value
            tile.subtitle = "${config.resolution.label} • ${config.fps.value}fps • ${config.videoCodec.label}"
        }
        tile.updateTile()
    }

    private fun collapsePanel() {
        try {
            val intent = Intent(this, CollapseActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            val pending = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } catch (_: Throwable) {
            runCatching {
                val statusBar = getSystemService(Context.STATUS_BAR_SERVICE)
                statusBar?.javaClass?.getMethod("collapsePanels")?.invoke(statusBar)
            }
        }
    }

    companion object {
        fun requestUpdate(context: Context) {
            runCatching {
                TileService.requestListeningState(
                    context,
                    ComponentName(context, ScreenTileService::class.java),
                )
            }
        }
    }
}
