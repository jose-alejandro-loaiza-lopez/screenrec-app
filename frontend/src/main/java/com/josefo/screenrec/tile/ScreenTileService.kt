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
        when (val state = recorder.state.value) {
            is RecordingState.Starting, is RecordingState.Recording -> {
                updateTile(
                    RecordingState.Stopping(
                        startedAtMillis = when (state) {
                            is RecordingState.Recording -> state.startedAtMillis
                            is RecordingState.Starting -> state.startedAtMillis
                            else -> 0L
                        },
                        outputPath = (state as? RecordingState.Recording)?.outputPath.orEmpty(),
                    ),
                )
                recorder.stop()
            }
            is RecordingState.Stopping -> Unit
            else -> {
                updateTile(RecordingState.Starting())
                recorder.start()
            }
        }
        collapsePanel()
    }

    private fun updateTile(state: RecordingState) {
        val tile = qsTile ?: return
        val config = ScreenRecorder.getInstance(this).config.value
        val configSummary = "${config.resolution.label} • ${config.fps.value}fps • ${config.videoCodec.label}"
        val (active, label, description, subtitle) = when (state) {
            RecordingState.Idle -> TileVisual(
                active = false,
                label = "Grabar pantalla",
                description = "Grabar pantalla",
                subtitle = configSummary,
            )
            is RecordingState.Starting -> TileVisual(
                active = true,
                label = "Iniciando…",
                description = "Iniciando grabación de pantalla",
                subtitle = "Conectando ADB…",
            )
            is RecordingState.Recording -> TileVisual(
                active = true,
                label = "Grabando pantalla",
                description = "Grabando pantalla, toca para detener",
                subtitle = configSummary,
            )
            is RecordingState.Stopping -> TileVisual(
                active = true,
                label = "Deteniendo…",
                description = "Deteniendo grabación de pantalla",
                subtitle = "Guardando archivo…",
            )
            is RecordingState.Error -> TileVisual(
                active = false,
                label = "Grabar pantalla",
                description = "Error de grabación, toca para reintentar",
                subtitle = "Error: revisa ADB",
            )
        }
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = label
        tile.contentDescription = description
        if (Build.VERSION.SDK_INT >= 30) {
            tile.subtitle = subtitle
        }
        tile.updateTile()
    }

    private data class TileVisual(
        val active: Boolean,
        val label: String,
        val description: String,
        val subtitle: String,
    )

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
