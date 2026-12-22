package com.josefo.screenrec.backend.tools

import android.content.Context
import java.io.File

object BundledTools {
    const val SCRCPY_EXEC = "libscrcpy_exec.so"
    const val ADB_EXEC = "libadb_exec.so"
    const val FFMPEG_EXEC = "libffmpeg_exec.so"
    const val SERVER_ASSET = "scrcpy-server"

    fun nativeDir(context: Context): File = File(context.applicationInfo.nativeLibraryDir)

    fun scrcpyExecutable(context: Context): File = requireExecutable(context, SCRCPY_EXEC, "scrcpy")
    fun adbExecutable(context: Context): File = requireExecutable(context, ADB_EXEC, "adb")
    fun ffmpegExecutable(context: Context): File? =
        File(nativeDir(context), FFMPEG_EXEC).takeIf { it.isFile && it.canExecute() }

    private fun requireExecutable(context: Context, name: String, label: String): File {
        val file = File(nativeDir(context), name)
        if (!file.isFile) {
            throw IllegalStateException("Falta el binario embebido de $label ($name)")
        }
        if (!file.canExecute()) {
            file.setExecutable(true, false)
        }
        if (!file.canExecute()) {
            throw IllegalStateException("No se puede ejecutar el binario embebido de $label ($name)")
        }
        return file
    }

    fun extractServer(context: Context): File {
        val target = File(context.filesDir, "tools/$SERVER_ASSET")
        val assetSize = runCatching {
            context.assets.open(SERVER_ASSET).use { it.available().toLong() }
        }.getOrDefault(-1L)
        if (target.isFile && target.length() > 0 && (assetSize <= 0 || target.length() == assetSize)) {
            return target
        }
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "$SERVER_ASSET.tmp")
        context.assets.open(SERVER_ASSET).use { input ->
            tmp.outputStream().use { output -> input.copyTo(output) }
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        return target
    }

    fun prepareDirs(context: Context) {
        File(context.filesDir, "logs").mkdirs()
        File(context.filesDir, ".android").mkdirs()
        File(context.cacheDir, "tmp").mkdirs()
    }

    fun baseEnv(context: Context): MutableMap<String, String> {
        prepareDirs(context)
        val nativeDir = nativeDir(context).absolutePath
        return mutableMapOf(
            "LD_LIBRARY_PATH" to nativeDir,
            "PATH" to "$nativeDir:/system/bin:/system/xbin:/vendor/bin",
            "HOME" to context.filesDir.absolutePath,
            "TMPDIR" to File(context.cacheDir, "tmp").absolutePath,
            // adb derives the public-key comment as LOGNAME@HOSTNAME. Android
            // shows that comment as the device name in Wireless debugging >
            // Paired devices, so present the app as screenrecorder@localhost
            // instead of the default u0_aNNN@localhost.
            "LOGNAME" to ADB_KEY_NAME,
            "HOSTNAME" to ADB_KEY_HOST,
            // Use a private adb server port so the app never depends on (or
            // collides with) another adb server already using 5037.
            "ANDROID_ADB_SERVER_PORT" to ADB_SERVER_PORT,
            "SDL_VIDEODRIVER" to "dummy",
            "LC_ALL" to "C",
        )
    }

    const val ADB_KEY_NAME = "screenrecorder"
    const val ADB_KEY_HOST = "localhost"
    const val ADB_SERVER_PORT = "5038"

    fun logsDir(context: Context): File = File(context.filesDir, "logs").apply { mkdirs() }

    fun stagingDir(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "staging").apply { mkdirs() }
}
