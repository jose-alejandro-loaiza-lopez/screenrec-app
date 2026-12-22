package com.josefo.screenrec.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.josefo.screenrec.backend.config.RecordingPreferences
import com.josefo.screenrec.backend.model.AudioSource
import com.josefo.screenrec.backend.model.FpsPreset
import com.josefo.screenrec.backend.model.OutputFormat
import com.josefo.screenrec.backend.model.ProcessPriority
import com.josefo.screenrec.backend.model.RecordingConfig
import com.josefo.screenrec.backend.model.RecordingState
import com.josefo.screenrec.backend.model.ResolutionPreset
import com.josefo.screenrec.backend.model.VideoCodec
import com.josefo.screenrec.backend.tools.BundledTools
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(viewModel: SettingsViewModel = viewModel()) {
    val config by viewModel.config.collectAsStateWithLifecycle()
    val state by viewModel.recordingState.collectAsStateWithLifecycle()
    val lastSavedPath by viewModel.lastSavedPath.collectAsStateWithLifecycle()
    val adbStatus by viewModel.adbStatus.collectAsStateWithLifecycle()
    val shizukuGrantState by viewModel.shizukuGrantState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding(),
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = innerPadding.calculateTopPadding() + 12.dp,
                bottom = innerPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { Header() }
            item {
                StatusCard(
                    state = state,
                    config = config,
                    lastSavedPath = lastSavedPath,
                    onStart = viewModel::startRecording,
                    onStop = viewModel::stopRecording,
                )
            }
            item {
                SectionCard(
                    title = "Formato de grabación",
                    subtitle = "MKV es más resistente si algo falla; MP4 directo evita la conversión final.",
                ) {
                    ChoiceChips(
                        options = OutputFormat.entries,
                        selected = config.outputFormat,
                        label = { it.label },
                        onSelect = { value -> viewModel.updateConfig { it.copy(outputFormat = value) } },
                    )
                    Text(
                        text = config.outputFormat.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                SectionCard(title = "Video", subtitle = "Resolución, fluidez y códec") {
                    Label("Resolución")
                    ChoiceChips(
                        options = ResolutionPreset.entries,
                        selected = config.resolution,
                        label = { it.label },
                        onSelect = { value -> viewModel.updateConfig { it.copy(resolution = value) } },
                    )
                    Spacer(Modifier.height(4.dp))
                    Label("FPS")
                    ChoiceChips(
                        options = FpsPreset.entries,
                        selected = config.fps,
                        label = { "${it.value} fps" },
                        onSelect = { value -> viewModel.updateConfig { it.copy(fps = value) } },
                    )
                    Spacer(Modifier.height(4.dp))
                    Label("Códec")
                    ChoiceChips(
                        options = VideoCodec.entries,
                        selected = config.videoCodec,
                        label = { it.label },
                        onSelect = { value -> viewModel.updateConfig { it.copy(videoCodec = value) } },
                    )
                }
            }
            item { BitrateCard(config, viewModel) }
            item {
                SectionCard(
                    title = "Prioridad del proceso",
                    subtitle = "Prioridad de CPU (nice) para scrcpy, FFmpeg y la app durante la grabación.",
                ) {
                    ChoiceChips(
                        options = ProcessPriority.entries,
                        selected = config.processPriority,
                        label = { "${it.label} (${it.niceValue})" },
                        onSelect = { value -> viewModel.updateConfig { it.copy(processPriority = value) } },
                    )
                    Text(
                        text = "Muy alta = nice -10 (recomendado, intenta dar más CPU); muy baja = nice 10. " +
                            "Si el sistema no permite subir la prioridad, la grabación continúa con la prioridad heredada.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                SectionCard(title = "Audio", subtitle = "Fuente y calidad del sonido") {
                    Label("Fuente")
                    ChoiceChips(
                        options = AudioSource.entries,
                        selected = config.audioSource,
                        label = { it.label },
                        onSelect = { value -> viewModel.updateConfig { it.copy(audioSource = value) } },
                    )
                    if (config.audioSource != AudioSource.NONE) {
                        Spacer(Modifier.height(4.dp))
                        Label("Bitrate de audio")
                        ChoiceChips(
                            options = RecordingPreferences.AUDIO_BITRATES,
                            selected = config.audioBitrateKbps,
                            label = { "$it kbps" },
                            onSelect = { value -> viewModel.updateConfig { it.copy(audioBitrateKbps = value) } },
                        )
                    }
                }
            }
            item {
                AdbCard(
                    adbStatus = adbStatus,
                    shizukuGrantState = shizukuGrantState,
                    autoConnect = config.adbAutoConnect,
                    onAutoConnectChange = { enabled ->
                        viewModel.updateConfig { it.copy(adbAutoConnect = enabled) }
                    },
                    onGrantWithShizuku = viewModel::grantSpecialPermissionWithShizuku,
                    onCheckAdb = viewModel::checkAdb,
                )
            }
            item {
                Text(
                    text = "El APK incluye scrcpy, scrcpy-server, adb y FFmpeg embebidos para grabar y convertir sin aplicaciones externas.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun Header() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Grabar pantalla",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "scrcpy embebido • grabación local",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Surface(
            modifier = Modifier.size(48.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Videocam,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
private fun StatusCard(
    state: RecordingState,
    config: RecordingConfig,
    lastSavedPath: String?,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val active = state.isActive
    val busy = state is RecordingState.Starting || state is RecordingState.Stopping
    val container = when (state) {
        is RecordingState.Recording -> MaterialTheme.colorScheme.errorContainer
        is RecordingState.Starting, is RecordingState.Stopping -> MaterialTheme.colorScheme.secondaryContainer
        is RecordingState.Error -> MaterialTheme.colorScheme.errorContainer
        RecordingState.Idle -> MaterialTheme.colorScheme.surfaceVariant
    }
    val onContainer = when (state) {
        is RecordingState.Recording -> MaterialTheme.colorScheme.onErrorContainer
        is RecordingState.Starting, is RecordingState.Stopping -> MaterialTheme.colorScheme.onSecondaryContainer
        is RecordingState.Error -> MaterialTheme.colorScheme.onErrorContainer
        RecordingState.Idle -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val title = when (state) {
        RecordingState.Idle -> "Listo para grabar"
        is RecordingState.Starting -> "Iniciando grabación…"
        is RecordingState.Recording -> "Grabando pantalla"
        is RecordingState.Stopping -> "Deteniendo…"
        is RecordingState.Error -> "No se pudo grabar"
    }
    val subtitle = when (state) {
        RecordingState.Idle -> config.summary()
        is RecordingState.Starting -> "Conectando con ADB y scrcpy (acepta el aviso de depuración USB si aparece)"
        is RecordingState.Recording -> state.outputPath.ifBlank { config.summary() }
        is RecordingState.Stopping -> if (state.outputPath.isBlank()) {
            "Cancelando…"
        } else {
            "Convirtiendo y guardando archivo"
        }
        is RecordingState.Error -> "Revisa la conexión ADB"
    }
    val icon = when (state) {
        is RecordingState.Error -> Icons.Rounded.ErrorOutline
        is RecordingState.Recording -> Icons.Rounded.Videocam
        else -> Icons.Rounded.CheckCircle
    }

    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = onContainer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = onContainer)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val startedAt = when (state) {
                is RecordingState.Recording -> state.startedAtMillis
                is RecordingState.Stopping -> state.startedAtMillis.takeIf { it > 0L }
                else -> null
            }
            if (startedAt != null) {
                Text(
                    text = formatDuration(rememberElapsed(startedAt)),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
            }

            if (state is RecordingState.Error) {
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = if (active) onStop else onStart,
                enabled = !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (active) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    contentColor = if (active) Color.White else MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(if (state is RecordingState.Stopping) "Deteniendo…" else "Iniciando…")
                } else {
                    Icon(if (active) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (active) "Detener" else "Iniciar grabación")
                }
            }

            if (!lastSavedPath.isNullOrBlank() && state !is RecordingState.Error) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = lastSavedPath,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun BitrateCard(config: RecordingConfig, viewModel: SettingsViewModel) {
    var sliderValue by remember(config.videoBitrateMbps) {
        mutableFloatStateOf(config.videoBitrateMbps.toFloat())
    }
    SectionCard(
        title = "Bitrate de video",
        subtitle = if (sliderValue < 0.5f) {
            "0 Mbps = automático por scrcpy"
        } else {
            "${sliderValue.roundToInt()} Mbps"
        },
    ) {
        Slider(
            value = sliderValue,
            onValueChange = { sliderValue = it },
            onValueChangeFinished = {
                val value = sliderValue.roundToInt().coerceIn(0, 100)
                viewModel.updateConfig { it.copy(videoBitrateMbps = value) }
            },
            valueRange = 0f..100f,
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Auto", style = MaterialTheme.typography.labelSmall)
            Text("100 Mbps", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun AdbCard(
    adbStatus: AdbUiStatus,
    shizukuGrantState: ShizukuGrantState,
    autoConnect: Boolean,
    onAutoConnectChange: (Boolean) -> Unit,
    onGrantWithShizuku: () -> Unit,
    onCheckAdb: () -> Unit,
) {
    val context = LocalContext.current
    val secureSettingsGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.WRITE_SECURE_SETTINGS,
    ) == PackageManager.PERMISSION_GRANTED
    SectionCard(
        title = "Conexión ADB",
        subtitle = "La app usa su propio servidor adb interno en el puerto ${BundledTools.ADB_SERVER_PORT} " +
            "y se conecta al ADB TCP del dispositivo (127.0.0.1:5555 o el puerto de depuración inalámbrica).",
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (adbStatus is AdbUiStatus.Connected) Icons.Rounded.CheckCircle else Icons.Rounded.Usb,
                contentDescription = null,
                tint = if (adbStatus is AdbUiStatus.Error) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when (adbStatus) {
                        AdbUiStatus.Unknown -> "Sin comprobar"
                        AdbUiStatus.Checking -> "Comprobando…"
                        is AdbUiStatus.Connected -> "Dispositivo ADB: ${adbStatus.serial}"
                        is AdbUiStatus.Error -> "No disponible"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (adbStatus is AdbUiStatus.Error) {
                    Text(
                        text = adbStatus.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Conectar ADB automáticamente",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Al reiniciar el teléfono y antes de grabar intenta levantar el servidor adb interno y conectar al ADB TCP. " +
                        "Si está desactivado, debes pulsar «Probar conexión ADB» antes de grabar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = autoConnect,
                onCheckedChange = onAutoConnectChange,
            )
        }
        Text(
            text = if (secureSettingsGranted) {
                "Permiso especial WRITE_SECURE_SETTINGS: concedido. La app puede reactivar la " +
                    "depuración inalámbrica y reconectar ADB tras reiniciar aunque esté desactivada."
            } else {
                "Permiso especial WRITE_SECURE_SETTINGS: no concedido. Pulsa «Conceder con Shizuku» " +
                    "o ejecuta: adb shell pm grant ${context.packageName} " +
                    "android.permission.WRITE_SECURE_SETTINGS para reactivar la " +
                    "depuración inalámbrica y reconectar ADB tras reiniciar aunque esté desactivada."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (secureSettingsGranted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        if (!secureSettingsGranted) {
            Button(
                onClick = onGrantWithShizuku,
                enabled = shizukuGrantState !is ShizukuGrantState.Working,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            ) {
                if (shizukuGrantState is ShizukuGrantState.Working) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Concediendo con Shizuku…")
                } else {
                    Icon(Icons.Rounded.Security, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Conceder con Shizuku")
                }
            }
            if (shizukuGrantState is ShizukuGrantState.Error) {
                Text(
                    text = shizukuGrantState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        OutlinedButton(
            onClick = onCheckAdb,
            enabled = adbStatus !is AdbUiStatus.Checking,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
        ) {
            if (adbStatus is AdbUiStatus.Checking) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Comprobando…")
            } else {
                Icon(Icons.Rounded.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Probar conexión ADB")
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            content()
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceChips(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
            )
        }
    }
}

@Composable
private fun rememberElapsed(startedAtMillis: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAtMillis) {
        while (true) {
            now = System.currentTimeMillis()
            delay(500L)
        }
    }
    return (now - startedAtMillis).coerceAtLeast(0L)
}

private fun formatDuration(millis: Long): String {
    val totalSeconds = millis / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}
