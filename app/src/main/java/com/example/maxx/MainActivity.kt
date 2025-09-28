package com.example.maxx

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.maxx.Screens.settings.DarkModeViewModel
import com.example.maxx.Screens.settings.LanguageViewModel
import com.example.maxx.Screens.settings.SettingsDataStore
import com.example.maxx.Screens.settings.setAppLocale
import com.example.maxx.ViewModel.ProxyViewModel
import com.example.maxx.ktfiles.MaxxTheme
import com.example.maxx.navigation.AppNavigation
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            Log.d("NotifPermission", "Permission result: $isGranted")
            if (isGranted) {
                showToast("Notification permission granted")
            } else {
                showToast("Notification permission denied")
            }
        }

    override fun attachBaseContext(newBase: Context) {
        val languageCode = runBlocking {
            SettingsDataStore(newBase).languageFlow.first()
        }
        val updatedContext = setAppLocale(newBase, languageCode)
        super.attachBaseContext(updatedContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Log.d("NotifPermission", "onCreate triggered")
        Log.d("NotifPermission", "API Level: ${Build.VERSION.SDK_INT}")

        // Request Notification Permission for Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                Log.d("NotifPermission", "Android 13+ detected, permission not granted")
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            } else {
                Log.d("NotifPermission", "Permission already granted")
            }
        } else {
            Log.d("NotifPermission", "Android version < 13, permission not needed")
        }

        setContent {
            val proxyViewModel: ProxyViewModel = viewModel()
            val darkModeViewModel: DarkModeViewModel = viewModel()
            val isDarkMode by darkModeViewModel.darkMode.collectAsState()
            val languageViewModel: LanguageViewModel = viewModel()
            val shouldRecreate by languageViewModel.shouldRecreate.collectAsState()

            MaxxTheme(darkTheme = isDarkMode) {
                if (shouldRecreate) {
                    LaunchedEffect(Unit) {
                        languageViewModel.acknowledgeRecreate()
                        this@MainActivity.recreate()
                    }
                }

//                // Test proxy when activity starts
//                LaunchedEffect(Unit) {
//                    proxyViewModel.testProxyConnection(
//                        proxyHost = "216.68.128.121",
//                        proxyPort = 4145,
//                        testUrl = "http://www.google.com"
//                    )
//                }

                AppNavigation(
                    isDarkMode = isDarkMode,
                    toggleTheme = { darkModeViewModel.toggleDarkMode() },
                    onResetLanguage = {
                        languageViewModel.resetLanguageToDefault()
                    }
                )
            }
        }
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}





@Composable
fun Greeting(name: String, modifier: Modifier = Modifier) {
    Text(
        text = "Hello $name!",
        modifier = modifier
    )
}

