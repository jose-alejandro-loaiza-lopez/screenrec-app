package com.josefo.screenrec.backend.config

import android.content.Context
import android.content.SharedPreferences
import android.util.DisplayMetrics
import android.view.WindowManager
import com.josefo.screenrec.backend.model.AudioSource
import com.josefo.screenrec.backend.model.FpsPreset
import com.josefo.screenrec.backend.model.OutputFormat
import com.josefo.screenrec.backend.model.ProcessPriority
import com.josefo.screenrec.backend.model.RecordingConfig
import com.josefo.screenrec.backend.model.ResolutionPreset
import com.josefo.screenrec.backend.model.VideoCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

class RecordingPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val _config = MutableStateFlow(loadFromPrefs())
    val config: StateFlow<RecordingConfig> = _config.asStateFlow()

    fun update(transform: (RecordingConfig) -> RecordingConfig) {
        synchronized(lock) {
            val next = transform(_config.value)
            save(next)
            _config.value = next
        }
    }

    private fun loadFromPrefs(): RecordingConfig = RecordingConfig(
        resolution = enumOrDefault(prefs.getString(KEY_RES, null), ResolutionPreset.P1080),
        fps = enumOrDefault(prefs.getString(KEY_FPS, null), FpsPreset.F60),
        videoCodec = enumOrDefault(prefs.getString(KEY_CODEC, null), VideoCodec.H264),
        videoBitrateMbps = prefs.getInt(KEY_BITRATE, 20).coerceIn(0, 100),
        audioBitrateKbps = prefs.getInt(KEY_ABITRATE, 128).let { kbps ->
            if (kbps in AUDIO_BITRATES) kbps else 128
        },
        audioSource = enumOrDefault(prefs.getString(KEY_ASOURCE, null), AudioSource.PLAYBACK),
        outputFormat = enumOrDefault(prefs.getString(KEY_FORMAT, null), OutputFormat.MKV_CONVERT_MP4),
        processPriority = enumOrDefault(
            prefs.getString(KEY_PRIORITY, null),
            ProcessPriority.VERY_HIGH,
        ),
        adbAutoConnect = prefs.getBoolean(KEY_ADB_AUTO_CONNECT, true),
    )

    private fun save(config: RecordingConfig) {
        prefs.edit()
            .putString(KEY_RES, config.resolution.name)
            .putString(KEY_FPS, config.fps.name)
            .putString(KEY_CODEC, config.videoCodec.name)
            .putInt(KEY_BITRATE, config.videoBitrateMbps)
            .putInt(KEY_ABITRATE, config.audioBitrateKbps)
            .putString(KEY_ASOURCE, config.audioSource.name)
            .putString(KEY_FORMAT, config.outputFormat.name)
            .putString(KEY_PRIORITY, config.processPriority.name)
            .putBoolean(KEY_ADB_AUTO_CONNECT, config.adbAutoConnect)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T {
        if (name == null) return default
        return runCatching { enumValueOf<T>(name) }.getOrDefault(default)
    }

    companion object {
        private const val PREFS_NAME = "screenrec_config"
        private const val KEY_RES = "resolution"
        private const val KEY_FPS = "fps"
        private const val KEY_CODEC = "codec"
        private const val KEY_BITRATE = "bitrate_mbps"
        private const val KEY_ABITRATE = "audio_bitrate_kbps"
        private const val KEY_ASOURCE = "audio_source"
        private const val KEY_FORMAT = "output_format"
        private const val KEY_PRIORITY = "process_priority"
        private const val KEY_ADB_AUTO_CONNECT = "adb_auto_connect"

        val AUDIO_BITRATES = listOf(128, 256, 320)
    }
}

fun computeMaxSize(context: Context, resolution: ResolutionPreset): Int {
    return try {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val shortSide = minOf(metrics.widthPixels, metrics.heightPixels)
        val longSide = maxOf(metrics.widthPixels, metrics.heightPixels)
        if (shortSide <= 0 || longSide <= 0) {
            fallbackMaxSize(resolution)
        } else {
            maxOf(320, (longSide.toDouble() * resolution.targetShortSide / shortSide).roundToInt())
        }
    } catch (_: Exception) {
        fallbackMaxSize(resolution)
    }
}

private fun fallbackMaxSize(resolution: ResolutionPreset): Int = when (resolution) {
    ResolutionPreset.P720 -> 1600
    ResolutionPreset.P1080 -> 2400
    ResolutionPreset.P1440 -> 3200
    ResolutionPreset.P2160 -> 4800
}
