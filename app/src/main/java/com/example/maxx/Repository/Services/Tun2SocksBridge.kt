package com.example.maxx.Repository.Services

import android.util.Log

object Tun2SocksBridge {


    init {
        try {
            System.loadLibrary("tun2socks-lib")
            Log.d("Tun2SocksBridge", "Native library loaded successfully")
        } catch (e: UnsatisfiedLinkError) {
            Log.e("Tun2SocksBridge", "Failed to load native library", e)
            throw e
        }
    }
    private var callback: Tun2SocksBridgeCallback? = null

    fun setCallback(callback: Tun2SocksBridgeCallback) {
        this.callback = callback
    }

    external fun startTun2Socks(
        tunFd: Int,
        proxyHost: String,
        proxyPort: Int,
        proxyType: String,
        proxyUser: String,
        proxyPass: String
    )

    external fun stopTun2Socks()

    external fun getStats(): LongArray

    @Suppress("unused")
    private fun onStatusChanged(status: String) {
        Log.i("Tun2SocksBridge", "Status: $status")
        callback?.onStatusChanged(status)
    }

    @Suppress("unused")
    private fun onStatsUpdated(uploadedBytes: Long, downloadedBytes: Long, latencyMs: Long) {
        Log.d(
            "Tun2SocksBridge",
            "Stats updated ↑$uploadedBytes ↓$downloadedBytes latency=$latencyMs ms"
        )
        callback?.onStatsUpdated(uploadedBytes, downloadedBytes, latencyMs)
    }

    @Suppress("unused")
    private fun onLogReceived(logMessage: String) {
        Log.d("Tun2SocksBridge", "Log: $logMessage")
        callback?.onLogReceived(logMessage)
    }

    @Suppress("unused")
    private fun onError(errorMessage: String) {
        Log.e("Tun2SocksBridge", "Error: $errorMessage")
        callback?.onError(errorMessage)
    }
}
