package com.josefo.screenrec.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.josefo.screenrec.backend.ScreenRecorder
import com.josefo.screenrec.backend.model.RecordingConfig
import com.josefo.screenrec.backend.model.RecordingState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

sealed interface AdbUiStatus {
    data object Unknown : AdbUiStatus
    data object Checking : AdbUiStatus
    data class Connected(val serial: String) : AdbUiStatus
    data class Error(val message: String) : AdbUiStatus
}

sealed interface ShizukuGrantState {
    data object Idle : ShizukuGrantState
    data object Working : ShizukuGrantState
    data class Error(val message: String) : ShizukuGrantState
}

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val recorder = ScreenRecorder.getInstance(application)

    val config: StateFlow<RecordingConfig> = recorder.config
    val recordingState: StateFlow<RecordingState> = recorder.state
    val lastSavedPath: StateFlow<String?> = recorder.lastSavedPath

    private val _adbStatus = MutableStateFlow<AdbUiStatus>(AdbUiStatus.Unknown)
    val adbStatus: StateFlow<AdbUiStatus> = _adbStatus.asStateFlow()

    private val _shizukuGrantState = MutableStateFlow<ShizukuGrantState>(ShizukuGrantState.Idle)
    val shizukuGrantState: StateFlow<ShizukuGrantState> = _shizukuGrantState.asStateFlow()

    private var pendingShizukuPermission: CompletableDeferred<Int>? = null

    private val shizukuPermissionListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE) {
                pendingShizukuPermission?.complete(grantResult)
            }
        }

    init {
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
    }

    override fun onCleared() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        super.onCleared()
    }

    fun updateConfig(transform: (RecordingConfig) -> RecordingConfig) {
        recorder.updateConfig(transform)
    }

    fun startRecording() = recorder.start()

    fun stopRecording() = recorder.stop()

    fun checkAdb() {
        if (_adbStatus.value is AdbUiStatus.Checking) return
        _adbStatus.value = AdbUiStatus.Checking
        viewModelScope.launch {
            val result = recorder.adbClient.ensureConnected(timeoutMs = 25_000L)
            _adbStatus.value = result.fold(
                onSuccess = { AdbUiStatus.Connected(it) },
                onFailure = { AdbUiStatus.Error(it.message ?: "ADB no disponible") },
            )
        }
    }

    fun grantSpecialPermissionWithShizuku() {
        if (_shizukuGrantState.value is ShizukuGrantState.Working) return
        viewModelScope.launch {
            _shizukuGrantState.value = ShizukuGrantState.Working
            _shizukuGrantState.value = try {
                val app = getApplication<Application>()
                if (!hasWriteSecureSettings()) {
                    if (!awaitShizukuBinder()) {
                        error("Shizuku no está activo o no está instalado. Abre Shizuku y vuelve a intentarlo.")
                    }
                    if (Shizuku.isPreV11()) {
                        error("La versión de Shizuku instalada no es compatible.")
                    }
                    if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                        if (Shizuku.shouldShowRequestPermissionRationale() || !requestShizukuPermission()) {
                            error("Shizuku no autorizó a esta app. Actívala en Shizuku → Aplicaciones autorizadas.")
                        }
                    }
                    val command = "pm grant ${app.packageName} " +
                        "android.permission.WRITE_SECURE_SETTINGS"
                    val output = withContext(Dispatchers.IO) { runShizukuCommand(command) }
                    if (!hasWriteSecureSettings()) {
                        error(
                            output.ifBlank {
                                "Shizuku ejecutó el comando pero el permiso sigue sin concederse."
                            },
                        )
                    }
                }
                ShizukuGrantState.Idle
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                ShizukuGrantState.Error(
                    t.message ?: "No se pudo conceder el permiso con Shizuku",
                )
            }
        }
    }

    private fun hasWriteSecureSettings(): Boolean =
        ContextCompat.checkSelfPermission(
            getApplication(),
            Manifest.permission.WRITE_SECURE_SETTINGS,
        ) == PackageManager.PERMISSION_GRANTED

    private suspend fun awaitShizukuBinder(timeoutMs: Long = 2_000L): Boolean {
        if (Shizuku.pingBinder()) return true
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { continuation ->
                val listener = object : Shizuku.OnBinderReceivedListener {
                    override fun onBinderReceived() {
                        Shizuku.removeBinderReceivedListener(this)
                        if (continuation.isActive) continuation.resume(true)
                    }
                }
                Shizuku.addBinderReceivedListenerSticky(listener)
                continuation.invokeOnCancellation {
                    Shizuku.removeBinderReceivedListener(listener)
                }
            }
        } ?: false
    }

    private suspend fun requestShizukuPermission(): Boolean {
        val deferred = CompletableDeferred<Int>()
        pendingShizukuPermission = deferred
        return try {
            Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
            withTimeoutOrNull(60_000L) { deferred.await() } == PackageManager.PERMISSION_GRANTED
        } finally {
            if (pendingShizukuPermission === deferred) pendingShizukuPermission = null
        }
    }

    private fun runShizukuCommand(command: String): String {
        val binder = Shizuku.getBinder() ?: error("Shizuku no está activo")
        val service = IShizukuService.Stub.asInterface(binder)
        val remote = service.newProcess(arrayOf("sh", "-c", command), null, null)
            ?: error("Shizuku no pudo iniciar el comando")
        try {
            val finished = remote.waitForTimeout(10_000L, TimeUnit.MILLISECONDS.name)
            if (!finished) {
                runCatching { remote.destroy() }
                error("Tiempo de espera agotado ejecutando el comando con Shizuku.")
            }
            val stdout = ParcelFileDescriptor.AutoCloseInputStream(remote.inputStream).use { input ->
                input.bufferedReader().readText()
            }
            val stderr = ParcelFileDescriptor.AutoCloseInputStream(remote.errorStream).use { error ->
                error.bufferedReader().readText()
            }
            val exitCode = remote.exitValue()
            val output = listOf(stdout.trim(), stderr.trim())
                .filter { it.isNotEmpty() }
                .joinToString("\n")
            if (exitCode != 0) {
                error(output.ifBlank { "Shizuku devolvió el código $exitCode." })
            }
            return output
        } finally {
            runCatching { remote.destroy() }
        }
    }

    companion object {
        private const val SHIZUKU_PERMISSION_REQUEST_CODE = 1001
    }
}
