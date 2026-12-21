# ScreenRec App

Aplicación Android independiente para grabar pantalla usando **scrcpy** como motor, sin depender de Termux.

## Objetivo

- Kotlin + Jetpack Compose.
- Tile de Configuración rápida + pantalla de ajustes moderna.
- scrcpy embebido en el APK (cliente + `scrcpy-server` + adb mínimo), ejecutado y supervisado por un Foreground Service.
- Mismas funciones que `screenrec-termux`: resolución, FPS, códec, bitrate de video/audio, fuente de audio y prioridad/estabilidad.
- Grabación configurable:
  - **MKV + conversión final a MP4** (modo seguro por defecto).
  - **MP4 directo** (opción rápida).
- Guardado en `/sdcard/DCIM/ScreenRecorder` y registro en MediaStore.
- Requisito: ADB por TCP activo en el dispositivo (127.0.0.1:5555 o puerto detectado).

## Estado

Proyecto nuevo en fase inicial de diseño/scaffolding. El proyecto anterior (`screenrec-termux`) se mantiene intacto como implementación basada en Termux.
