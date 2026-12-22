# ScreenRec App

Aplicación Android independiente para grabar pantalla usando **scrcpy** como motor, con **Kotlin + Jetpack Compose**.

## Arquitectura

El repositorio está dividido en dos módulos:

- **`:backend`** (`com.josefo.screenrec.backend`): motor y lógica de grabación.
  - `recorder/RecordingService.kt`: Foreground Service (`FOREGROUND_SERVICE_SPECIAL_USE`), notificación con acción **Detener**, wake locks (CPU + Wi-Fi), ciclo de vida de scrcpy, finalización y publicación.
  - `scrcpy/ScrcpyEngine.kt`: entorno aislado, parada limpia con `SIGINT` y ciclo de vida del proceso.
  - `scrcpy/ScrcpyCommandBuilder.kt`: construcción de los argumentos de scrcpy.
  - `priority/ProcessPriorityManager.kt`: aplica la prioridad (nice) al proceso de la app y a los procesos hijos (`scrcpy` y `ffmpeg`).
  - `adb/AdbClient.kt`: detecta el puerto ADB TCP (`service.adb.tcp.port`, por defecto `5555`), levanta un **servidor adb propio en el puerto 5038** (`ANDROID_ADB_SERVER_PORT`) y reintenta hasta que el dispositivo esté autorizado.
  - `media/MkvRemuxer.kt`: conversión MKV → MP4 con FFmpeg embebido (copia video, recodifica audio a AAC).
  - `media/OutputFinalizer.kt`: estrategias de finalización/publicación por formato de salida (`OutputFinalizer`, implementaciones y `OutputFinalizerFactory`).
  - `media/MediaStorePublisher.kt`: publica el resultado en `DCIM/ScreenRecorder` vía MediaStore.
  - `config/RecordingPreferences.kt`, `config/RecordingStateStore.kt`, `model/RecordingConfig.kt`, `model/RecordingState.kt`: repositorios de configuración/estado y modelos.
  - `tools/BundledTools.kt`: resolución de binarios embebidos, extracción de `scrcpy-server`, entorno (`HOME`, `TMPDIR`, `LD_LIBRARY_PATH`, puerto adb).
- **`:frontend`** (`com.josefo.screenrec`): interfaz y componentes Android.
  - `ui/SettingsScreen.kt`, `ui/SettingsViewModel.kt`, tema Material 3 con color dinámico.
  - `tile/ScreenTileService.kt`: tile de Configuración rápida (iniciar/detener, estado activo, subtítulo con resolución/FPS/códec).
  - `tile/StateReceiver.kt`: actualiza el tile cuando cambia el estado.
  - `MainActivity`, `CollapseActivity`, `ScreenRecApplication`.

### Patrones de diseño usados

- **Facade + Singleton**: `ScreenRecorder` expone una API única para UI, tile y servicio (`start`, `stop`, `toggle`, `config`, `state`).
- **State**: `RecordingState` sellado (`Idle`, `Starting`, `Recording`, `Stopping`, `Error`) modela los estados válidos y el tile/UI reaccionan a ellos.
- **Observer**: `StateFlow` para configuración/estado + `StateReceiver` que actualiza el tile con `TileService.requestListeningState`.
- **Strategy + Factory**: `OutputFinalizer` con una estrategia por formato (`Mp4DirectFinalizer`, `MkvToMp4Finalizer`, `MkvOnlyFinalizer`) y `OutputFinalizerFactory` para seleccionarla.
- **Builder**: `ScrcpyCommandBuilder` arma la línea de comandos de scrcpy según la configuración.
- **Repository**: `RecordingPreferences` y `RecordingStateStore` encapsulan el acceso a `SharedPreferences`.
- **Service/Controller**: `RecordingService` orquesta el pipeline de grabación en primer plano.

## Funciones

