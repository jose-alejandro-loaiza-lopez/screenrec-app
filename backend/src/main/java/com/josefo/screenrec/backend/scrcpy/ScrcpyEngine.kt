package com.josefo.screenrec.backend.scrcpy

import android.content.Context
import android.system.Os
import android.system.OsConstants
import com.josefo.screenrec.backend.config.computeMaxSize
import com.josefo.screenrec.backend.model.AudioSource
import com.josefo.screenrec.backend.model.OutputFormat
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
        val scrcpy = BundledTools.scrcpyExecutable(context)
        val adb = BundledTools.adbExecutable(context)
        val server = BundledTools.extractServer(context)
        outputFile.parentFile?.mkdirs()

        val formatFlag = when (config.outputFormat) {
            OutputFormat.MP4_DIRECT -> "mp4"
            OutputFormat.MKV_CONVERT_MP4, OutputFormat.MKV_ONLY -> "mkv"
        }
        val maxSize = computeMaxSize(context, config.resolution)
        val args = buildList {
            add(scrcpy.absolutePath)
            addAll(
                listOf(
                    "-s", serial,
                    "-N",
                    "--no-window",
                    "--record=${outputFile.absolutePath}",
                    "--record-format=$formatFlag",
                    "--max-size=$maxSize",
                    "--min-size-alignment=8",
                    "--max-fps=${config.fps.value}",
                    "--video-codec=${config.videoCodec.scrcpyValue}",
                ),
            )
            if (config.videoBitrateMbps in 1..100) {
                add("--video-bit-rate=${config.videoBitrateMbps}M")
            }
            // AAC works in MP4 containers. For MKV recordings keep scrcpy's default
            // (Opus): MKV timestamps are millisecond-rounded, which breaks AAC
            // stream-copy into MP4, so the remuxer re-encodes audio to AAC instead.
            val audioCodecArgs = if (config.outputFormat == OutputFormat.MP4_DIRECT) {
                listOf("--audio-codec=aac")
            } else {
                emptyList()
            }
            when (config.audioSource) {
                AudioSource.PLAYBACK -> addAll(
                    listOf(
                        "--audio-source=playback",
                        "--audio-dup",
                        "--audio-bit-rate=${config.audioBitrateKbps}K",
                    ) + audioCodecArgs,
                )
                AudioSource.MIC -> addAll(
                    listOf(
                        "--audio-source=mic",
                        "--audio-bit-rate=${config.audioBitrateKbps}K",
                    ) + audioCodecArgs,
                )
                AudioSource.BOTH -> addAll(
                    listOf(
                        "--audio-source=voice-performance",
                        "--audio-bit-rate=${config.audioBitrateKbps}K",
                    ) + audioCodecArgs,
                )
                AudioSource.NONE -> add("--no-audio")
            }
            add("--no-control")
        }

        val logFile = File(
            BundledTools.logsDir(context),
            "scrcpy-${TIMESTAMP.format(LocalDateTime.now())}.log",
        )
        val tmpDir = File(context.cacheDir, "tmp").apply { mkdirs() }
        val pidFile = File(tmpDir, "scrcpy-${System.nanoTime()}.pid")
        // Run through sh so we can learn scrcpy's PID (the shell is replaced with
        // exec, keeping the same PID) and later deliver SIGINT for a graceful stop.
        val command = listOf(
            "/system/bin/sh",
            "-c",
            "echo \$\$ > \"\$1\"; shift; exec \"\$@\"",
            "screenrec",
            pidFile.absolutePath,
        ) + args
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
