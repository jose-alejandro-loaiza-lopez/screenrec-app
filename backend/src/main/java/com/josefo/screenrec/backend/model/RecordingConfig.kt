package com.josefo.screenrec.backend.model

enum class ResolutionPreset(val label: String, val targetShortSide: Int) {
    P720("720p", 720),
    P1080("1080p", 1080),
    P1440("1440p", 1440),
    P2160("4K", 2160),
}

enum class FpsPreset(val value: Int) {
    F30(30),
    F60(60),
    F90(90),
    F120(120),
}

enum class VideoCodec(val label: String, val scrcpyValue: String) {
    H264("H.264", "h264"),
    H265("H.265 / HEVC", "h265"),
}

enum class AudioSource(val label: String, val scrcpyValue: String) {
    PLAYBACK("Audio interno", "playback"),
    MIC("Micrófono", "mic"),
    BOTH("Interno + micrófono", "voice-performance"),
    NONE("Sin audio", "none"),
}

enum class ProcessPriority(val label: String, val niceValue: Int) {
    VERY_HIGH("Muy alta", -10),
    HIGH("Alta", -5),
    NORMAL("Normal", 0),
    LOW("Baja", 5),
    VERY_LOW("Muy baja", 10),
}

enum class OutputFormat(
    val label: String,
    val extension: String,
    val convertToMp4: Boolean,
    val description: String,
) {
    MP4_DIRECT(
        label = "MP4 directo",
        extension = "mp4",
        convertToMp4 = false,
        description = "Se graba directamente en MP4. Más rápido, pero si algo falla el archivo puede quedar dañado.",
    ),
    MKV_CONVERT_MP4(
        label = "MKV → MP4 (seguro)",
        extension = "mkv",
        convertToMp4 = true,
        description = "Graba en MKV (más resistente a fallos) y al detenerlo lo convierte a MP4.",
    ),
    MKV_ONLY(
        label = "MKV sin convertir",
        extension = "mkv",
        convertToMp4 = false,
        description = "Conserva el archivo MKV original sin conversión.",
    ),
}

data class RecordingConfig(
    val resolution: ResolutionPreset = ResolutionPreset.P1080,
    val fps: FpsPreset = FpsPreset.F60,
    val videoCodec: VideoCodec = VideoCodec.H264,
    val videoBitrateMbps: Int = 20,
    val audioBitrateKbps: Int = 128,
    val audioSource: AudioSource = AudioSource.PLAYBACK,
    val outputFormat: OutputFormat = OutputFormat.MKV_CONVERT_MP4,
    val processPriority: ProcessPriority = ProcessPriority.VERY_HIGH,
    val adbAutoConnect: Boolean = true,
) {
    fun summary(): String =
        "${resolution.label} • ${fps.value}fps • ${videoCodec.label} • ${outputFormat.label}"
}
