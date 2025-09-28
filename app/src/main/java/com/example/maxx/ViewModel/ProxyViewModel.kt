package com.example.maxx.ViewModel

import android.app.Application
import android.content.Intent
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.example.maxx.Repository.ProxyRepository
import com.example.maxx.Repository.ProxyStats

import com.example.maxx.Screens.Roomdatabase.ProxyDao
import com.example.maxx.Screens.Roomdatabase.ProxyProfile
import dagger.hilt.android.internal.Contexts.getApplication
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.MalformedURLException
import java.net.SocketTimeoutException
import javax.inject.Inject

import android.util.Log
import androidx.test.internal.runner.junit4.statement.UiThreadStatement.runOnUiThread
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.net.*
import java.util.concurrent.Executors

@HiltViewModel
class ProxyViewModel @Inject constructor(
    private val repository: ProxyRepository,
    private val dao: ProxyDao
) : ViewModel() {

    private val _connectionState = MutableStateFlow<ProxyRepository.ConnectionState>(
        ProxyRepository.ConnectionState.Idle
    )
    val connectionState: StateFlow<ProxyRepository.ConnectionState> = _connectionState
    private var lastConnectingProxy: ProxyProfile? = null

    private val _connectivityMessage = MutableStateFlow<String?>(null)
    val connectivityMessage: StateFlow<String?> = _connectivityMessage


//    val proxyStats: StateFlow<ProxyStats> = repository.proxyStats
//    val proxyLogs: StateFlow<List<String>> = repository.proxyLogs
//    val errorMessage: StateFlow<String?> = repository.errorMessage



    init {
        viewModelScope.launch {
            repository.connectionState.collect { state ->
                _connectionState.value = state
            }
        }
    }

    val allProxies = dao.getAll().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    fun insertProxy(profile: ProxyProfile) {
        viewModelScope.launch {
            dao.insert(profile)
        }
    }

    fun deleteProxy(profile: ProxyProfile) {
        viewModelScope.launch {
            dao.delete(profile)
        }
    }

    fun deleteMultiple(ids: List<Int>) {
        viewModelScope.launch {
            dao.deleteMultiple(ids)
        }
    }

    fun updateProxy(profile: ProxyProfile) {
        viewModelScope.launch {
            dao.update(profile)
        }
    }


    val proxiesGroupedByLocation = allProxies.map { proxies ->
        proxies.groupBy { it.name }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyMap()
    )
    fun connect(proxy: ProxyProfile) {
        viewModelScope.launch(Dispatchers.IO) {
            lastConnectingProxy = proxy
            repository.connectProxy(proxy)
        }
    }

    fun disconnect() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.disconnectProxy()
        }
    }

    fun getVpnPrepareIntent(): Intent? {
        return repository.prepareVpnIntent()
    }

    fun getLastConnectedProxy(): ProxyProfile? {
        return lastConnectingProxy
    }
    fun testIPv4Connectivity(): Boolean {
        return try {
            Runtime.getRuntime().exec("ping -c 1 8.8.8.8").waitFor() == 0
        } catch (e: Exception) {
            false
        }
    }

    fun testIPv6Connectivity(): Boolean {
        return try {
            Runtime.getRuntime().exec("ping -c 1 2001:4860:4860::8888").waitFor() == 0
        } catch (e: Exception) {
            false
        }
    }

    fun setConnectionState(state: ProxyRepository.ConnectionState) {
        viewModelScope.launch {
            _connectionState.emit(state)
        }
    }
    fun testConnectivity() {
        viewModelScope.launch {
            val ipv4Result = withContext(Dispatchers.IO) { testIPv4Connectivity() }
            val ipv6Result = withContext(Dispatchers.IO) { testIPv6Connectivity() }

            val message = "IPv4: ${if (ipv4Result) "✅" else "❌"}\n" +
                    "IPv6: ${if (ipv6Result) "✅" else "❌"}"

            _connectivityMessage.value = message
        }
    }
    fun clearConnectivityMessage() {
        _connectivityMessage.value = null
    }

    fun toggleFavorite(proxyId: Int, isFavorite: Boolean) {
        viewModelScope.launch {
            dao.updateFavoriteStatus(proxyId, isFavorite)
        }
    }
    private val _proxyState = MutableStateFlow<ProxyState>(ProxyState.Idle)
    val proxyState: StateFlow<ProxyState> = _proxyState

    sealed class ProxyState {
        object Idle : ProxyState()
        object Testing : ProxyState()
        data class Success(val responseTimeMs: Long) : ProxyState()
        data class Error(val message: String) : ProxyState()
    }
    fun testProxyConnection(proxyHost: String, proxyPort: Int, testUrl: String) {
        viewModelScope.launch {
            Log.d("ProxyTest", "Starting proxy test to $testUrl via $proxyHost:$proxyPort")
            _proxyState.value = ProxyState.Testing
            try {
                val responseTime = withTimeout(5000) {
                    testSocks5Proxy(proxyHost, proxyPort, testUrl)
                }
                Log.d("ProxyTest", "Proxy test successful. Response time: $responseTime ms")
                _proxyState.value = ProxyState.Success(responseTime)
            } catch (e: Exception) {
                Log.e("ProxyTest", "Proxy test failed", e)
                _proxyState.value = ProxyState.Error(
                    when (e) {
                        is MalformedURLException -> "Invalid URL: ${e.message}"
                        is SocketTimeoutException -> "Connection timed out"
                        is IOException -> "Network error: ${e.message}"
                        else -> "Proxy test failed: ${e.message}"
                    }
                )
            }
        }
    }


    private suspend fun testSocks5Proxy(
        proxyHost: String,
        proxyPort: Int,
        testUrl: String
    ): Long = withContext(Dispatchers.IO) {
        Log.d("ProxyTest", "Attempting connection through SOCKS5 proxy...")
        val startTime = System.currentTimeMillis()

        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(proxyHost, proxyPort))
        val url = URL(testUrl)

        val conn = url.openConnection(proxy) as HttpURLConnection
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        conn.requestMethod = "HEAD"

        conn.connect()
        Log.d("ProxyTest", "Response code: ${conn.responseCode}")

        if (conn.responseCode != HttpURLConnection.HTTP_OK) {
            throw IOException("HTTP Error: ${conn.responseCode}")
        }

        System.currentTimeMillis() - startTime
    }


}