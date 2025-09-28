package com.example.maxx.Repository.Services

interface Tun2SocksBridgeCallback {
    fun onStatusChanged(status: String)
    fun onStatsUpdated(uploadedBytes: Long, downloadedBytes: Long, latencyMs: Long)
    fun onLogReceived(logMessage: String)
    fun onError(errorMessage: String)
}