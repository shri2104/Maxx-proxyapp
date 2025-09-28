package com.example.maxx.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.ripple.rememberRipple
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import coil.compose.AsyncImage
import com.example.maxx.R
import com.example.maxx.Repository.ProxyRepository
import com.example.maxx.Screens.Roomdatabase.ProxyProfile
import com.example.maxx.ViewModel.ProxyViewModel
import com.example.maxx.ktfiles.CustomColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun NavController.currentRoute(): String? {
    val navBackStackEntry by currentBackStackEntryAsState()
    return navBackStackEntry?.destination?.route
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationSelectionScreen(
    navController: NavHostController,
    isDarkMode: Boolean,
    toggleTheme: () -> Unit,
//    onVpnStarted: () -> Unit,
) {
    val proxyViewModel: ProxyViewModel = hiltViewModel()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

//    val stats by proxyViewModel.proxyStats.collectAsState()
//    val logs by proxyViewModel.proxyLogs.collectAsState()
//    val error by proxyViewModel.errorMessage.collectAsState()

//    LaunchedEffect(stats) {
//        Log.d(
//            "ProxyUI",
//            "Stats: ↑${stats.uploadedBytes} ↓${stats.downloadedBytes} ⏱️${stats.latencyMs}ms"
//        )
//    }
//
//    // Automatically log when logs update
//    LaunchedEffect(logs) {
//        logs.lastOrNull()?.let { Log.d("ProxyUI", "Log: $it") }
//    }
//
//    // Automatically log when error occurs
//    LaunchedEffect(error) {
//        error?.let { Log.e("ProxyUI", "Error: $it") }
//    }
//

//  observer
    val connectionState by proxyViewModel.connectionState.collectAsState()
    val proxyMap by proxyViewModel.proxiesGroupedByLocation.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val queryState = remember { mutableStateOf("") }
    val allLocations = proxyMap.map { (name, proxies) ->
        val proxy = proxies.firstOrNull()
        val subtitle =
            if (proxy != null) "${proxy.ip}:${proxy.port} | ${proxy.protocol.uppercase()}" else "No proxy"
        val flagUrl = proxy?.flagUrl ?: "https://flagcdn.com/w80/un.png"
        Triple(name, subtitle, flagUrl)
    }
    val showFullSheet = remember { mutableStateOf(false) }
    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp.dp
    val iconSize = (screenWidth.value * 0.06).dp
    val iconSize1 = (screenWidth.value * 0.08).dp
    val textFieldHeight = (screenWidth.value * 0.12).dp

    val colorScheme = MaterialTheme.colorScheme
    val favorites = remember { mutableStateListOf<String>() }
    val selected = remember { mutableStateMapOf<String, Boolean>() }
    val searchQuery = remember { mutableStateOf("") }
    val selectedProxy = remember { mutableStateOf<ProxyProfile?>(null) }
    val isFavoritesExpanded = remember { mutableStateOf(true) }

    LaunchedEffect(allLocations) {
        allLocations.forEach { (name, _, _) ->
            if (!selected.containsKey(name)) {
                selected[name] = false
            }
        }
    }

    LaunchedEffect(connectionState) {
        when (connectionState) {
            ProxyRepository.ConnectionState.Connected -> {
                val connectedProxy = proxyViewModel.getLastConnectedProxy()
                Toast.makeText(
                    context,
                    "${connectedProxy?.name ?: "VPN"} connected.",
                    Toast.LENGTH_SHORT
                ).show()
                selectedProxy.value = null
            }

            ProxyRepository.ConnectionState.Disconnected -> {
                Toast.makeText(context, "VPN Disconnected.", Toast.LENGTH_SHORT).show()
            }

            ProxyRepository.ConnectionState.Connecting -> {
                Toast.makeText(context, "Connecting to VPN...", Toast.LENGTH_SHORT).show()
            }

            ProxyRepository.ConnectionState.Failed -> {
                Toast.makeText(context, "Connection Failed!", Toast.LENGTH_SHORT).show()
            }

            ProxyRepository.ConnectionState.Idle -> {
                Toast.makeText(context, "Idle State!", Toast.LENGTH_SHORT).show()
            }

            is ProxyRepository.ConnectionState.Error -> {
                Toast.makeText(context, "Error State!", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = false, // allow partial view if needed
        confirmValueChange = { true }
    )

    val isConnected = connectionState is ProxyRepository.ConnectionState.Connected
    val favoriteLocations = allLocations.filter { location ->
        proxyMap[location.first]?.firstOrNull()?.isFavorite ?: false
    }
    val filteredOtherLocations = allLocations
        .filterNot { location ->
            proxyMap[location.first]?.firstOrNull()?.isFavorite ?: false
        }
        .filter { it.first.contains(searchQuery.value, ignoreCase = true) }

    val allSelected = allLocations.all { (name, _, _) -> selected[name] == true }
    val isSelectionMode = selected.values.any { it }
    var showAlreadyConnectedDialog by remember { mutableStateOf(false) }
    var pendingProxySelection by remember { mutableStateOf<ProxyProfile?>(null) }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            selectedProxy.value?.let { proxyViewModel.connect(it) }
        } else {
            Toast.makeText(context, "VPN permission denied", Toast.LENGTH_SHORT).show()
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,

                )
            },
            topBar = {
                TopAppBar(
                    title = {},
                    actions = {
                        IconButton(onClick = { navController.navigate("addProxy") }) {
                            Icon(
                                painter = painterResource(id = R.drawable.icons8_plus_50),
                                contentDescription = "Add Proxy",
                                tint = colorScheme.onSurface,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = colorScheme.surface,
                        titleContentColor = colorScheme.onSurface,
                        actionIconContentColor = colorScheme.onSurface
                    )
                )
            },
            bottomBar = {
                BottomNavigationBar1(navController)
            }
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colorScheme.background)
                ) {
                    Text(
                        stringResource(R.string.proxy_list),
                        Modifier.padding(start = 16.dp),
                        fontSize = 34.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    if (!isSelectionMode) {
                        CustomSearchBar(
                            query = queryState.value,
                            onQueryChange = { queryState.value = it },
                            onRefresh = { /* your refresh logic */ },
                            snackbarHostState = snackbarHostState
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    if (allLocations.isEmpty()) {
                        val context = LocalContext.current

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Push this text slightly above center using Spacer
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 120.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.no_proxy_added),
                                    color = colorScheme.onSurfaceVariant,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Normal
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.click_to_add),
                                    color = colorScheme.onSurfaceVariant,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Normal
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .padding(bottom = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Don't have proxies?",
                                    color = colorScheme.onSurfaceVariant,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Normal
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                ClickableText(
                                    text = AnnotatedString("Try Maxxsocks Premium Proxies!"),
                                    style = TextStyle(
                                        color = colorScheme.onSurfaceVariant,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    onClick = {
                                        val urlIntent = Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://maxxsocks.com")
                                        )
                                        context.startActivity(urlIntent)
                                    }
                                )
                            }
                        }
                    }
                    if (isSelectionMode) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 26.dp)
                        ) {
                            Checkbox(
                                checked = allSelected,
                                onCheckedChange = { isChecked ->
                                    allLocations.forEach { (name, _, _) ->
                                        selected[name] = isChecked
                                    }
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = Color(0xFF00BCD4), // keep this if matching design
                                    uncheckedColor = Color(0xFF64D7FF),
                                    checkmarkColor = Color.White
                                ),
                                modifier = Modifier.size(20.dp)

                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Select all",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Icon(
                                painter = painterResource(id = R.drawable.delete_24dp_ff4000_fill0_wght300_grad0_opsz24),
                                contentDescription = "Delete",
                                tint = Color(0xFFFF4000),
                                modifier = Modifier
                                    .size(24.dp)
                                    .clickable {
                                        val selectedNames = selected.filterValues { it }.keys
                                        val proxiesToDelete =
                                            selectedNames.flatMap { proxyMap[it] ?: emptyList() }

                                        if (proxiesToDelete.isNotEmpty()) {
                                            val ids = proxiesToDelete.map { it.id }
                                            proxyViewModel.deleteMultiple(ids)
                                            selectedNames.forEach { selected[it] = false }
                                        }
                                    }
                            )

                            Spacer(modifier = Modifier.width(20.dp))

                            Icon(
                                painter = painterResource(id = R.drawable.arrow_forward_thick),
                                contentDescription = "Export",
                                tint = Color.Gray,
                                modifier = Modifier.size(22.dp)
                            )

                            Spacer(modifier = Modifier.width(16.dp))

                            Icon(
                                painter = painterResource(id = R.drawable.refresh),
                                contentDescription = "Refresh",
                                tint = Color.Gray,
                                modifier = Modifier.size(22.dp)
                            )
                        }


                        Spacer(modifier = Modifier.height(16.dp))
                    }
                    LazyColumn {
                        if (favoriteLocations.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            isFavoritesExpanded.value = !isFavoritesExpanded.value
                                        }
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.favourites),
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colorScheme.onBackground
                                    )
                                    Spacer(modifier = Modifier.weight(1f))
                                    Icon(
                                        imageVector = if (isFavoritesExpanded.value) Icons.Outlined.KeyboardArrowDown else Icons.Outlined.KeyboardArrowUp,
                                        contentDescription = if (isFavoritesExpanded.value) "Collapse" else "Expand",
                                        tint = colorScheme.onBackground,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.height(4.dp))
                            }
                        }

                        if (favoriteLocations.isNotEmpty() && isFavoritesExpanded.value) {
                            items(favoriteLocations) { (name, subtitle, flag) ->
                                val proxy = proxyMap[name]?.firstOrNull()
                                val isFavorite = proxy?.isFavorite ?: false

                                LocationCard(
                                    name = name,
                                    subtitle = subtitle,
                                    flagUrl = flag,
                                    isSelected = selected[name] == true,
                                    isFavorite = isFavorite,
                                    isSelectionMode = isSelectionMode,
                                    onToggleSelect = {
                                        selected[name] = !(selected[name] ?: false)
                                    },
                                    onToggleFavorite = {
                                        proxy?.let {
                                            proxyViewModel.toggleFavorite(it.id, !isFavorite)
                                        }
                                    },
                                    onClickProxy = {
                                        val proxies = proxyMap[name]
                                        if (!proxies.isNullOrEmpty()) {
                                            val clickedProxy = proxies.first()
                                            val connectedProxy =
                                                proxyViewModel.getLastConnectedProxy()
                                            val isConnected =
                                                connectionState is ProxyRepository.ConnectionState.Connected
                                            val isSameProxy = connectedProxy == clickedProxy

                                            when {
                                                isConnected && isSameProxy -> {
                                                    selectedProxy.value = clickedProxy
                                                }

                                                isConnected && !isSameProxy -> {
                                                    pendingProxySelection = clickedProxy
                                                    showAlreadyConnectedDialog = true
                                                }

                                                else -> {
                                                    selectedProxy.value = clickedProxy
                                                }
                                            }
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "No proxy configured for $name",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },

                                    onEdit = {
                                        proxy?.let {
                                            navController.navigate("addProxy?proxyId=${it.id}")
                                        }
                                    },
                                    onDelete = {
                                        proxy?.let {
                                            proxyViewModel.deleteProxy(it)
                                            Toast.makeText(
                                                context,
                                                "Deleted ${it.name}",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    isDarkMode = isDarkMode
                                )
                            }

                            item { Spacer(modifier = Modifier.height(24.dp)) }
                        }

                        item {
                            Text(
                                stringResource(R.string.all),
                                Modifier.padding(start = 16.dp),
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }

                        items(filteredOtherLocations) { (name, subtitle, flag) ->
                            val proxy = proxyMap[name]?.firstOrNull()
                            val isFavorite = proxy?.isFavorite ?: false

                            LocationCard(
                                name = name,
                                subtitle = subtitle,
                                flagUrl = flag,
                                isSelected = selected[name] == true,
                                isFavorite = isFavorite,
                                isSelectionMode = isSelectionMode,
                                onToggleSelect = { selected[name] = !(selected[name] ?: false) },
                                onToggleFavorite = {
                                    proxy?.let {
                                        proxyViewModel.toggleFavorite(it.id, !isFavorite)
                                    }
                                },
                                onClickProxy = {
                                    val proxies = proxyMap[name]
                                    if (!proxies.isNullOrEmpty()) {
                                        val clickedProxy = proxies.first()
                                        val connectedProxy = proxyViewModel.getLastConnectedProxy()
                                        val isConnected =
                                            connectionState is ProxyRepository.ConnectionState.Connected
                                        val isSameProxy = connectedProxy == clickedProxy
                                        when {
                                            isConnected && isSameProxy -> {
                                                selectedProxy.value = clickedProxy
                                            }

                                            isConnected && !isSameProxy -> {
                                                pendingProxySelection = clickedProxy
                                                showAlreadyConnectedDialog = true
                                            }

                                            else -> {
                                                selectedProxy.value = clickedProxy
                                            }
                                        }
                                    } else {
                                        Toast.makeText(
                                            context,
                                            "No proxy configured for $name",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                onEdit = {
                                    proxy?.let {
                                        navController.navigate("addProxy?proxyId=${it.id}")
                                    }
                                },
                                onDelete = {
                                    proxy?.let {
                                        proxyViewModel.deleteProxy(it)
                                        Toast.makeText(
                                            context,
                                            "Deleted ${it.name}",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                isDarkMode = isDarkMode
                            )
                        }
                    }
                }
                selectedProxy.value?.let { proxy ->
                    Log.d("ProxyBottomSheet", "Showing bottom sheet for proxy: ${proxy.name}")

                    ModalBottomSheet(
                        onDismissRequest = {
                            Log.d("ProxyBottomSheet", "Bottom sheet dismissed")
                            selectedProxy.value = null
                            showFullSheet.value = false
                        },
                        sheetState = sheetState,
                        containerColor = Color(0xFF111111),
                        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                        dragHandle = null
                    ) {
                        // Drag handle to expand
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(24.dp)
                                .height(24.dp)
                                .clickable {
                                    Log.d("ProxyBottomSheet", "Expanding sheet requested")
                                    showFullSheet.value = true
                                    coroutineScope.launch {
                                        try {
                                            sheetState.expand()
                                        } catch (e: Exception) {
                                            Log.e("ProxyBottomSheet", "Error expanding sheet", e)
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(4.dp)
                                    .background(Color.LightGray, RoundedCornerShape(2.dp))
                            )
                        }

                        if (!showFullSheet.value) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 16.dp,
                                        bottom = 56.dp
                                    )
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        AsyncImage(
                                            model = proxy.flagUrl
                                                ?: "https://flagcdn.com/w80/un.png",
                                            contentDescription = "Country Flag",
                                            modifier = Modifier
                                                .size(48.dp)
                                                .padding(end = 8.dp),
                                            onError = {
                                                Log.e(
                                                    "ProxyBottomSheet",
                                                    "Error loading flag image for ${proxy.name}"
                                                )
                                            }
                                        )

                                        Column {
                                            Text(
                                                text = proxy.name,
                                                color = Color.White,
                                                fontWeight = FontWeight.Normal,
                                                fontSize = 18.sp,
                                                lineHeight = 18.sp
                                            )
                                            Text(
                                                text = "${proxy.ip}:${proxy.port} | ${proxy.protocol.uppercase()}",
                                                color = Color.LightGray,
                                                fontSize = 10.sp,
                                                lineHeight = 10.sp
                                            )
                                        }
                                    }

                                    TextButton(
                                        onClick = { selectedProxy.value = null },
                                        contentPadding = PaddingValues(
                                            horizontal = 12.dp,
                                            vertical = 4.dp
                                        ),
                                        modifier = Modifier.defaultMinSize(
                                            minWidth = 1.dp,
                                            minHeight = 1.dp
                                        )
                                    ) {
                                        Text(
                                            "Change",
                                            color = Color(0xFF20D7D0),
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }


                                Spacer(modifier = Modifier.height(16.dp))

                                val isConnected =
                                    connectionState is ProxyRepository.ConnectionState.Connected

                                Button(
                                    onClick = {
                                        coroutineScope.launch {
                                            try {
                                                if (isConnected) {
                                                    proxyViewModel.disconnect()
                                                } else {
                                                    val intent = proxyViewModel.getVpnPrepareIntent()
                                                    if (intent != null) {
                                                        vpnPermissionLauncher.launch(intent)
                                                    } else {
                                                        selectedProxy.value?.let { proxy ->
                                                            // Show loading state immediately
                                                            proxyViewModel.setConnectionState(ProxyRepository.ConnectionState.Connecting)

                                                            // Perform connection in background
                                                            withContext(Dispatchers.IO) {

                                                                proxyViewModel.connect(proxy)
                                                            }
                                                        }
                                                    }
                                                }
                                            } catch (e: Exception) {
                                                Log.e("Connection", "Error", e)
                                                proxyViewModel.setConnectionState(
                                                    ProxyRepository.ConnectionState.Error("Connection failed: ${e.message}")
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .border(
                                            width = if (isConnected) 2.dp else 0.dp,
                                            color = if (isConnected) Color(0xFFFF4444) else Color.Transparent,
                                            shape = RoundedCornerShape(12.dp)
                                        ),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isConnected) Color.Transparent else Color(
                                            0xFF20D7D0
                                        )
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    elevation = ButtonDefaults.buttonElevation(
                                        defaultElevation = 0.dp,
                                        pressedElevation = 0.dp,
                                        disabledElevation = 0.dp
                                    )
                                ) {
                                    val buttonText = when (connectionState) {
                                        ProxyRepository.ConnectionState.Connected -> "Disconnect"
                                        ProxyRepository.ConnectionState.Connecting -> "Connecting..."
                                        ProxyRepository.ConnectionState.Disconnected -> "Connect"
                                        ProxyRepository.ConnectionState.Failed -> "Reconnect"
                                        ProxyRepository.ConnectionState.Idle -> "Connect"
                                        is ProxyRepository.ConnectionState.Error -> "Error"
                                    }
                                    Text(
                                        text = if (isConnected) stringResource(R.string.disconnect) else stringResource(
                                            R.string.connect
                                        ),
                                        color = if (isConnected) Color(0xFFFF4444) else Color.Black,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                            }
                        } else {
                            val isConnected =
                                connectionState is ProxyRepository.ConnectionState.Connected

                            val backgroundColor = Color(0xFF111111)
                            val statusColor = if (isConnected) Color(0xFF00E0C5) else Color.Red
                            val statusText = if (isConnected) "Connected" else "Not Connected"
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .background(backgroundColor)
                                    .padding(20.dp)
                            ) {
                                // Connection Status
                                Text(
                                    text = statusText,
                                    color = statusColor,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )

                                Spacer(Modifier.height(12.dp))

                                // IP and Time (and Upload/Download if connected)
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column {
                                        Text(
                                            "Connection time",
                                            color = Color.Gray,
                                            fontSize = 12.sp
                                        )
                                        Text(
                                            if (isConnected) "01:40:46" else "00:00",
                                            color = Color.White, fontSize = 14.sp
                                        )
                                    }
                                    Column {
                                        Text(
                                            "Your IP address",
                                            color = Color.Gray,
                                            fontSize = 12.sp
                                        )
                                        Text(
                                            if (isConnected) "2001:0db8..." else "127.0.0.1",
                                            color = Color.White, fontSize = 14.sp
                                        )
                                    }
                                }

                                if (isConnected) {
                                    Spacer(Modifier.height(12.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column {
                                            Text("Downloaded", color = Color.Gray, fontSize = 12.sp)
                                            Text("50 MB", color = Color.White, fontSize = 14.sp)
                                        }
                                        Column {
                                            Text("Uploaded", color = Color.Gray, fontSize = 12.sp)
                                            Text("15 GB", color = Color.White, fontSize = 14.sp)
                                        }
                                    }
                                }

                                Spacer(Modifier.height(120.dp))

                                Text("Set Bandwidth Limit", color = Color.White, fontSize = 14.sp)

                                Spacer(Modifier.height(20.dp))


                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        AsyncImage(
                                            model = proxy.flagUrl
                                                ?: "https://flagcdn.com/w80/un.png",
                                            contentDescription = "Country Flag",
                                            modifier = Modifier
                                                .size(48.dp)
                                                .padding(end = 8.dp)
                                        )

                                        Column {
                                            Text(
                                                text = proxy.name,
                                                color = Color.White,
                                                fontWeight = FontWeight.Normal,
                                                fontSize = 18.sp,
                                                lineHeight = 18.sp
                                            )
                                            Text(
                                                text = "${proxy.ip}:${proxy.port} | ${proxy.protocol.uppercase()}",
                                                color = Color.LightGray,
                                                fontSize = 10.sp,
                                                lineHeight = 10.sp
                                            )
                                        }
                                    }

                                    TextButton(
                                        onClick = { selectedProxy.value = null },
                                        contentPadding = PaddingValues(
                                            horizontal = 12.dp,
                                            vertical = 4.dp
                                        ),
                                        modifier = Modifier.defaultMinSize(
                                            minWidth = 1.dp,
                                            minHeight = 1.dp
                                        )
                                    ) {
                                        Text(
                                            "Change",
                                            color = Color(0xFF20D7D0),
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }


                                Spacer(modifier = Modifier.height(16.dp))

                                val isConnected =
                                    connectionState is ProxyRepository.ConnectionState.Connected

                                Button(
                                    onClick = {
                                        coroutineScope.launch {
                                            try {
                                                if (isConnected) {
                                                    proxyViewModel.disconnect()
                                                } else {
                                                    val intent = proxyViewModel.getVpnPrepareIntent()
                                                    if (intent != null) {
                                                        vpnPermissionLauncher.launch(intent)
                                                    } else {
                                                        selectedProxy.value?.let { proxy ->
                                                            // Show loading state immediately
                                                            proxyViewModel.setConnectionState(ProxyRepository.ConnectionState.Connecting)

                                                            // Perform connection in background
                                                            withContext(Dispatchers.IO) {

                                                                proxyViewModel.connect(proxy)
                                                            }
                                                        }
                                                    }
                                                }
                                            } catch (e: Exception) {
                                                Log.e("Connection", "Error", e)
                                                proxyViewModel.setConnectionState(
                                                    ProxyRepository.ConnectionState.Error("Connection failed: ${e.message}")
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .border(
                                            width = if (isConnected) 2.dp else 0.dp,
                                            color = if (isConnected) Color(0xFFFF4444) else Color.Transparent,
                                            shape = RoundedCornerShape(12.dp)
                                        ),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isConnected) Color.Transparent else Color(
                                            0xFF20D7D0
                                        )
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    elevation = ButtonDefaults.buttonElevation(
                                        defaultElevation = 0.dp,
                                        pressedElevation = 0.dp,
                                        disabledElevation = 0.dp
                                    )
                                ) {
                                    val buttonText = when (connectionState) {
                                        ProxyRepository.ConnectionState.Connected -> "Disconnect"
                                        ProxyRepository.ConnectionState.Connecting -> "Connecting..."
                                        ProxyRepository.ConnectionState.Disconnected -> "Connect"
                                        ProxyRepository.ConnectionState.Failed -> "Reconnect"
                                        ProxyRepository.ConnectionState.Idle -> "Connect"
                                        is ProxyRepository.ConnectionState.Error -> "Error"
                                    }
                                    Text(
                                        text = if (isConnected) stringResource(R.string.disconnect) else stringResource(
                                            R.string.connect
                                        ),
                                        color = if (isConnected) Color(0xFFFF4444) else Color.Black,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp
                                    )
                                }
                                Spacer(modifier = Modifier.height(25.dp))

                            }
                        }
                    }
                }
                if (showAlreadyConnectedDialog) {
                    AlertDialog(
                        onDismissRequest = {
                            showAlreadyConnectedDialog = false
                            pendingProxySelection = null
                        },
                        title = { Text(stringResource(R.string.proxy_already_connected)) },
                        text = { Text(stringResource(R.string.disconnect_before_selecting_new)) },
                        confirmButton = {
                            TextButton(onClick = {
                                coroutineScope.launch {
                                    proxyViewModel.disconnect()
                                    showAlreadyConnectedDialog = false
                                    selectedProxy.value = pendingProxySelection
                                    pendingProxySelection = null
                                }
                            }) {
                                Text(stringResource(R.string.disconnect_and_switch))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                showAlreadyConnectedDialog = false
                                pendingProxySelection = null
                            }) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    )
                }

            }
        }
    }
}


    @Composable
    fun LocationCard(
        name: String,
        subtitle: String,
        flagUrl: String,
        isSelected: Boolean,
        isFavorite: Boolean,
        isSelectionMode: Boolean,
        onToggleSelect: () -> Unit,
        onToggleFavorite: () -> Unit,
        onClickProxy: () -> Unit,
        onEdit: () -> Unit,
        onDelete: () -> Unit,
        isDarkMode: Boolean,
    ) {
        val colorScheme = MaterialTheme.colorScheme
        val swipeOffset = remember { Animatable(0f) }
        val maxSwipe = with(LocalDensity.current) { 132.dp.toPx() }
        val scope = rememberCoroutineScope()
        val editBtnBackground = CustomColors.editButtonBackground(isDarkMode)
        val editBtnIconColor = CustomColors.editButtonIcon(isDarkMode)
        val favoriteIconColor = if (isDarkMode) Color.White else Color.Black

        Box(modifier = Modifier.fillMaxWidth().background(colorScheme.background)) {
            Row(modifier = Modifier.matchParentSize(), horizontalArrangement = Arrangement.End) {
                Box(
                    modifier = Modifier.width(66.dp).fillMaxHeight().background(editBtnBackground),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = onEdit,
                        colors = IconButtonDefaults.iconButtonColors(
                            contentColor = editBtnIconColor
                        )
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.pen),
                            contentDescription = "Edit",
                            modifier = Modifier.size(37.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier.width(66.dp).fillMaxHeight().background(Color.Red),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = onDelete,
                        colors = IconButtonDefaults.iconButtonColors(
                            contentColor = colorScheme.onError
                        )
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.icons8_trash_50),
                            contentDescription = "Delete",
                            modifier = Modifier.size(37.dp)
                        )
                    }
                }
            }

            val interactionSource = remember { MutableInteractionSource() }
            val isPressed by interactionSource.collectIsPressedAsState()
            val backgroundColor = when {
                isPressed || isSelected -> if (isDarkMode) Color(0xFF2C2C2C) else Color(0xFFe8faff)
                else -> colorScheme.surface
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = backgroundColor),
                elevation = CardDefaults.cardElevation(0.dp),
                shape = RectangleShape,
                modifier = Modifier
                    .offset { IntOffset(swipeOffset.value.toInt(), 0) }
                    .draggable(
                        orientation = Orientation.Horizontal,
                        state = rememberDraggableState { delta ->
                            val newOffset = (swipeOffset.value + delta).coerceIn(-maxSwipe, 0f)
                            scope.launch { swipeOffset.snapTo(newOffset) }
                        },
                        onDragStopped = {
                            scope.launch {
                                if (swipeOffset.value < -maxSwipe / 2) {
                                    swipeOffset.animateTo(-maxSwipe)
                                } else {
                                    swipeOffset.animateTo(0f)
                                }
                            }
                        }
                    )
                    .fillMaxWidth()
                    .combinedClickable(
                        interactionSource = interactionSource,
                        indication = null, // Remove ripple effect from card
                        onClick = {
                            if (isSelectionMode) onToggleSelect() else onClickProxy()
                        },
                        onLongClick = onToggleSelect
                    )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isSelected) {
                        Box(
                            modifier = Modifier.size(48.dp)
                                .background(Color(0xFF81D4FA), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.icons8_done_50),
                                contentDescription = "Selected",
                                tint = Color.Black,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    } else {
                        AsyncImage(
                            model = flagUrl.ifBlank { "https://flagcdn.com/w80/un.png" },
                            contentDescription = "Flag",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .height(32.dp)
                                .width(42.dp)
                                .clip(RoundedCornerShape(6.dp))
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = name,
                            fontWeight = FontWeight.Normal,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            fontSize = 13.sp,
                            color = colorScheme.onSurface.copy(alpha = 0.6f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = "Favorite",
                        modifier = Modifier
                            .size(24.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onToggleFavorite
                            ),
                        tint = favoriteIconColor
                    )

                }
            }
        }

        Divider(
            modifier = Modifier
                .padding(start = 24.dp)
                .height(1.dp)
                .fillMaxWidth(0.95f),
            color = colorScheme.onSurface.copy(alpha = 0.1f)
        )
    }

val iconSize = 24.dp

@Composable
fun BottomNavigationBar1(navController: NavController) {
    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp.dp
    val iconSize = 22.dp
    val context = LocalContext.current
    val currentDestination = navController.currentBackStackEntryAsState().value?.destination
    val currentRoute = currentDestination?.route ?: navController.graph.startDestinationRoute

    Log.d("BottomNavCheck", "Current Route: $currentRoute")

    val isHomeSelected = currentRoute == "Home" || currentRoute == null
    NavigationBar(
        tonalElevation = 0.dp,
        containerColor = Color.Transparent,
    ) {
        // Home
        NavigationBarItem(

            selected = isHomeSelected,
            onClick = {
                if (!isHomeSelected) {
                    navController.navigate("Home") {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            },
            icon = {
                Icon(
                    painter = painterResource(id = R.drawable.home_menu_grid_one),
                    contentDescription = "Home",
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .size(iconSize)
                        .alpha(if (isHomeSelected) 1f else 0.4f),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            },
            label = {
                Text(
                    text = stringResource(R.string.home),
                    color = MaterialTheme.colorScheme.onSurface.copy(
                        alpha = if (isHomeSelected) 1f else 0.4f
                    )
                )
            },

            alwaysShowLabel = true,
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.onSurface,
                unselectedIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                unselectedTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                indicatorColor = Color.Transparent
            )
        )

        // Logs
        NavigationBarItem(

            selected = currentRoute == "logs",
            onClick = {
                Toast.makeText(
                    context,
                    "Logs feature coming soon",
                    Toast.LENGTH_SHORT
                ).show()
            },
            icon = {
                Icon(
                    painter = painterResource(id = R.drawable.logs_icon_two),
                    contentDescription = "Logs",
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .size(iconSize)
                        .alpha(if (currentRoute == "logs") 1f else 0.4f),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            },
            label = {
                Text(
                    text = stringResource(R.string.logs),
                    color = MaterialTheme.colorScheme.onSurface.copy(
                        alpha = if (currentRoute == "logs") 1f else 0.4f
                    )
                )
            },
            alwaysShowLabel = true,
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.onSurface,
                unselectedIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                unselectedTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                indicatorColor = Color.Transparent
            )
        )

        // Settings
        NavigationBarItem(
            selected = currentRoute == "settingshome",
            onClick = {
                navController.navigate("settingshome") {
                    popUpTo(navController.graph.startDestinationId) {
                        inclusive = false
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = false
                }
            },
            icon = {
                Icon(
                    painter = painterResource(id = R.drawable.settings),
                    contentDescription = "Settings",
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .size(iconSize)
                        .alpha(if (currentRoute == "settingshome") 1f else 0.4f),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            },
            label = {
                Text(
                    text = stringResource(R.string.settings),
                    color = MaterialTheme.colorScheme.onSurface.copy(
                        alpha = if (currentRoute == "settingshome") 1f else 0.4f
                    )
                )
            },
            alwaysShowLabel = true,
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.onSurface,
                unselectedIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                unselectedTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                indicatorColor = Color.Transparent
            )
        )
    }
}


@Composable
fun currentRoute(navController: NavHostController): String? {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    return navBackStackEntry?.destination?.route
}
@Composable
fun BottomNavigationBar2(navController: NavController) {
    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp.dp
    val iconSize = 22.dp
    val context = LocalContext.current
    val currentDestination = navController.currentBackStackEntryAsState().value?.destination
    val currentRoute = currentDestination?.route ?: navController.graph.startDestinationRoute

    NavigationBar(
        tonalElevation = 0.dp,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        // Home (Always Faded)
        NavigationBarItem(
            selected = false,
            onClick = {
                navController.navigate("home") {
                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            },
            icon = {
                Icon(
                    painter = painterResource(id = R.drawable.home_menu_grid_one),
                    contentDescription = "Home",
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .size(iconSize)
                        .alpha(0.4f),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            },
            label = {
                Text(
                    text = stringResource(R.string.home),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                )
            },
            alwaysShowLabel = true,
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                unselectedIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                selectedTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                unselectedTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                indicatorColor = Color.Transparent
            )
        )

        // Logs (Always Faded)
        NavigationBarItem(
            selected = false,
            onClick = {
                Toast.makeText(context, "Logs feature coming soon", Toast.LENGTH_SHORT).show()
            },
            icon = {
                Icon(
                    painter = painterResource(id = R.drawable.logs_icon_two),
                    contentDescription = "Logs",
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .size(iconSize)
                        .alpha(0.4f),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            },
            label = {
                Text(
                    text = stringResource(R.string.logs),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                )
            },
            alwaysShowLabel = true,
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                unselectedIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                selectedTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                unselectedTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                indicatorColor = Color.Transparent
            )
        )

        val isSettingsSelected = currentRoute == "settingshome"
        NavigationBarItem(
            selected = isSettingsSelected,
            onClick = {
                navController.navigate("settingshome") {
                    popUpTo("settingshome") {
                        inclusive = true
                    }
                    launchSingleTop = true
                }
            },
            icon = {
                Icon(
                    painter = painterResource(id = R.drawable.settings),
                    contentDescription = "Settings",
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .size(iconSize),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            },
            label = {
                Text(
                    text = stringResource(R.string.settings),
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            alwaysShowLabel = true,
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.onSurface,
                unselectedIconColor = MaterialTheme.colorScheme.onSurface,
                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                unselectedTextColor = MaterialTheme.colorScheme.onSurface,
                indicatorColor = Color.Transparent
            )
        )
    }
}

@Composable
fun CustomSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onRefresh: () -> Unit,
    snackbarHostState: SnackbarHostState
) {
    val backgroundColor = Color(0xFFE8E8EB)
    val cornerRadius = 12.dp
    val iconSize = 18.dp
    val textColor = Color(0xFF6A6A6E)
    val iconTint = Color(0xFF7A7A7E)

    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(40.dp)
                .background(
                    color = backgroundColor,
                    shape = RoundedCornerShape(cornerRadius)
                ),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.icons8_search_50),
                    contentDescription = "Search Icon",
                    tint = iconTint,
                    modifier = Modifier.size(iconSize)
                )
                Spacer(modifier = Modifier.width(2.dp))
                Box(modifier = Modifier.weight(1f)) {
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = LocalTextStyle.current.copy(
                            color = textColor,
                            fontSize = 14.sp
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { innerTextField ->
                            if (query.isEmpty()) {
                                Text(
                                    "Search",
                                    color = textColor,
                                    fontSize = 16.sp
                                )
                            }
                            innerTextField()
                        }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        IconButton(
            onClick = {
                if (!isRefreshing) {
                    scope.launch {
                        isRefreshing = true
                        snackbarHostState.showSnackbar("Refreshing...")
                        delay(3000L)
                        onRefresh()
                        snackbarHostState.showSnackbar("List updated")
                        isRefreshing = false
                    }
                }
            },
            modifier = Modifier.size(24.dp),
            enabled = !isRefreshing
        ) {
            Icon(
                painter = painterResource(id = R.drawable.icons8_synchronize_50),
                contentDescription = "Refresh",
                tint = if (isRefreshing) Color.LightGray else iconTint,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

