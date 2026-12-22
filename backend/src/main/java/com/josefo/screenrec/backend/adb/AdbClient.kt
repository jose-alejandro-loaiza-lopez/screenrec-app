package com.josefo.screenrec.backend.adb

import android.content.Context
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
     * @param autoConnect when false, only checks an already established
     * connection (no `adb connect` attempt).
     * @param waitForAuthorization when false (boot auto-connect), returns right
     * away if the device is unauthorized instead of waiting for the user.
     */
    suspend fun ensureConnected(
        timeoutMs: Long = 60_000L,
        autoConnect: Boolean = true,
        waitForAuthorization: Boolean = true,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val serial = detectSerial()

            if (!autoConnect) {
                Log.i(TAG, "Auto-conexión ADB desactivada; comprobando conexión existente en $serial")
                run(listOf("start-server"), timeoutMs = 10_000L)
                val state = run(listOf("-s", serial, "get-state"), timeoutMs = 5_000L)
                val output = state.output.trim()
                if (!state.timedOut && output == "device") {
                    Log.i(TAG, "ADB ya conectado en $serial")
                    return@withContext Result.success(serial)
                }
                return@withContext Result.failure(
                    IllegalStateException(
                        "ADB no está conectado en $serial. Activa «Conectar ADB automáticamente» " +
                            "o pulsa «Probar conexión ADB» antes de grabar." +
                            if (output.isNotBlank()) "\n$output" else "",
                    ),
                )
            }

            Log.i(TAG, "Conectando ADB a $serial")
            // After a reboot adbd/TCP usually is not listening. Probe first so
            // the app fails fast instead of staying in "Starting" for a minute.
            var reachable = isTcpReachable(serial)
            if (!reachable && waitForAuthorization) {
                delay(350L)
                reachable = isTcpReachable(serial)
            }
            if (!reachable) {
                Log.w(TAG, "ADB TCP no accesible en $serial")
                return@withContext Result.failure(
                    IllegalStateException(
                        "ADB TCP no está activo en $serial. Tras reiniciar el teléfono suele ser necesario " +
                            "activar la depuración inalámbrica / ADB TCP (puerto 5555).",
                    ),
                )
            }

            run(listOf("start-server"), timeoutMs = 10_000L)
            val connectOutput = run(listOf("connect", serial), timeoutMs = 8_000L).output
            var lastOutput = connectOutput

            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val state = run(listOf("-s", serial, "get-state"), timeoutMs = 5_000L)
                if (state.output.isNotBlank()) lastOutput = state.output
                if (!state.timedOut && state.output.trim() == "device") {
                    Log.i(TAG, "ADB listo en $serial")
                    return@withContext Result.success(serial)
                }
                val unauthorized = isAuthError(lastOutput) || isAuthError(connectOutput)
                if (!waitForAuthorization) {
                    return@withContext Result.failure(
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
                run(listOf("connect", serial), timeoutMs = 5_000L)
                delay(800L)
            }

            val unauthorized = isAuthError(lastOutput) || isAuthError(connectOutput)
            Result.failure(
                IllegalStateException(
                    "ADB no responde en $serial. Activa Depuración inalámbrica / ADB TCP (puerto 5555)." +
                        if (unauthorized) {
                            "\nAcepta el diálogo «Permitir depuración USB» en la pantalla."
                        } else {
                            lastOutput.takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty()
                        },
                ),
            )
        } catch (t: Throwable) {
            Result.failure(IllegalStateException(t.message ?: "No se pudo conectar a ADB", t))
        }
    }

    private fun isAuthError(text: String): Boolean =
        text.contains("unauthorized", ignoreCase = true) ||
            text.contains("authenticate", ignoreCase = true)

    companion object {
        private const val TAG = "ScreenRecAdb"
    }
}
