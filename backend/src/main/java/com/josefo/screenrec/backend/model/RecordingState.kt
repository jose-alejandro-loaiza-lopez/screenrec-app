package com.josefo.screenrec.backend.model

sealed interface RecordingState {
    val isActive: Boolean
        get() = this is Starting || this is Recording || this is Stopping

    val isRecording: Boolean
        get() = this is Recording

    data object Idle : RecordingState

    data class Starting(
        val startedAtMillis: Long = System.currentTimeMillis(),
    ) : RecordingState

    data class Recording(
        val startedAtMillis: Long,
        val outputPath: String,
    ) : RecordingState

    data class Stopping(
        val startedAtMillis: Long,
        val outputPath: String,
    ) : RecordingState

    data class Error(
        val message: String,
        val outputPath: String? = null,
    ) : RecordingState
}
