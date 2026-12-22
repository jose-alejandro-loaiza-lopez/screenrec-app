package com.josefo.screenrec.backend.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.net.NetworkInterface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Discovers the local ADB over TLS wireless-debugging port via mDNS/NSD
 * (`_adb-tls-connect._tcp`), the same mechanism used by Android's wireless
 * debugging and by Shizuku's non-root autostart.
 */
object AdbTlsDiscovery {
    private const val SERVICE_TYPE = "_adb-tls-connect._tcp"
    private const val TAG = "ScreenRecMdns"

    fun discoverLocalPort(context: Context, timeoutMs: Long = 4_000L): Int? {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return null
        val latch = CountDownLatch(1)
        val portResult = AtomicInteger(-1)
        val stopped = AtomicBoolean(false)
        val resolvedOnce = AtomicBoolean(false)
        val resolving = AtomicBoolean(false)
        val mainHandler = Handler(Looper.getMainLooper())

        lateinit var listener: NsdManager.DiscoveryListener

        fun stopDiscovery() {
            if (stopped.compareAndSet(false, true)) {
                mainHandler.post {
                    runCatching { nsd.stopServiceDiscovery(listener) }
                }
            }
        }

        fun finish(port: Int?) {
            if (port != null) portResult.set(port)
            latch.countDown()
            stopDiscovery()
        }

        listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                Log.d(TAG, "Discovery started: $serviceType")
                if (stopped.get()) stopDiscovery()
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "Discovery start failed: $errorCode")
                finish(null)
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (resolvedOnce.get() || !resolving.compareAndSet(false, true)) return
                mainHandler.post {
                    runCatching {
                        nsd.resolveService(
                            serviceInfo,
                            object : NsdManager.ResolveListener {
                                override fun onResolveFailed(
                                    nsdServiceInfo: NsdServiceInfo,
                                    errorCode: Int,
                                ) {
                                    Log.w(TAG, "Resolve failed: $errorCode")
                                    resolving.set(false)
                                }

                                override fun onServiceResolved(resolved: NsdServiceInfo) {
                                    resolving.set(false)
                                    val host = resolved.host?.hostAddress
                                    val port = resolved.port
                                    Log.d(TAG, "Resolved $host:$port")
                                    if (port > 0 && isLocalAddress(host)) {
                                        if (resolvedOnce.compareAndSet(false, true)) {
                                            finish(port)
                                        }
                                    }
                                }
                            },
                        )
                    }.onFailure {
                        resolving.set(false)
                    }
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
        }

        mainHandler.post {
            runCatching {
                nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            }.onFailure {
                Log.w(TAG, "discoverServices failed", it)
                finish(null)
            }
        }

        val found = latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        stopDiscovery()
        val port = portResult.get()
        return if (found && port > 0) port else null
    }

    private fun isLocalAddress(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        if (host == "127.0.0.1" || host == "::1" || host == "localhost") return true
        return runCatching {
            NetworkInterface.getNetworkInterfaces().toList().any { nif ->
                nif.inetAddresses.toList().any { it.hostAddress == host }
            }
        }.getOrDefault(false)
    }
}
