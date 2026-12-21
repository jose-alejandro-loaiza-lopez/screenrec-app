package com.josefo.screenrec.backend.media

import android.content.Context
import com.josefo.screenrec.backend.model.ProcessPriority
import com.josefo.screenrec.backend.model.VideoCodec
import com.josefo.screenrec.backend.priority.ProcessPriorityManager
import com.josefo.screenrec.backend.tools.BundledTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

class MkvRemuxer(private val context: Context) {

    suspend fun remuxToMp4(
        input: File,
        output: File,
        codec: VideoCodec,
        audioBitrateKbps: Int,
        priority: ProcessPriority,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val ffmpeg = BundledTools.ffmpegExecutable(context)
                    ?: return@withContext Result.failure(IllegalStateException("Falta ffmpeg embebido"))
                output.parentFile?.mkdirs()
                if (output.exists()) output.delete()
                val args = mutableListOf(
                    ffmpeg.absolutePath,
                    "-y", "-hide_banner", "-loglevel", "error",
                    "-i", input.absolutePath,
                    "-map", "0:v:0?",
                    "-map", "0:a:0?",
                    "-c:v", "copy",
                    // scrcpy's MKV muxer rounds timestamps to milliseconds, so AAC
                    // (1024-sample frames) cannot be stream-copied into MP4.
                    // Re-encoding the audio to AAC keeps the video untouched.
                    "-c:a", "aac",
                    "-b:a", "${audioBitrateKbps.coerceIn(64, 512)}k",
                )
                if (codec == VideoCodec.H265) {
                    args += listOf("-tag:v", "hvc1")
                }
                args += listOf("-movflags", "+faststart", output.absolutePath)

                val command = ProcessPriorityManager.prioritizedCommand(args, priority)
                val process = ProcessBuilder(command).apply {
                    environment().clear()
                    environment().putAll(BundledTools.baseEnv(context))
                    redirectErrorStream(true)
                }.start()
                val text = StringBuilder()
                val reader = Thread {
                    runCatching {
                        process.inputStream.bufferedReader().use { r ->
                            r.forEachLine { synchronized(text) { text.appendLine(it) } }
                        }
                    }
                }.apply { isDaemon = true; start() }
                val finished = runCatching { process.waitFor(120, TimeUnit.SECONDS) }
                    .getOrDefault(false)
                if (!finished) {
                    process.destroyForcibly()
                    return@withContext Result.failure(IllegalStateException("ffmpeg agotó el tiempo de espera"))
                }
                reader.join(1000)
                if (process.exitValue() != 0 || !output.isFile || output.length() == 0L) {
                    output.delete()
                    val detail = synchronized(text) { text.toString().trim() }
                        .ifBlank { "código ${process.exitValue()}" }
                    Result.failure(IllegalStateException("No se pudo convertir a MP4: $detail"))
                } else {
                    Result.success(Unit)
                }
            } catch (t: Throwable) {
                Result.failure(IllegalStateException(t.message ?: "Error al convertir a MP4", t))
            }
        }
}