- Resolución: **720p / 1080p / 1440p / 4K** (limitada por el lado menor de la pantalla).
- FPS: **30 / 60 / 90 / 120**.
- Códec: **H.264 / H.265 (HEVC)**.
- Bitrate de video configurable (0 = automático, hasta 100 Mbps).
- Audio: **interno (playback, con `--audio-dup`) / micrófono / interno + micrófono (`voice-performance`) / sin audio**.
- Bitrate de audio: **128 / 256 / 320 kbps**.
- Formato de salida:
  - **MKV → MP4 (seguro, por defecto)**: graba en MKV y al detener convierte a MP4.
  - **MP4 directo**: graba directamente en MP4 (`--audio-codec=aac`).
  - **MKV sin convertir**: conserva el MKV original.
- **Prioridad del proceso**: Muy alta (`-10`), Alta (`-5`), Normal (`0`), Baja (`5`) o Muy baja (`10`). Se aplica con `renice` absoluto al proceso de la app y a `scrcpy`/`ffmpeg`; si el sistema no permite subirla, continúa con la heredada.
- **Wake locks**: mantiene `PARTIAL_WAKE_LOCK` (CPU) y `WifiLock` (`WIFI_MODE_FULL_HIGH_PERF`) durante inicio, grabación, conversión y publicación.
- Guardado en `/sdcard/DCIM/ScreenRecorder` con registro en MediaStore (`video/mp4` o `video/x-matroska`).
- Tile de Configuración rápida con estado visible (**Iniciando… / Grabando pantalla / Deteniendo… / Error**) y notificación persistente con acción **Detener**.
- **Conexión ADB automática configurable** (activada por defecto):
  - Al reiniciar el teléfono, un `BootReceiver` intenta únicamente conectar ADB (nunca inicia una grabación) si la opción está activada y la app ya tiene una clave ADB autorizada.
  - Antes de grabar se comprueba rápido si el puerto ADB TCP responde; si no está activo, falla al instante con una notificación **«No se pudo grabar»** y el tile muestra **Error**, sin quedarse en «Iniciando…».
  - Si la opción está desactivada, la app no intenta conectar ADB automáticamente: hay que pulsar **Probar conexión ADB** antes de grabar; si no hay conexión, la grabación falla con el mismo aviso.
- **Reconexión tras reinicio con depuración inalámbrica desactivada** (Android 13+ y permiso especial):
  - Si la app tiene el permiso especial `WRITE_SECURE_SETTINGS`, escribe `adb_wifi_enabled=1`, `adb_enabled=1` y `adb_allowed_connection_time=0` en `Settings.Global`, descubre el puerto TLS local de depuración inalámbrica vía mDNS/NSD (`_adb-tls-connect._tcp`) y conecta con el adb embebido (mecanismo equivalente al autoarranque sin root de Shizuku).
  - El permiso se concede una sola vez (no aparece en diálogos normales):
    ```bash
    adb shell pm grant com.josefo.screenrec android.permission.WRITE_SECURE_SETTINGS
    ```
    También se puede conceder desde Shizuku pulsando **Conceder con Shizuku** en la tarjeta **Conexión ADB**: la app solicita autorización a Shizuku y ejecuta `pm grant` con identidad shell. La tarjeta muestra si el permiso está concedido.
  - Requiere que la clave adb de la app ya haya sido autorizada una vez y que la depuración inalámbrica esté disponible en el sistema.
  - La clave adb de la app se identifica como `screenrecorder@localhost` en la lista de **Dispositivos vinculados** de la depuración inalámbrica (las autorizaciones nuevas; una entrada antigua guardada como `u0_aNNN@localhost` conserva el nombre con el que se autorizó).
- El temporizador de la UI empieza en `00:00:00` en cuanto scrcpy abre el archivo de grabación (no cuando se lanza el proceso).

## Requisitos en el dispositivo

- Android 9+ (API 29+, compilado con SDK 36).
- **ADB por TCP activo** en el dispositivo (`127.0.0.1:5555` o el puerto de `service.adb.tcp.port`). En HyperOS/MIUI suele requerir activar *Depuración inalámbrica* / *Depuración USB (configuración de seguridad)* según el equipo.

