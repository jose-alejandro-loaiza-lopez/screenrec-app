package com.josefo.screenrec.backend.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class MediaStorePublisher(private val context: Context) {

    data class PublishedFile(
        val uri: Uri,
        val displayPath: String,
    )

    suspend fun publish(source: File, displayName: String, mimeType: String): Result<PublishedFile> =
        withContext(Dispatchers.IO) {
            var uri: Uri? = null
            try {
                if (!source.isFile || source.length() == 0L) {
                    return@withContext Result.failure(IllegalStateException("El archivo grabado está vacío o no existe"))
                }
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/ScreenRecorder")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                    ?: return@withContext Result.failure(IllegalStateException("MediaStore no creó el archivo"))
                resolver.openOutputStream(uri)?.use { output ->
                    source.inputStream().use { input -> input.copyTo(output) }
                } ?: return@withContext Result.failure(IllegalStateException("No se pudo abrir el archivo destino"))

                val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                val publishedUri = uri
                return@withContext Result.success(
                    PublishedFile(
                        uri = publishedUri,
                        displayPath = "/storage/emulated/0/${Environment.DIRECTORY_DCIM}/ScreenRecorder/$displayName",
                    ),
                )
            } catch (t: Throwable) {
                runCatching { uri?.let { context.contentResolver.delete(it, null, null) } }
                Result.failure(IllegalStateException(t.message ?: "No se pudo guardar en Galería", t))
            }
        }
}
