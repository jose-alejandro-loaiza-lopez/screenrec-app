package com.josefo.screenrec.backend.config

import android.content.Context
import android.content.SharedPreferences
import com.josefo.screenrec.backend.model.RecordingState

class RecordingStateStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(state: RecordingState) {
        // Start from a clean snapshot so fields from a previous state (for
        // example an old error message) do not leak into the new state.
        val editor = prefs.edit().clear()
        when (state) {
            RecordingState.Idle -> {
                editor.putString(KEY_TYPE, TYPE_IDLE)
            }
            is RecordingState.Starting -> {
                editor.putString(KEY_TYPE, TYPE_STARTING)
                    .putLong(KEY_STARTED_AT, state.startedAtMillis)
            }
            is RecordingState.Recording -> {
                editor.putString(KEY_TYPE, TYPE_RECORDING)
                    .putLong(KEY_STARTED_AT, state.startedAtMillis)
                    .putString(KEY_OUTPUT, state.outputPath)
            }
            is RecordingState.Stopping -> {
                editor.putString(KEY_TYPE, TYPE_STOPPING)
                    .putLong(KEY_STARTED_AT, state.startedAtMillis)
                    .putString(KEY_OUTPUT, state.outputPath)
            }
            is RecordingState.Error -> {
                editor.putString(KEY_TYPE, TYPE_ERROR)
                    .putString(KEY_ERROR, state.message)
                    .putString(KEY_OUTPUT, state.outputPath)
            }
        }
        editor.apply()
    }

    fun load(): RecordingState {
        return when (prefs.getString(KEY_TYPE, TYPE_IDLE)) {
            TYPE_STARTING -> RecordingState.Starting(prefs.getLong(KEY_STARTED_AT, System.currentTimeMillis()))
            TYPE_RECORDING -> RecordingState.Recording(
                startedAtMillis = prefs.getLong(KEY_STARTED_AT, System.currentTimeMillis()),
                outputPath = prefs.getString(KEY_OUTPUT, "").orEmpty(),
            )
            TYPE_STOPPING -> RecordingState.Stopping(
                startedAtMillis = prefs.getLong(KEY_STARTED_AT, System.currentTimeMillis()),
                outputPath = prefs.getString(KEY_OUTPUT, "").orEmpty(),
            )
            TYPE_ERROR -> RecordingState.Error(
                message = prefs.getString(KEY_ERROR, "Error desconocido").orEmpty(),
                outputPath = prefs.getString(KEY_OUTPUT, null),
            )
            else -> RecordingState.Idle
        }
    }

    companion object {
        private const val PREFS_NAME = "screenrec_state"
        private const val KEY_TYPE = "type"
        private const val KEY_STARTED_AT = "started_at"
        private const val KEY_OUTPUT = "output"
        private const val KEY_ERROR = "error"

        private const val TYPE_IDLE = "idle"
        private const val TYPE_STARTING = "starting"
        private const val TYPE_RECORDING = "recording"
        private const val TYPE_STOPPING = "stopping"
        private const val TYPE_ERROR = "error"
    }
}