> **Sobre los puertos:** `5555` es el puerto de **adbd** en el dispositivo (por eso la app muestra el serial `127.0.0.1:5555`). El puerto `5038` es el **servidor adb interno de la app** (`ANDROID_ADB_SERVER_PORT`), es decir, el canal local entre el cliente adb embebido y scrcpy; no es el puerto de depuración del teléfono.
- La primera vez que la app inicia una grabación (o se prueba la conexión ADB), su propio servidor adb genera una clave nueva y Android muestra el diálogo **«¿Permitir depuración por USB?»**. Pulsa **Aceptar** (la casilla *Permitir siempre desde esta computadora* ya viene marcada). La clave queda guardada en la app (`files/.android/adbkey`) y no vuelve a pedirse.
- Tras un reinicio, el ADB TCP del dispositivo puede quedar desactivado (según el fabricante). La app puede intentar reconectarlo automáticamente si activas **Conectar ADB automáticamente** en la tarjeta **Conexión ADB**; con el permiso especial `WRITE_SECURE_SETTINGS` también puede reactivar la depuración inalámbrica y reconectar por TLS.

Todo el motor de grabación va incluido en el APK: el cliente scrcpy, `scrcpy-server`, adb con sus librerías, además de un FFmpeg mínimo para la conversión. La app no necesita aplicaciones externas ni servidores adicionales.

## Compilar

Requisitos: JDK 17, Android SDK (`compileSdk 36`).

```bash
./gradlew :frontend:assembleDebug
./gradlew :frontend:assembleRelease
```

- APK de depuración: `frontend/build/outputs/apk/debug/frontend-debug.apk`.
- APK de release firmado: `frontend/build/outputs/apk/release/frontend-release.apk`.

Para firmar el release, crea `keystore.properties` en la raíz (está en `.gitignore`, no se sube al repo):

```properties
storeFile=C:/ruta/a/tu-keystore.jks
storePassword=...
keyAlias=...
keyPassword=...
```

`frontend/build.gradle.kts` lee ese archivo y configura `signingConfigs.release` automáticamente.

En equipos MIUI/HyperOS la instalación por `adb install` desde PC puede fallar con `INSTALL_FAILED_USER_RESTRICTED`; en ese caso instala el APK usando un adb local en el dispositivo o habilita la opción correspondiente del sistema.

Versiones principales: AGP `8.13.1`, Kotlin `2.2.20`, Compose BOM `2025.10.01`, Gradle `8.14.3`.

## Binarios nativos

Los binarios embebidos viven en `backend/src/main/jniLibs/arm64-v8a/`:

- `libscrcpy_exec.so`: scrcpy `v5.0.1` + SDL3 estático headless.
- `libffmpeg_exec.so`: FFmpeg mínimo (demuxer matroska, muxer mp4, decodificadores AAC/Opus/FLAC/H.264/HEVC, codificador AAC nativo).
- `libadb_exec.so` + librerías privadas: adb 37.0.1 empaquetado con `patchelf` junto a su cierre de librerías compartidas.
- `backend/src/main/assets/scrcpy-server`: `scrcpy-server-v5.0.1`.

Los scripts de compilación/empaquetado y las notas de entorno están en [`native/`](native/README.md).

## Notas de implementación

- Al detener, la app envía `SIGINT` a scrcpy para que finalice correctamente el contenedor (cues/duración) antes de convertir y publicar.
- En el modo MKV, scrcpy usa su códec de audio por defecto (Opus). La conversión MKV → MP4 copia el video sin recodificar y recodifica el audio a AAC con el bitrate elegido: el muxer MKV de scrcpy redondea timestamps a milisegundos y el stream-copy de AAC (frames de ~21,33 ms) a MP4 se pierde; Opus/AAC decodificados y reencodificados evitan ese problema.
- En MP4 directo se graba con AAC directamente.
- La prioridad usa nice absoluto (leyendo el nice actual de `/proc` y aplicando el delta con `renice`); se captura el nice previo de la app y se restaura al terminar la grabación.
- El estado de la grabación se guarda en `SharedPreferences`; si la app muere durante una grabación, al volver muestra un aviso de interrupción.

## Versión para Termux

También existe la versión anterior basada en Termux, mantenida como proyecto aparte: <https://github.com/jose-alejandro-loaiza-lopez/screenrec-termux>
