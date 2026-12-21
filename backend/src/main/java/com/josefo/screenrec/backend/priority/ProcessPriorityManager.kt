package com.josefo.screenrec.backend.priority

import android.os.Process
import android.util.Log
import com.josefo.screenrec.backend.model.ProcessPriority
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Applies the configured Linux nice value to the recording pipeline.
 *
 * The heavy work happens in child processes (scrcpy and ffmpeg), so each child
 * is launched through a tiny shell wrapper that computes the absolute nice
 * value before `exec`. Note: Android toybox `renice -n` is an increment, so the
 * wrappers read the current nice from /proc and apply the required delta.
 * If the system denies raising the priority, the child keeps its inherited
 * priority and recording continues (same best-effort behaviour as before).
 */
object ProcessPriorityManager {
    private const val TAG = "ScreenRecPriority"

    /** Wraps a command, records its PID, applies absolute nice and `exec`s it. */
    fun commandWithPidFile(
        command: List<String>,
        priority: ProcessPriority,
        pidFile: File,
    ): List<String> {
        val script = "echo \$\$ > \"\$1\"; shift; " +
            niceSnippet(priority.niceValue) +
            "exec \"\$@\""
        return listOf(
            "/system/bin/sh",
            "-c",
            script,
            "screenrec",
            pidFile.absolutePath,
        ) + command
    }

    /** Wraps a command applying absolute nice to the child before `exec`. */
    fun prioritizedCommand(command: List<String>, priority: ProcessPriority): List<String> {
        val script = niceSnippet(priority.niceValue) + "exec \"\$@\""
        return listOf("/system/bin/sh", "-c", script, "screenrec-child") + command
    }

    fun currentProcessNice(): Int = readNice(Process.myPid().toString()) ?: 0

    /** Best-effort absolute nice change for the app process (service/UI threads). */
    fun applyToCurrentProcess(priority: ProcessPriority) {
        val before = currentProcessNice()
        setProcessNice(priority.niceValue, "Prioridad ${priority.label} (antes $before)")
    }

    /** Restores the app process nice value captured before a recording. */
    fun restoreCurrentProcessNice(previousNice: Int) {
        setProcessNice(previousNice, "Restaurando nice anterior")
    }

    private fun setProcessNice(targetNice: Int, label: String) {
        val pid = Process.myPid().toString()
        runCatching {
            val delta = targetNice - currentProcessNice()
            val process = ProcessBuilder(
                "/system/bin/renice",
                "-n",
                delta.toString(),
                "-p",
                pid,
            ).redirectErrorStream(true).start()
            val finished = process.waitFor(700, TimeUnit.MILLISECONDS)
            if (!finished) process.destroyForcibly()
            val output = runCatching {
                process.inputStream.bufferedReader().readText().trim()
            }.getOrDefault("")
            Log.i(TAG, "$label -> nice $targetNice pid=$pid $output")
        }.onFailure {
            Log.w(TAG, "No se pudo aplicar $label", it)
        }
    }

    /**
     * Shell fragment that sets the current shell (nice value = target) so the
     * following `exec` inherits it. Toybox `renice -n` is relative, hence the
     * current value is read from /proc/\$\$/stat.
     */
    private fun niceSnippet(targetNice: Int): String =
        "cur=\$(awk '{print \$19}' /proc/\$\$/stat 2>/dev/null || echo 0); " +
            "delta=\$(( $targetNice - \${cur:-0} )); " +
            "renice -n \$delta -p \$\$ >/dev/null 2>&1 || true; "

    private fun readNice(pid: String): Int? = runCatching {
        val stat = File("/proc/$pid/stat").readText()
        val end = stat.lastIndexOf(')')
        if (end < 0) return null
        stat.substring(end + 2).split(' ').getOrNull(16)?.toIntOrNull()
    }.getOrNull()
}
