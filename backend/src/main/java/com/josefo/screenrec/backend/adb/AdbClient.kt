package com.josefo.screenrec.backend.adb

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.josefo.screenrec.backend.tools.BundledTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

class AdbClient(private val context: Context) {

    data class CommandResult(
        val exitCode: Int,
        val output: String,
        val timedOut: Boolean,
    )

    private val adbPrefs = context.applicationContext
        .getSharedPreferences("screenrec_adb", Context.MODE_PRIVATE)

    private var lastConnectedSerial: String?
        get() = adbPrefs.getString(KEY_LAST_SERIAL, null)
        set(value) {
            adbPrefs.edit().putString(KEY_LAST_SERIAL, value).apply()
        }

    fun run(args: List<String>, timeoutMs: Long = 15_000L): CommandResult {
        val adb = BundledTools.adbExecutable(context)
        val command = listOf(adb.absolutePath) + args
        val process = ProcessBuilder(command).apply {
            environment().clear()
            environment().putAll(BundledTools.baseEnv(context))
            redirectErrorStream(true)
        }.start()

        val output = StringBuilder()
        val reader = Thread {
            try {
                process.inputStream.bufferedReader().use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        synchronized(output) {
                            output.appendLine(line)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }

        val finished = runCatching { process.waitFor(timeoutMs, TimeUnit.MILLISECONDS) }
            .getOrDefault(false)
        if (!finished) {
            process.destroyForcibly()
            runCatching { process.waitFor(1, TimeUnit.SECONDS) }
        }
        reader.join(1000)
        val text = synchronized(output) { output.toString().trim() }
        return CommandResult(
            exitCode = if (finished) runCatching { process.exitValue() }.getOrDefault(-1) else -1,
            output = text,
            timedOut = !finished,
        )
    }

    fun detectSerial(): String {
        val prop = runSystem("getprop", "service.adb.tcp.port")?.trim().orEmpty()
        val port = prop.toIntOrNull()?.takeIf { it > 0 } ?: 5555
        return "127.0.0.1:$port"
    }

    fun hasWriteSecureSettings(): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    private fun runSystem(vararg args: String): String? = runCatching {
        val p = ProcessBuilder(*args).redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().use { it.readText() }
        p.waitFor(3, TimeUnit.SECONDS)
        text
    }.getOrNull()

    /** Quick TCP probe: detects whether adbd is actually listening on the TCP port. */
    private fun isTcpReachable(serial: String, timeoutMs: Int = 700): Boolean {
        val host = serial.substringBeforeLast(':', "127.0.0.1")
        val port = serial.substringAfterLast(':', "").toIntOrNull() ?: return false
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Ensures the app's private adb server is connected to the device's adbd.
     *
     * Connection order when [autoConnect] is enabled:
     * 1. Reuse an already-connected serial saved in preferences or the legacy TCP port.
     * 2. Legacy ADB TCP (`service.adb.tcp.port` / 5555).
     * 3. If legacy TCP is not listening and the app holds the special
     *    `WRITE_SECURE_SETTINGS` permission (Android 13+), re-enable wireless
     *    debugging via `Settings.Global` and discover its local TLS port via
     *    mDNS/NSD (same technique as Shizuku's non-root autostart).
     *
     * @param autoConnect when false, only checks an already established connection.
     * @param waitForAuthorization when false (boot auto-connect), returns right
     * away if the device is unauthorized instead of waiting for the user.
     */
    suspend fun ensureConnected(
        timeoutMs: Long = 60_000L,
        autoConnect: Boolean = true,
        waitForAuthorization: Boolean = true,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            // adb reads LOGNAME/HOSTNAME when it starts, so restart the private
            // server once after an update that changes the advertised key name.
            if (adbPrefs.getString(KEY_ADB_KEY_NAME, null) != BundledTools.ADB_KEY_NAME) {
                run(listOf("kill-server"), timeoutMs = 5_000L)
                adbPrefs.edit().putString(KEY_ADB_KEY_NAME, BundledTools.ADB_KEY_NAME).apply()
            }
            run(listOf("start-server"), timeoutMs = 10_000L)

            if (!autoConnect) {
                Log.i(TAG, "Auto-conexión ADB desactivada; comprobando conexión existente")
                val existing = checkExistingConnection()
                if (existing != null) {
                    Log.i(TAG, "ADB ya conectado en $existing")
                    return@withContext Result.success(existing)
                }
                return@withContext Result.failure(
                    IllegalStateException(
                        "ADB no está conectado. Activa «Conectar ADB automáticamente» " +
                            "o pulsa «Probar conexión ADB» antes de grabar.",
                    ),
                )
            }

            val existing = checkExistingConnection()
            if (existing != null) {
                Log.i(TAG, "ADB ya conectado en $existing")
                return@withContext Result.success(existing)
            }

            val legacySerial = detectSerial()
            Log.i(TAG, "Conectando ADB a $legacySerial")
            var reachable = isTcpReachable(legacySerial)
            if (!reachable && waitForAuthorization) {
                delay(350L)
                reachable = isTcpReachable(legacySerial)
            }
            if (reachable) {
                return@withContext connectAndWait(legacySerial, timeoutMs, waitForAuthorization)
            }

            Log.w(TAG, "ADB TCP no accesible en $legacySerial")
            if (!canUseWirelessDebugging()) {
                return@withContext Result.failure(
                    IllegalStateException(tcpNotActiveMessage(legacySerial)),
                )
            }

            Log.i(TAG, "Reactivando depuración inalámbrica con WRITE_SECURE_SETTINGS")
            if (!enableWirelessDebugging()) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "No se pudo reactivar la depuración inalámbrica. " +
                            "Actívala manualmente o concede WRITE_SECURE_SETTINGS a la app.",
                    ),
                )
            }
            val discoveryTimeout = if (waitForAuthorization) 7_000L else 4_500L
            val tlsPort = discoverTlsPort(discoveryTimeout)
            if (tlsPort == null) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "ADB TCP no está activo en $legacySerial y no se encontró el servicio de " +
                            "depuración inalámbrica tras reactivarlo. Comprueba la depuración " +
                            "inalámbrica del sistema o activa el ADB TCP en el puerto 5555.",
                    ),
                )
            }
            val tlsSerial = "127.0.0.1:$tlsPort"
            Log.i(TAG, "Conectando ADB por TLS inalámbrico en $tlsSerial")
            var tlsReachable = isTcpReachable(tlsSerial, 1_000)
            if (!tlsReachable) {
                delay(300L)
                tlsReachable = isTcpReachable(tlsSerial, 1_000)
            }
            if (!tlsReachable) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "Se encontró la depuración inalámbrica en el puerto $tlsPort pero no responde.",
                    ),
                )
            }
            connectAndWait(tlsSerial, timeoutMs.coerceAtMost(20_000L), waitForAuthorization)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(IllegalStateException(t.message ?: "No se pudo conectar a ADB", t))
        }
    }

    private fun checkExistingConnection(): String? {
        val candidates = listOfNotNull(lastConnectedSerial, detectSerial()).distinct()
        for (serial in candidates) {
            val state = run(listOf("-s", serial, "get-state"), timeoutMs = 4_000L)
            if (!state.timedOut && state.output.trim() == "device") {
                lastConnectedSerial = serial
                return serial
            }
        }
        return null
    }

    private suspend fun connectAndWait(
        serial: String,
        timeoutMs: Long,
        waitForAuthorization: Boolean,
    ): Result<String> {
        val connectOutput = run(listOf("connect", serial), timeoutMs = 8_000L).output
        var lastOutput = connectOutput

        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val state = run(listOf("-s", serial, "get-state"), timeoutMs = 5_000L)
            if (state.output.isNotBlank()) lastOutput = state.output
            if (!state.timedOut && state.output.trim() == "device") {
                lastConnectedSerial = serial
                Log.i(TAG, "ADB listo en $serial")
                return Result.success(serial)
            }
            val unauthorized = isAuthError(lastOutput) || isAuthError(connectOutput)
            if (!waitForAuthorization) {
                return Result.failure(
                    IllegalStateException(
                        if (unauthorized) {
                            "ADB sin autorizar en $serial. Acepta el diálogo «Permitir depuración USB» en la pantalla."
                        } else {
                            "ADB no está listo en $serial." +
                                lastOutput.takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty()
                        },
                    ),
                )
            }
            if (System.currentTimeMillis() >= deadline) break
            run(listOf("connect", serial), timeoutMs = 5_000L)
            delay(800L)
        }

        val unauthorized = isAuthError(lastOutput) || isAuthError(connectOutput)
        return Result.failure(
            IllegalStateException(
                "ADB no responde en $serial. Activa Depuración inalámbrica / ADB TCP (puerto 5555)." +
                    if (unauthorized) {
                        "\nAcepta el diálogo «Permitir depuración USB» en la pantalla."
                    } else {
                        lastOutput.takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty()
                    },
            ),
        )
    }

    private fun canUseWirelessDebugging(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && hasWriteSecureSettings()

    private fun enableWirelessDebugging(): Boolean {
        if (!hasWriteSecureSettings()) return false
        return runCatching {
            val cr = context.contentResolver
            Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
            Settings.Global.putInt(cr, "adb_enabled", 1)
            Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L)
            Log.i(TAG, "Depuración inalámbrica reactivada mediante WRITE_SECURE_SETTINGS")
            true
        }.onFailure {
            Log.w(TAG, "No se pudo reactivar la depuración inalámbrica", it)
        }.getOrDefault(false)
    }

    private suspend fun discoverTlsPort(timeoutMs: Long): Int? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val remaining = deadline - System.currentTimeMillis()
            val port = AdbTlsDiscovery.discoverLocalPort(
                context,
                timeoutMs = minOf(remaining, 2_500L).coerceAtLeast(800L),
            )
            if (port != null) return port
            delay(400L)
        }
        return null
    }

    private fun tcpNotActiveMessage(serial: String): String = buildString {
        append(
            "ADB TCP no está activo en $serial. Tras reiniciar el teléfono suele ser necesario " +
                "activar la depuración inalámbrica / ADB TCP (puerto 5555).",
        )
        if (!hasWriteSecureSettings()) {
            append(
                "\nPara reconectar automáticamente con la depuración inalámbrica desactivada, " +
                    "concede el permiso especial WRITE_SECURE_SETTINGS: " +
                    "adb shell pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS",
            )
        }
    }

    private fun isAuthError(text: String): Boolean =
        text.contains("unauthorized", ignoreCase = true) ||
            text.contains("authenticate", ignoreCase = true)

    companion object {
        private const val TAG = "ScreenRecAdb"
        private const val KEY_LAST_SERIAL = "last_serial"
        private const val KEY_ADB_KEY_NAME = "adb_key_name"
    }
}
