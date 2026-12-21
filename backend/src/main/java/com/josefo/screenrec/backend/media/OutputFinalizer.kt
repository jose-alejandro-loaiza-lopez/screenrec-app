package com.josefo.screenrec.backend.media

import com.josefo.screenrec.backend.model.OutputFormat
import com.josefo.screenrec.backend.model.RecordingConfig
import java.io.File

/**
 * Strategy pattern: each output format knows how to finalize and publish a
 * staged recording. [OutputFinalizerFactory] selects the implementation.
 */
interface OutputFinalizer {
    suspend fun finalize(file: File, config: RecordingConfig): Result<String>
}

class Mp4DirectFinalizer(
    private val publisher: MediaStorePublisher,
) : OutputFinalizer {
    override suspend fun finalize(file: File, config: RecordingConfig): Result<String> =
        publishSingle(publisher, file, file.name, "video/mp4")
}

class MkvOnlyFinalizer(
    private val publisher: MediaStorePublisher,
) : OutputFinalizer {
    override suspend fun finalize(file: File, config: RecordingConfig): Result<String> =
        publishSingle(publisher, file, file.name, "video/x-matroska")
}

class MkvToMp4Finalizer(
    private val publisher: MediaStorePublisher,
    private val remuxer: MkvRemuxer,
) : OutputFinalizer {
    override suspend fun finalize(file: File, config: RecordingConfig): Result<String> {
        return try {
            if (!file.isFile) {
                return Result.failure(IllegalStateException("No se encontró el archivo grabado"))
            }
            val tmpMp4 = File(file.parentFile, "${file.nameWithoutExtension}.tmp.mp4")
            val converted = remuxer.remuxToMp4(
                input = file,
                output = tmpMp4,
                codec = config.videoCodec,
                audioBitrateKbps = config.audioBitrateKbps,
                priority = config.processPriority,
            )
            if (converted.isFailure) {
                val published = publisher.publish(file, file.name, "video/x-matroska").getOrThrow()
                runCatching { file.delete() }
                return Result.failure(
                    IllegalStateException(
                        "No se pudo convertir a MP4; se guardó el MKV en ${published.displayPath}. " +
                            (converted.exceptionOrNull()?.message ?: ""),
                    ),
                )
            }
            val finalMp4 = File(file.parentFile, "${file.nameWithoutExtension}.mp4")
            if (finalMp4.exists()) finalMp4.delete()
            if (!tmpMp4.renameTo(finalMp4)) {
                tmpMp4.copyTo(finalMp4, overwrite = true)
                tmpMp4.delete()
            }
            val published = publisher.publish(finalMp4, finalMp4.name, "video/mp4").getOrThrow()
            runCatching { finalMp4.delete() }
            runCatching { file.delete() }
            Result.success(published.displayPath)
        } catch (t: Throwable) {
            Result.failure(IllegalStateException(t.message ?: "No se pudo guardar la grabación", t))
        }
    }
}

object OutputFinalizerFactory {
    fun create(
        format: OutputFormat,
        publisher: MediaStorePublisher,
        remuxer: MkvRemuxer,
    ): OutputFinalizer = when (format) {
        OutputFormat.MP4_DIRECT -> Mp4DirectFinalizer(publisher)
        OutputFormat.MKV_ONLY -> MkvOnlyFinalizer(publisher)
        OutputFormat.MKV_CONVERT_MP4 -> MkvToMp4Finalizer(publisher, remuxer)
    }
}

private suspend fun publishSingle(
    publisher: MediaStorePublisher,
    file: File,
    displayName: String,
    mimeType: String,
): Result<String> {
    return try {
        if (!file.isFile) {
            return Result.failure(IllegalStateException("No se encontró el archivo grabado"))
        }
        val published = publisher.publish(file, displayName, mimeType).getOrThrow()
        runCatching { file.delete() }
        Result.success(published.displayPath)
    } catch (t: Throwable) {
        Result.failure(IllegalStateException(t.message ?: "No se pudo guardar la grabación", t))
    }
}
