package com.josefo.screenrec.backend

import android.content.Context
import android.content.Intent
import com.josefo.screenrec.backend.adb.AdbClient
import com.josefo.screenrec.backend.config.RecordingPreferences
import com.josefo.screenrec.backend.config.RecordingStateStore
import com.josefo.screenrec.backend.model.RecordingConfig
import com.josefo.screenrec.backend.model.RecordingState
import com.josefo.screenrec.backend.recorder.RecordingService
import com.josefo.screenrec.backend.scrcpy.ScrcpyEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ScreenRecorder private constructor(context: Context) {
    val appContext: Context = context.applicationContext
    val preferences = RecordingPreferences(appContext)
    private val stateStore = RecordingStateStore(appContext)

    private val initialPersistence = stateStore.load()
    private val initialState: RecordingState =
        if (initialPersistence.isActive) {
            RecordingState.Error("La grabación anterior se interrumpió inesperadamente")
        } else {
            initialPersistence
        }

    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    private val _lastSavedPath = MutableStateFlow<String?>(null)
    val lastSavedPath: StateFlow<String?> = _lastSavedPath.asStateFlow()

    val config: StateFlow<RecordingConfig> = preferences.config

    val adbClient: AdbClient = AdbClient(appContext)
    val engine: ScrcpyEngine = ScrcpyEngine(appContext)

    internal fun updateState(newState: RecordingState) {
        _state.value = newState
        stateStore.save(newState)
        val intent = Intent(ACTION_STATE_CHANGED).setPackage(appContext.packageName)
        appContext.sendBroadcast(intent)
    }

    internal fun setLastSavedPath(path: String) {
        _lastSavedPath.value = path
    }

    fun updateConfig(transform: (RecordingConfig) -> RecordingConfig) {
        preferences.update(transform)
    }

    fun start() {
        RecordingService.start(appContext)
    }

    fun stop() {
        RecordingService.stop(appContext)
    }

    fun toggle() {
        if (_state.value.isActive) stop() else start()
    }

    companion object {
        const val ACTION_STATE_CHANGED = "com.josefo.screenrec.action.STATE_CHANGED"

        @Volatile
        private var instance: ScreenRecorder? = null

        fun getInstance(context: Context): ScreenRecorder =
            instance ?: synchronized(this) {
                instance ?: ScreenRecorder(context.applicationContext).also { instance = it }
            }
    }
}
