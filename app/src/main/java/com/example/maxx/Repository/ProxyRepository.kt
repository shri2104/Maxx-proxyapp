//package com.example.maxx.Repository
//
//import android.content.Context
//import android.content.Intent
//import android.net.VpnService
//import androidx.core.content.ContextCompat
//import com.example.maxx.ProxyVpnService
//import com.example.maxx.Screens.Roomdatabase.ProxyProfile
//import dagger.hilt.android.qualifiers.ApplicationContext
//import kotlinx.coroutines.CoroutineScope
//import kotlinx.coroutines.Dispatchers
//import kotlinx.coroutines.SupervisorJob
//import kotlinx.coroutines.flow.MutableStateFlow
//import kotlinx.coroutines.flow.StateFlow
//import kotlinx.coroutines.flow.asStateFlow
//import kotlinx.coroutines.flow.collectLatest
//import kotlinx.coroutines.launch
//import javax.inject.Inject
//import kotlin.coroutines.jvm.internal.CompletedContinuation.context
//
//class ProxyRepository @Inject constructor( @ApplicationContext private val context: Context) {
//
////    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
////
////
////    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
////    val connectionState: StateFlow<ConnectionState> = _connectionState
////
////
////    private val _proxyStats = MutableStateFlow(ProxyStats())
////    val proxyStats: StateFlow<ProxyStats> = _proxyStats.asStateFlow()
////
////    private val _proxyLogs = MutableStateFlow<List<String>>(emptyList())
////    val proxyLogs: StateFlow<List<String>> = _proxyLogs.asStateFlow()
////
////    private val _errorMessage = MutableStateFlow<String?>(null)
////    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()
//
//    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
//    val connectionState: StateFlow<ConnectionState> = _connectionState
//
//    sealed class ConnectionState {
//        object Idle : ConnectionState()
//        object Disconnected : ConnectionState()
//        object Connecting : ConnectionState()
//        object Connected : ConnectionState()
//        object Failed : ConnectionState()
//        data class Error(val message: String) : ConnectionState()
//    }
//
////
////    init {
////        observeVpnService()
////    }
//
////    private fun observeVpnService() {
////        repositoryScope.launch {
////            ProxyVpnService.proxyStatus.collectLatest { status ->
////                when (status) {
////
////                    "Connected" -> _connectionState.value = ConnectionState.Connected
////                    "Disconnected" -> _connectionState.value = ConnectionState.Disconnected
////                    "Error" -> _connectionState.value = ConnectionState.Failed
////                    else -> _connectionState.value = ConnectionState.Idle
////                }
////            }
////        }
////
////        repositoryScope.launch {
////            ProxyVpnService.proxyStats.collectLatest { stats ->
////                _proxyStats.value = stats
////            }
////        }
////
////        repositoryScope.launch {
////            ProxyVpnService.logMessage.collectLatest { message ->
////                if (message.isNotBlank()) {
////                    _proxyLogs.value = (_proxyLogs.value + message).takeLast(100)
////                }
////            }
////        }
////
////        repositoryScope.launch {
////            ProxyVpnService.errorMessage.collectLatest { error ->
////                _errorMessage.value = error
////                if (error != null) {
////                    _connectionState.value = ConnectionState.Error(error)
////                }
////            }
////        }
//    }
//
//
//
////
////    sealed class ConnectionState {
////        object Idle : ConnectionState()
////        object Disconnected : ConnectionState()
////        object Connecting : ConnectionState()
////        object Connected : ConnectionState()
////        object Failed : ConnectionState()
////        data class Error(val message: String) : ConnectionState()
////    }
////
//fun prepareVpnIntent(): Intent? {
//    return VpnService.prepare(context)
//}
//
//
//fun connectProxy(proxy: ProxyProfile) {
//    _connectionState.value = ConnectionState.Connecting
//    try {
//        startVpnService(proxy)
//        _connectionState.value = ConnectionState.Connected
//    } catch (e: SecurityException) {
//        _connectionState.value = ConnectionState.Error("VPN permission not granted")
//    } catch (e: Exception) {
//        _connectionState.value = ConnectionState.Error("Connection failed: ${e.message}")
//    }
//}
//
//fun disconnectProxy() {
//    val stopIntent = Intent(context, ProxyVpnService::class.java).apply {
//        action = "DISCONNECT"
//    }
//    context.stopService(stopIntent)
//    _connectionState.value = ConnectionState.Disconnected
//}
//
//private fun startVpnService(proxy: ProxyProfile) {
//    Intent(context, ProxyVpnService::class.java).apply {
//        putExtra("ip", proxy.ip)
//        putExtra("port", proxy.port)
//        putExtra("protocol", proxy.protocol)
//        proxy.username?.let { putExtra("username", it) }
//        proxy.password?.let { putExtra("password", it) }
//    }.also { intent ->
//        ContextCompat.startForegroundService(context, intent)
//    }
//}


package com.example.maxx.Repository

import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import com.example.maxx.ProxyVpnService
import com.example.maxx.Screens.Roomdatabase.ProxyProfile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

class ProxyRepository @Inject constructor( @ApplicationContext private val context: Context) {

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val connectionState: StateFlow<ConnectionState> = _connectionState


    sealed class ConnectionState {
        object Idle : ConnectionState()
        object Disconnected : ConnectionState()
        object Connecting : ConnectionState()
        object Connected : ConnectionState()
        object Failed : ConnectionState()
        data class Error(val message: String) : ConnectionState()
    }



    fun prepareVpnIntent(): Intent? {
        return VpnService.prepare(context)
    }


    fun connectProxy(proxy: ProxyProfile) {
        _connectionState.value = ConnectionState.Connecting
        try {
            startVpnService(proxy)
            _connectionState.value = ConnectionState.Connected
        } catch (e: SecurityException) {
            _connectionState.value = ConnectionState.Error("VPN permission not granted")
        } catch (e: Exception) {
            _connectionState.value = ConnectionState.Error("Connection failed: ${e.message}")
        }
    }

    fun disconnectProxy() {
        val stopIntent = Intent(context, ProxyVpnService::class.java).apply {
            action = "DISCONNECT"
        }
        context.stopService(stopIntent)
        _connectionState.value = ConnectionState.Disconnected
    }

    private fun startVpnService(proxy: ProxyProfile) {
        Intent(context, ProxyVpnService::class.java).apply {
            putExtra("ip", proxy.ip)
            putExtra("port", proxy.port)
            putExtra("protocol", proxy.protocol)
            proxy.username?.let { putExtra("username", it) }
            proxy.password?.let { putExtra("password", it) }
        }.also { intent ->
            ContextCompat.startForegroundService(context, intent)
        }
    }
}