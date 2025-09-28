package com.example.maxx.Screens

import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.maxx.R
import com.example.maxx.Screens.Roomdatabase.GeoIPResponse
import com.example.maxx.Screens.Roomdatabase.ProxyProfile

import com.example.maxx.ViewModel.ProxyViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

suspend fun getGeoIPInfo(ip: String): GeoIPResponse? = withContext(Dispatchers.IO) {
    return@withContext try {
        val url = URL("http://ip-api.com/json/$ip")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 5000
        conn.readTimeout = 5000

        val responseCode = conn.responseCode
        val inputStream = if (responseCode in 200..299) conn.inputStream else conn.errorStream
        val response = inputStream.bufferedReader().use { it.readText() }

        val json = JSONObject(response)
        Log.d("GeoIP", "Response JSON: $json")

        if (json.getString("status") == "success") {
            GeoIPResponse(
                country = json.getString("country"),
                countryCode = json.getString("countryCode"),
                city = json.getString("city"),
                isp = json.getString("isp")
            )
        } else {
            Log.e("GeoIP", "Geo lookup failed: ${json.optString("message", "Unknown error")}")
            null
        }
    } catch (e: Exception) {
        Log.e("GeoIP", "Error fetching geo info", e)
        null
    }
}

fun countryCodeToFlagUrl(code: String?): String {
    return if (code.isNullOrBlank()) {
        "https://flagcdn.com/w80/un.png" // UN flag as fallback
    } else {
        "https://flagcdn.com/w80/${code.lowercase()}.png"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddProxyScreen(navController: NavController,proxy: ProxyProfile? = null) {
    var autofillInput by remember { mutableStateOf("") }
    val proxyViewModel: ProxyViewModel = hiltViewModel()
    var isLoading by rememberSaveable { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val  focusmanager= LocalFocusManager.current
    var proxyName by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    val defaultProtocol = stringResource(R.string.protocol_socks5)
    var protocol by rememberSaveable { mutableStateOf(defaultProtocol) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var remarks by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    val surfaceColor = MaterialTheme.colorScheme.surface
    val placeholderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    val textColor = MaterialTheme.colorScheme.onSurface
    val inputModifier = Modifier
        .fillMaxWidth()
        .border(1.dp, Color.Gray, RoundedCornerShape(12.dp))
        .background(surfaceColor, RoundedCornerShape(12.dp))
        .padding(horizontal = 16.dp, vertical = 12.dp)
    var proxyNameError by remember { mutableStateOf<String?>(null) }
    var portError by remember { mutableStateOf<String?>(null) }
    val nextFocusRequester = remember { FocusRequester() }
    fun parseProxyString(input: String) {
        try {
            // Reset all fields first
            proxyName = ""
            host = ""
            port = ""
            protocol = "SOCKS5" // Default protocol
            username = ""
            password = ""
            remarks = ""

            var remainingInput = input.trim()

            // Extract protocol if specified
            val protocolRegex = """^(https?|socks5)://""".toRegex()
            val protocolMatch = protocolRegex.find(remainingInput)
            protocolMatch?.let {
                protocol = when (it.value) {
                    "http://" -> "HTTP"
                    "https://" -> "HTTPS"
                    "socks5://" -> "SOCKS5"
                    else -> "SOCKS5"
                }
                remainingInput = remainingInput.substring(it.range.last + 1)
            }

            // Handle USER:PASS@HOST:PORT format
            if (remainingInput.contains('@')) {
                val parts = remainingInput.split('@')
                if (parts.size == 2) {
                    val authParts = parts[0].split(':')
                    if (authParts.size >= 2) {
                        username = authParts[0]
                        password = authParts[1]
                    }
                    remainingInput = parts[1]
                }
            }

            // Split the remaining parts (HOST:PORT or HOST:PORT:USER:PASS)
            val parts = remainingInput.split(':')
            when {
                // IPv6 address (enclosed in brackets)
                remainingInput.startsWith('[') -> {
                    val ipv6End = remainingInput.indexOf(']')
                    if (ipv6End != -1) {
                        host = remainingInput.substring(0, ipv6End + 1)
                        val portPart = remainingInput.substring(ipv6End + 1)
                        if (portPart.startsWith(':')) {
                            port = portPart.substring(1).takeWhile { it.isDigit() }
                        }
                    }
                }
                parts.size >= 4 -> {
                    host = parts[0]
                    port = parts[1].takeWhile { it.isDigit() }
                    username = parts[2]
                    password = parts[3]
                }
                parts.size >= 2 -> {
                    host = parts[0]
                    port = parts[1].takeWhile { it.isDigit() }
                }
                parts.size == 1 -> {
                    host = parts[0]
                }
            }
            if (proxyName.isEmpty()) {
                proxyName = if (host.isNotEmpty() && port.isNotEmpty()) {
                    "$host:$port"
                } else if (host.isNotEmpty()) {
                    host
                } else {
                    "Unnamed Proxy"
                }
            }
        } catch (e: Exception) {
            // Show error toast if parsing fails
            scope.launch {
                Toast.makeText(context, "Failed to parse proxy string", Toast.LENGTH_SHORT).show()
            }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.add_proxy), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.cancel))
                    }
                }
            )
        }

    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .pointerInput(Unit){
                    detectTapGestures {
                        focusmanager.clearFocus()
                    }
                }
                .padding(16.dp)
                .verticalScroll(scrollState)
        ) {
            Text("Paste Proxy String", color = textColor)
            BasicTextField(
                value = autofillInput,
                onValueChange = {
                    autofillInput = it
                    if (it.contains(':') && it.length > 5) {
                        parseProxyString(it)
                    }
                },
                singleLine = true,
                modifier = inputModifier,
                textStyle = LocalTextStyle.current.copy(color = textColor),
                decorationBox = { innerTextField ->
                    Box {
                        if (autofillInput.isEmpty()) {
                            Text("host:port or user:pass@host:port", color = placeholderColor)
                        }
                        innerTextField()
                    }
                }
            )
            Text(
                text = "Supports: host:port, user:pass@host:port, or with protocol prefix",
                style = MaterialTheme.typography.labelSmall,
                color = placeholderColor,
                modifier = Modifier.padding(top = 4.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))
            Text(stringResource(R.string.proxy_name), color = textColor)
            BasicTextField(
                value = proxyName,
                onValueChange = {
                    proxyName = it.take(120)
                    proxyNameError = if (proxyName.length > 120) "Name must be <= 120 characters" else null
                },
                singleLine = true,
                modifier = inputModifier,
                textStyle = LocalTextStyle.current.copy(color = textColor),
                decorationBox = { innerTextField ->
                    Box {
                        if (proxyName.isEmpty()) {
                            Text(stringResource(R.string.proxy_name_placeholder), color = placeholderColor)
                        }
                        innerTextField()
                    }
                }
            )
            if (proxyNameError != null) {
                Text(proxyNameError!!, color = Color.Red, fontSize = 12.sp)
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(stringResource(R.string.host), color = textColor)
            BasicTextField(
                value = host,
                onValueChange = { host = it },
                singleLine = true,
                modifier = inputModifier,
                textStyle = LocalTextStyle.current.copy(color = textColor),
                decorationBox = { innerTextField ->
                    Box {
                        if (host.isEmpty()) {
                            Text(stringResource(R.string.host_placeholder), color = placeholderColor)
                        }
                        innerTextField()
                    }
                }
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.port), color = textColor)
                    BasicTextField(
                        value = port,
                        onValueChange = {
                            if (it.all { ch -> ch.isDigit() } && it.length <= 5) {
                                port = it
                                val portValue = it.toIntOrNull()
                                portError = when {
                                    it.isEmpty() -> "Port required"
                                    portValue == null || portValue !in 1..65535 -> "Port range (1 - 65535)"
                                    else -> null
                                }
                            }
                        },
                        singleLine = true,
                        modifier = inputModifier,
                        textStyle = LocalTextStyle.current.copy(color = textColor),
                        decorationBox = { innerTextField ->
                            Box {
                                if (port.isEmpty()) {
                                    Text(stringResource(R.string.port_placeholder), color = placeholderColor)
                                }
                                innerTextField()
                            }
                        }
                    )
                    if (portError != null) {
                        Text(portError!!, color = Color.Red, fontSize = 12.sp)
                    }

                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.protocol), color = textColor)
                    var expanded by remember { mutableStateOf(false) }
                    val protocolOptions = listOf(
                        stringResource(R.string.protocol_http),
                        stringResource(R.string.protocol_https),
                        stringResource(R.string.protocol_socks5),
                    )

                    ExposedDropdownMenuBox(
                        expanded = expanded,
                        onExpandedChange = { expanded = !expanded }
                    ) {
                        TextField(
                            value = protocol,
                            onValueChange = {},
                            readOnly = true,
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                            },
                            singleLine = true,
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                                .background(surfaceColor, RoundedCornerShape(12.dp)),
                            colors = ExposedDropdownMenuDefaults.textFieldColors(
                                focusedContainerColor = surfaceColor,
                                unfocusedContainerColor = surfaceColor,
                                disabledContainerColor = surfaceColor
                            )
                        )
                        ExposedDropdownMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false }
                        ) {
                            protocolOptions.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option) },
                                    onClick = {
                                        protocol = option
                                        expanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(stringResource(R.string.username), color = textColor)
            BasicTextField(
                value = username,
                onValueChange = { username = it },
                modifier = inputModifier,
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(color = textColor),
                decorationBox = { innerTextField ->
                    Box {
                        if (username.isEmpty()) Text(stringResource(R.string.username_placeholder), color = placeholderColor)
                        innerTextField()
                    }
                }
            )
            Spacer(modifier = Modifier.height(12.dp))

            Text(stringResource(R.string.password), color = textColor)
            Box(
                modifier = inputModifier,
                contentAlignment = Alignment.CenterEnd
            ) {
                BasicTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 40.dp), // leave space for eye icon
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(color = textColor),
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    decorationBox = { innerTextField ->
                        Box {
                            if (password.isEmpty()) Text(stringResource(R.string.password_placeholder), color = placeholderColor)
                            innerTextField()
                        }
                    }
                )

                IconButton(
                    onClick = { passwordVisible = !passwordVisible },
                    modifier = Modifier.align(Alignment.CenterEnd)
                ) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                        contentDescription = if (passwordVisible) "Hide password" else "Show password",
                        tint = placeholderColor
                    )
                }
            }


            Spacer(modifier = Modifier.height(12.dp))

            Text(stringResource(R.string.remarks), color = textColor)
            BasicTextField(
                value = remarks,
                onValueChange = {
                    if (it.length <= 140) remarks = it
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp)
                    .border(1.dp, Color.Gray, RoundedCornerShape(12.dp))
                    .background(surfaceColor, shape = RoundedCornerShape(12.dp))
                    .padding(16.dp),
                textStyle = LocalTextStyle.current.copy(color = textColor),
                decorationBox = { innerTextField ->
                    Box {
                        if (remarks.isEmpty()) Text(stringResource(R.string.remarks_placeholder), color = placeholderColor)
                        innerTextField()
                    }
                }
            )
            Text(
                text = stringResource(R.string.remarks_limit_note),
                style = MaterialTheme.typography.labelSmall,
                color = placeholderColor,
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(top = 4.dp, end = 4.dp)
            )

            Spacer(modifier = Modifier.height(24.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                OutlinedButton(
                    onClick = { navController.popBackStack() },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = Color.White // Text color
                    ),
                    border = BorderStroke(1.dp, Color.Gray) // Border color
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        color = Color.Gray
                    )
                }

                Spacer(modifier = Modifier.width(16.dp))

                Button(
                    onClick = {
                        if (host.isNotEmpty() && port.isNotEmpty()) {
                            isLoading = true
                            scope.launch {
                                val geoInfo = getGeoIPInfo(host)
                                val flagUrl = countryCodeToFlagUrl(geoInfo?.countryCode)


                                val profile = proxy?.copy(
                                    name = proxyName.ifEmpty { "Unnamed Proxy" },
                                    ip = host,
                                    port = port.toIntOrNull() ?: 0,
                                    protocol = protocol,
                                    username = username.ifEmpty { null },
                                    password = password.ifEmpty { null },
                                    remarks = remarks.ifEmpty { null },
                                    country = geoInfo?.country,
                                    city = geoInfo?.city,
                                    isp = geoInfo?.isp,
                                    flagUrl = flagUrl
                                ) ?: ProxyProfile(
                                    name = proxyName.ifEmpty { "Unnamed Proxy" },
                                    ip = host,
                                    port = port.toIntOrNull() ?: 0,
                                    protocol = protocol,
                                    username = username.ifEmpty { null },
                                    password = password.ifEmpty { null },
                                    remarks = remarks.ifEmpty { null },
                                    country = geoInfo?.country,
                                    city = geoInfo?.city,
                                    isp = geoInfo?.isp,
                                    flagUrl = flagUrl
                                )

                                if (proxy != null) {
                                    proxyViewModel.updateProxy(profile)
                                } else {
                                    proxyViewModel.insertProxy(profile)
                                }

                                isLoading = false
                                navController.navigate("Home")
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = !isLoading, // Disable button when loading
                            colors = ButtonDefaults.buttonColors(
                            containerColor = Color.Gray, // <-- Gray background
                    contentColor = Color.White   // <-- White text
                )
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(stringResource(R.string.save))
                    }
                }

            }
        }
    }
}
