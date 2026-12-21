package com.josefo.screenrec.backend.recorder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.josefo.screenrec.backend.R
import com.josefo.screenrec.backend.ScreenRecorder
import com.josefo.screenrec.backend.media.MediaStorePublisher
import com.josefo.screenrec.backend.media.MkvRemuxer
import com.josefo.screenrec.backend.model.OutputFormat
import com.josefo.screenrec.backend.model.RecordingConfig
import com.josefo.screenrec.backend.model.RecordingState
import com.josefo.screenrec.backend.scrcpy.ScrcpyEngine
import com.josefo.screenrec.backend.tools.BundledTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

class RecordingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var screenRecorder: ScreenRecorder
    private lateinit var publisher: MediaStorePublisher
    private lateinit var remuxer: MkvRemuxer

    @Volatile
    private var recordJob: Job? = null

    @Volatile
    private var activeSession: ScrcpyEngine.Session? = null

    @Volatile
    private var stopRequested = false

    @Volatile
    private var recordingStarted = false

    private val logLock = Any()
    private val logLines = ArrayDeque<String>()
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        screenRecorder = ScreenRecorder.getInstance(this)
        publisher = MediaStorePublisher(this)
        remuxer = MkvRemuxer(this)
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStart()
            ACTION_STOP -> handleStop()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun handleStart() {
        if (recordJob?.isActive == true) return
        val current = screenRecorder.state.value
        if (current.isActive) return

        stopRequested = false
        recordingStarted = false
        synchronized(logLock) { logLines.clear() }

        val starting = RecordingState.Starting(System.currentTimeMillis())
        screenRecorder.updateState(starting)
        try {
            startForegroundCompat(buildNotification(starting))
        } catch (t: Throwable) {
            Log.e(TAG, "No se pudo iniciar el servicio en primer plano", t)
            screenRecorder.updateState(
                RecordingState.Error(t.message ?: "Android bloqueó el inicio en segundo plano"),
            )
            stopSelf()
            return
        }
        acquireWakeLock()
        recordJob = serviceScope.launch { runRecording() }
    }

    private fun handleStop() {
        stopRequested = true
        val state = screenRecorder.state.value
        when (state) {
            is RecordingState.Recording -> {
                screenRecorder.updateState(RecordingState.Stopping(state.startedAtMillis, state.outputPath))
                updateNotification()
            }
            is RecordingState.Starting -> {
                screenRecorder.updateState(RecordingState.Stopping(state.startedAtMillis, ""))
                updateNotification()
            }
            else -> Unit
        }
        val session = activeSession
        if (session != null) {
            screenRecorder.engine.stop(session)
            serviceScope.launch {
                delay(5_000L)
                if (session.process.isAlive) {
                    screenRecorder.engine.forceStop(session)
                }
            }
        } else if (recordJob?.isActive != true) {
            screenRecorder.updateState(RecordingState.Idle)
            releaseWakeLock()
            stopForegroundCompat()
            stopSelf()
        }
    }

    private suspend fun runRecording() {
        var stagingFile: File? = null
        var readerJob: Job? = null
        try {
            val config = screenRecorder.config.value
            val serial = screenRecorder.adbClient.ensureConnected().getOrThrow()
            if (stopRequested) {
                screenRecorder.updateState(RecordingState.Idle)
                return
            }

            val extension = config.outputFormat.extension
            val fileName = "scrcpy-${ScrcpyEngine.timestamp()}.$extension"
            val file = File(BundledTools.stagingDir(this), fileName)
            if (file.exists()) file.delete()
            stagingFile = file

            val session = screenRecorder.engine.start(config, serial, file)
            activeSession = session
            readerJob = serviceScope.launch { readSessionOutput(session) }

            val started = waitForRecordingStart(session, 8_000L)
            if (stopRequested) {
                screenRecorder.engine.stop(session)
            }
            if (!started && !session.process.isAlive) {
                readerJob.join()
                val detail = logTail().ifBlank { "scrcpy terminó antes de iniciar la grabación" }
                screenRecorder.updateState(RecordingState.Error(detail))
                return
            }

            // Start the visible timer when recording really starts (00:00:00),
            // not when the process was spawned.
            val startedAt = System.currentTimeMillis()
            screenRecorder.updateState(RecordingState.Recording(startedAt, file.name))
            updateNotification()

            val exitCode = session.process.waitFor()
            readerJob.join()
            val requested = stopRequested
            if (requested) {
                screenRecorder.updateState(RecordingState.Stopping(startedAt, file.name))
                updateNotification()
                val outcome = finalizeAndPublish(file, config)
                outcome.onSuccess { path ->
                    screenRecorder.setLastSavedPath(path)
                    screenRecorder.updateState(RecordingState.Idle)
                }.onFailure { error ->
                    screenRecorder.updateState(
                        RecordingState.Error(error.message ?: "No se pudo guardar la grabación"),
                    )
                }
            } else {
                val detail = logTail().ifBlank { "scrcpy terminó con código $exitCode" }
                val partial = if (file.isFile && file.length() > 0L) {
                    runCatching { finalizeAndPublish(file, config).getOrThrow() }.getOrNull()
                } else {
                    null
                }
                val message = buildString {
                    append("La grabación se detuvo inesperadamente: ")
                    append(detail)
                    if (partial != null) append("\nArchivo parcial: $partial")
                }
                screenRecorder.updateState(RecordingState.Error(message, partial))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e(TAG, "Error en grabación", t)
            screenRecorder.updateState(RecordingState.Error(t.message ?: "Error al grabar"))
        } finally {
            activeSession = null
            runCatching { readerJob?.cancel() }
            releaseWakeLock()
            stopForegroundCompat()
            recordJob = null
            stopSelf()
        }
    }

    private suspend fun waitForRecordingStart(session: ScrcpyEngine.Session, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (recordingStarted) return true
            if (stopRequested) return recordingStarted
            if (!session.process.isAlive) return recordingStarted
            // scrcpy creates the output file as soon as its recorder starts.
            // Do not wait for the first bytes: on static screens the muxer
            // buffer can delay them for several seconds even though recording
            // is already running. Also, client logs may be block-buffered when
            // stdout is a pipe.
            if (session.outputFile.isFile) return true
            delay(50L)
        }
        return recordingStarted || session.process.isAlive
    }

    private suspend fun readSessionOutput(session: ScrcpyEngine.Session) {
        try {
            session.process.inputStream.bufferedReader().use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    synchronized(logLock) {
                        if (logLines.size >= 80) logLines.removeFirst()
                        logLines.addLast(line)
                    }
                    if (line.contains("Recording started", ignoreCase = true)) {
                        recordingStarted = true
                    }
                    Log.d(TAG, line)
                    runCatching { session.logFile.appendText("$line\n") }
                    line = reader.readLine()
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun logTail(lines: Int = 6): String = synchronized(logLock) {
        logLines.takeLast(lines).joinToString("\n")
    }

    private suspend fun finalizeAndPublish(file: File, config: RecordingConfig): Result<String> {
        return try {
            if (!file.isFile) {
                return Result.failure(IllegalStateException("No se encontró el archivo grabado"))
            }
            var outputFile = file
            var displayName = file.name
            var mimeType = if (config.outputFormat == OutputFormat.MP4_DIRECT) {
                "video/mp4"
            } else {
                "video/x-matroska"
            }

            if (config.outputFormat.convertToMp4) {
                val tmpMp4 = File(file.parentFile, "${file.nameWithoutExtension}.tmp.mp4")
                val converted = remuxer.remuxToMp4(
                    file,
                    tmpMp4,
                    config.videoCodec,
                    config.audioBitrateKbps,
                )
                if (converted.isFailure) {
                    val fallback = publisher.publish(file, file.name, "video/x-matroska")
                    val published = fallback.getOrThrow()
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
                outputFile = finalMp4
                displayName = finalMp4.name
                mimeType = "video/mp4"
            }

            val published = publisher.publish(outputFile, displayName, mimeType).getOrThrow()
            runCatching { outputFile.delete() }
            if (outputFile != file) runCatching { file.delete() }
            Result.success(published.displayPath)
        } catch (t: Throwable) {
            Result.failure(IllegalStateException(t.message ?: "No se pudo guardar la grabación", t))
        }
    }

    private fun buildNotification(state: RecordingState): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RecordingService::class.java).setAction(ACTION_STOP),
            flags,
        )
        val contentIntent = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, flags)
        }
        val config = screenRecorder.config.value
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_rec_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(R.drawable.ic_rec_stop, "Detener", stopIntent)
        if (contentIntent != null) builder.setContentIntent(contentIntent)

        when (state) {
            is RecordingState.Starting -> {
                builder.setContentTitle("Iniciando grabación")
                    .setContentText("Conectando con ADB…")
                    .setUsesChronometer(false)
            }
            is RecordingState.Recording -> {
                builder.setContentTitle("Grabando pantalla")
                    .setContentText(config.summary())
                    .setUsesChronometer(true)
                    .setWhen(state.startedAtMillis)
                    .setShowWhen(true)
            }
            is RecordingState.Stopping -> {
                builder.setContentTitle("Deteniendo grabación")
                    .setContentText("Guardando archivo…")
                    .setUsesChronometer(false)
            }
            is RecordingState.Error -> {
                builder.setContentTitle("Error de grabación")
                    .setContentText(state.message.take(120))
                    .setUsesChronometer(false)
            }
            RecordingState.Idle -> {
                builder.setContentTitle("Grabación detenida")
                    .setUsesChronometer(false)
            }
        }
        return builder.build()
    }

    private fun updateNotification() {
        runCatching {
            getSystemService(NotificationManager::class.java)
                ?.notify(NOTIF_ID, buildNotification(screenRecorder.state.value))
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Grabación de pantalla",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Notificación mientras se graba la pantalla"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun acquireWakeLock() {
        releaseWakeLock()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScreenRec:recording").apply {
            setReferenceCounted(false)
            acquire(10 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { lock ->
            runCatching { if (lock.isHeld) lock.release() }
        }
        wakeLock = null
    }

    override fun onDestroy() {
        runCatching { activeSession?.let { screenRecorder.engine.forceStop(it) } }
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ScreenRecService"
        private const val CHANNEL_ID = "screenrec_recording"
        private const val NOTIF_ID = 4101
        const val ACTION_START = "com.josefo.screenrec.action.START"
        const val ACTION_STOP = "com.josefo.screenrec.action.STOP"

        fun start(context: Context) {
            val intent = Intent(context, RecordingService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, RecordingService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
