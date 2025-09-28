package com.example.maxx

import android.app.*
import android.content.Intent
import android.net.VpnService
import android.os.*
import android.system.OsConstants
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.maxx.Repository.ProxyStats
import com.example.maxx.Repository.Services.Tun2SocksBridge
import com.example.maxx.Repository.Services.Tun2SocksBridgeCallback
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ProxyVpnService : VpnService(), Tun2SocksBridgeCallback {

    companion object {
        const val NOTIFICATION_ID = 101
        const val CHANNEL_ID = "max_proxy"
        private const val TAG = "ProxyVpnService"

        internal val _proxyStatus = MutableStateFlow("Idle")
        val proxyStatus: StateFlow<String> = _proxyStatus.asStateFlow()

        internal val _proxyStats = MutableStateFlow(ProxyStats(0L, 0L, 0L))
        val proxyStats: StateFlow<ProxyStats> = _proxyStats.asStateFlow()

        internal val _logMessage = MutableStateFlow("")
        val logMessage: StateFlow<String> = _logMessage.asStateFlow()

        internal val _errorMessage = MutableStateFlow<String?>(null)
        val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()
    }

    private var tunInterface: ParcelFileDescriptor? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var vpnJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        Tun2SocksBridge.setCallback(this)
        createNotificationChannel()
        Log.d(TAG, "Service created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            Log.e(TAG, "Received null intent")
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent.action == "DISCONNECT") {
            Log.d(TAG, "Received DISCONNECT action")
            disconnectService()
            return START_NOT_STICKY
        }

        val ip = intent.getStringExtra("ip") ?: return START_NOT_STICKY
        val port = intent.getIntExtra("port", 0)
        val protocol = intent.getStringExtra("protocol") ?: "SOCKS5"
        val username = intent.getStringExtra("username") ?: ""
        val password = intent.getStringExtra("password") ?: ""

        try {
            startForeground(NOTIFICATION_ID, createNotification())
            Log.d(TAG, "Foreground service started")

            val builder = Builder().apply {
                setSession("Maxx")
                addAddress("10.0.0.2", 24)
                addDnsServer("8.8.8.8")
                addDnsServer("1.1.1.1")
                addRoute("0.0.0.0", 0)

                addAddress("fd00:1::1", 64)
                addRoute("::", 0)
                addDnsServer("2001:4860:4860::8888")
                addDnsServer("2606:4700:4700::1111")

                allowFamily(OsConstants.AF_INET)
                allowFamily(OsConstants.AF_INET6)
                setMtu(1500)
            }

            tunInterface?.close()
            tunInterface = builder.establish()

            if (tunInterface == null) {
                Log.e(TAG, "Failed to establish VPN interface")
                stopSelf()
                return START_NOT_STICKY
            }

            Log.d(TAG, "VPN interface established")

            vpnJob?.cancel()
            stopTun2Socks()

            vpnJob = serviceScope.launch(Dispatchers.IO) {
                Log.d(TAG, "Launching tun2socks...")
                Tun2SocksBridge.startTun2Socks(
                    tunInterface!!.fd,
                    ip,
                    port,
                    protocol,
                    username,
                    password
                )
                Log.d(TAG, "tun2socks exited normally")
            }

        } catch (e: Exception) {
            Log.e(TAG, "Failed to start VPN: ${e.message}", e)
            _errorMessage.value = "VPN start failed: ${e.message}"
            stopSelf()
        }

        return START_STICKY
    }

    private fun disconnectService() {
        vpnJob?.cancel()
        serviceScope.cancel()
        stopTun2Socks()

        tunInterface?.close()
        tunInterface = null

        _proxyStatus.value = "Idle"
        _proxyStats.value = ProxyStats(0L, 0L, 0L)
        _logMessage.value = ""
        _errorMessage.value = null

        stopForeground(true)
        stopSelf()
        Log.d(TAG, "Disconnected and cleaned up")
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy called")
        disconnectService()
        super.onDestroy()
    }

    private fun stopTun2Socks() {
        Tun2SocksBridge.stopTun2Socks()
        Log.d(TAG, "tun2socks stopped")
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Maxx",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Maxx")
            .setContentText("VPN is active")
            .setSmallIcon(R.drawable.outline_admin_panel_settings_24)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    // --- Callbacks from Tun2SocksBridge ---

    override fun onStatusChanged(status: String) {
        Log.d(TAG, "Status: $status")
        serviceScope.launch {
            _proxyStatus.value = status
        }
    }

    override fun onStatsUpdated(uploadedBytes: Long, downloadedBytes: Long, latencyMs: Long) {
        Log.d(TAG, "Stats: ↑$uploadedBytes ↓$downloadedBytes ⏱️$latencyMs ms")
        serviceScope.launch {
            _proxyStats.value = ProxyStats(uploadedBytes, downloadedBytes, latencyMs)
        }
    }

    override fun onLogReceived(logMessage: String) {
        Log.d(TAG, "Log: $logMessage")
        serviceScope.launch {
            _logMessage.value = logMessage
        }
    }

    override fun onError(errorMessage: String) {
        Log.e(TAG, "Error: $errorMessage")
        serviceScope.launch {
            _errorMessage.value = errorMessage
            _proxyStatus.value = "Error"
        }
    }
}
