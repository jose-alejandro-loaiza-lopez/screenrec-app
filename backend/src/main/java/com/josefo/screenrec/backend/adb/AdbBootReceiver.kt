package com.josefo.screenrec.backend.adb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.josefo.screenrec.backend.ScreenRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * After a reboot, only tries to warm up the app's private adb server and
 * connect to the device's adbd when the "auto-connect ADB" setting is enabled.
 * It NEVER starts RecordingService or a recording.
 */
class AdbBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return

        val appContext = context.applicationContext
        val recorder = ScreenRecorder.getInstance(appContext)
        if (!recorder.config.value.adbAutoConnect) {
            Log.i(TAG, "Auto-conexión ADB desactivada; no se intenta conectar tras reinicio")
            return
        }
        // Avoid triggering the authorization dialog on first boot before the
        // user has ever connected/authorized the app's adb key.
        if (!File(appContext.filesDir, ".android/adbkey").isFile) {
            Log.i(TAG, "Sin clave ADB previa; no se intenta conectar automáticamente tras reinicio")
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                var lastError: String? = null
                for (attempt in 0 until 3) {
                    val result = withTimeoutOrNull(4_500L) {
                        recorder.adbClient.ensureConnected(
                            timeoutMs = 3_500L,
                            autoConnect = true,
                            waitForAuthorization = false,
                        )
                    }
                    if (result != null && result.isSuccess) {
                        Log.i(TAG, "ADB auto-conectado tras reinicio: ${result.getOrNull()}")
                        return@launch
                    }
                    lastError = result?.exceptionOrNull()?.message ?: "tiempo agotado"
                    // If adbd is not listening at all, retry a couple of times in
                    // case it starts a little after BOOT_COMPLETED. Any other
                    // error (unauthorized, etc.) is final for the boot attempt.
                    if (!lastError.contains("no está activo", ignoreCase = true)) break
                    if (attempt < 2) delay(1_200L)
                }
                Log.w(TAG, "No se pudo auto-conectar ADB tras reinicio: $lastError")
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ScreenRecBoot"
    }
}
