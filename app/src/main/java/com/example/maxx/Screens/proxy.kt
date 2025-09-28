//@OptIn(ExperimentalMaterial3Api::class)
//@Composable
//fun AddProxyScreen(navController: NavController, proxy: ProxyProfile? = null) {
//    // ... existing variable declarations ...
//
//    // Add autofill input state
//    var autofillInput by remember { mutableStateOf("") }
//
//    // Add this function to parse proxy strings
//    fun parseProxyString(input: String) {
//        try {
//            // Reset all fields first
//            proxyName = ""
//            host = ""
//            port = ""
//            protocol = "SOCKS5" // Default protocol
//            username = ""
//            password = ""
//            remarks = ""
//
//            var remainingInput = input.trim()
//
//            // Extract protocol if specified
//            val protocolRegex = """^(https?|socks5)://""".toRegex()
//            val protocolMatch = protocolRegex.find(remainingInput)
//            protocolMatch?.let {
//                protocol = when (it.value) {
//                    "http://" -> "HTTP"
//                    "https://" -> "HTTPS"
//                    "socks5://" -> "SOCKS5"
//                    else -> "SOCKS5"
//                }
//                remainingInput = remainingInput.substring(it.range.last + 1)
//            }
//
//            // Handle USER:PASS@HOST:PORT format
//            if (remainingInput.contains('@')) {
//                val parts = remainingInput.split('@')
//                if (parts.size == 2) {
//                    val authParts = parts[0].split(':')
//                    if (authParts.size >= 2) {
//                        username = authParts[0]
//                        password = authParts[1]
//                    }
//                    remainingInput = parts[1]
//                }
//            }
//
//            // Split the remaining parts (HOST:PORT or HOST:PORT:USER:PASS)
//            val parts = remainingInput.split(':')
//
//            when {
//                // IPv6 address (enclosed in brackets)
//                remainingInput.startsWith('[') -> {
//                    val ipv6End = remainingInput.indexOf(']')
//                    if (ipv6End != -1) {
//                        host = remainingInput.substring(0, ipv6End + 1)
//                        val portPart = remainingInput.substring(ipv6End + 1)
//                        if (portPart.startsWith(':')) {
//                            port = portPart.substring(1).takeWhile { it.isDigit() }
//                        }
//                    }
//                }
//                // HOST:PORT:USER:PASS format
//                parts.size >= 4 -> {
//                    host = parts[0]
//                    port = parts[1].takeWhile { it.isDigit() }
//                    username = parts[2]
//                    password = parts[3]
//                }
//                // HOST:PORT format
//                parts.size >= 2 -> {
//                    host = parts[0]
//                    port = parts[1].takeWhile { it.isDigit() }
//                }
//                // Just HOST (invalid, but we'll take it)
//                parts.size == 1 -> {
//                    host = parts[0]
//                }
//            }
//
//            // Generate a default name if empty
//            if (proxyName.isEmpty()) {
//                proxyName = if (host.isNotEmpty() && port.isNotEmpty()) {
//                    "$host:$port"
//                } else if (host.isNotEmpty()) {
//                    host
//                } else {
//                    "Unnamed Proxy"
//                }
//            }
//        } catch (e: Exception) {
//            // Show error toast if parsing fails
//            scope.launch {
//                Toast.makeText(context, "Failed to parse proxy string", Toast.LENGTH_SHORT).show()
//            }
//        }
//    }
//
//    Scaffold(
//        topBar = {
//            TopAppBar(
//                title = { Text("Add Proxy", fontWeight = FontWeight.Bold) },
//                navigationIcon = {
//                    IconButton(onClick = { navController.popBackStack() }) {
//                        Icon(Icons.Default.ArrowBack, contentDescription = "Cancel")
//                    }
//                }
//            )
//        }
//    ) { innerPadding ->
//        Column(
//            modifier = Modifier
//                .padding(innerPadding)
//                .padding(16.dp)
//                .verticalScroll(scrollState)
//        ) {
//            // Add the autofill TextField at the top
//            Text("Paste Proxy String", color = textColor)
//            BasicTextField(
//                value = autofillInput,
//                onValueChange = {
//                    autofillInput = it
//                    if (it.contains(':') && it.length > 5) { // Basic check if it might be a proxy string
//                        parseProxyString(it)
//                    }
//                },
//                singleLine = true,
//                modifier = inputModifier,
//                textStyle = LocalTextStyle.current.copy(color = textColor),
//                decorationBox = { innerTextField ->
//                    Box {
//                        if (autofillInput.isEmpty()) {
//                            Text("host:port or user:pass@host:port", color = placeholderColor)
//                        }
//                        innerTextField()
//                    }
//                }
//            )
//            Text(
//                text = "Supports: host:port, user:pass@host:port, or with protocol prefix",
//                style = MaterialTheme.typography.labelSmall,
//                color = placeholderColor,
//                modifier = Modifier.padding(top = 4.dp)
//            )
//
//            Spacer(modifier = Modifier.height(16.dp))
//
//            // Rest of your existing form fields...
//            Text("Proxy Name", color = textColor)
//            // ... keep all your existing fields and logic ...
//        }
//    }
//}