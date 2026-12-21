package com.josefo.screenrec.backend.scrcpy

import android.content.Context
import com.josefo.screenrec.backend.config.computeMaxSize
import com.josefo.screenrec.backend.model.AudioSource
import com.josefo.screenrec.backend.model.OutputFormat
import com.josefo.screenrec.backend.model.RecordingConfig
import com.josefo.screenrec.backend.priority.ProcessPriorityManager
import com.josefo.screenrec.backend.tools.BundledTools
import java.io.File

/**
 * Builder pattern: assembles the scrcpy command line from the user's
 * [RecordingConfig] step by step, keeping [ScrcpyEngine] focused on process
 * lifecycle and environment management.
 */
class ScrcpyCommandBuilder(private val context: Context) {

    fun build(
        config: RecordingConfig,
        serial: String,
        outputFile: File,
        pidFile: File,
    ): List<String> {
        val scrcpy = BundledTools.scrcpyExecutable(context)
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
            // AAC works in MP4 containers. For MKV recordings keep scrcpy's
            // default (Opus): MKV timestamps are millisecond-rounded, which
            // breaks AAC stream-copy into MP4, so the remuxer re-encodes audio
            // to AAC instead.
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

        return ProcessPriorityManager.commandWithPidFile(
            command = args,
            priority = config.processPriority,
            pidFile = pidFile,
        )
    }
}
