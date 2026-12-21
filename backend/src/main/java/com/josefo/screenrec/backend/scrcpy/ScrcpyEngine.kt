package com.josefo.screenrec.backend.scrcpy

import android.content.Context
import android.system.Os
import android.system.OsConstants
import com.josefo.screenrec.backend.model.RecordingConfig
import com.josefo.screenrec.backend.tools.BundledTools
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class ScrcpyEngine(private val context: Context) {

    data class Session(
        val process: Process,
        val outputFile: File,
        val logFile: File,
        val pidFile: File,
        val config: RecordingConfig,
    )

    fun start(config: RecordingConfig, serial: String, outputFile: File): Session {
        val adb = BundledTools.adbExecutable(context)
        val server = BundledTools.extractServer(context)
        outputFile.parentFile?.mkdirs()

        val logFile = File(
            BundledTools.logsDir(context),
            "scrcpy-${TIMESTAMP.format(LocalDateTime.now())}.log",
        )
        val tmpDir = File(context.cacheDir, "tmp").apply { mkdirs() }
        val pidFile = File(tmpDir, "scrcpy-${System.nanoTime()}.pid")
        val command = ScrcpyCommandBuilder(context).build(config, serial, outputFile, pidFile)

        val process = ProcessBuilder(command).apply {
            environment().clear()
            environment().putAll(BundledTools.baseEnv(context))
            environment()["ADB"] = adb.absolutePath
            environment()["SCRCPY_SERVER_PATH"] = server.absolutePath
            redirectErrorStream(true)
        }.start()

        return Session(process, outputFile, logFile, pidFile, config)
    }

    fun stop(session: Session) {
        // SIGINT lets scrcpy finalize the container (cues/duration) before exiting.
        // Process.destroy() would send SIGTERM, which terminates it abruptly.
        val pid = runCatching { session.pidFile.readText().trim().toInt() }.getOrNull()
        if (pid != null && pid > 0 && runCatching { Os.kill(pid, OsConstants.SIGINT) }.isSuccess) {
            return
        }
        session.process.destroy()
    }

    fun forceStop(session: Session) {
        session.process.destroyForcibly()
        runCatching { session.pidFile.delete() }
    }

    companion object {
        private val TIMESTAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
        fun timestamp(): String = TIMESTAMP.format(LocalDateTime.now())
    }
}
