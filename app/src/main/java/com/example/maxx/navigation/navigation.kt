package com.example.maxx.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.maxx.Screens.AddProxyScreen
import com.example.maxx.Screens.settings.AppSettingsScreen
import com.example.maxx.Screens.settings.GetProScreen
import com.example.maxx.Screens.settings.ProxySettingsScreen
import com.example.maxx.Screens.settings.SettingsScreen
import com.example.maxx.Screens.settings.settingsmainscreen
import com.example.maxx.ViewModel.ProxyViewModel
import com.example.maxx.ui.LocationSelectionScreen
import androidx.navigation.NavType
import androidx.navigation.navArgument


@Composable
fun AppNavigation(
    isDarkMode: Boolean,
    toggleTheme: () -> Unit,
    onResetLanguage: () -> Unit,
) {
    val proxyViewModel: ProxyViewModel = hiltViewModel()
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = "Home") {

        composable("Home") {
            LocationSelectionScreen(
                navController = navController,
                isDarkMode = isDarkMode,
                toggleTheme = toggleTheme,
            )
        }

        composable("applicationscreen") {
            SettingsScreen(
                navController = navController,
                isDarkMode = isDarkMode,
                toggleTheme = toggleTheme
            )
        }
        composable("settingshome") {
            settingsmainscreen(
                navController,
                isDarkMode = isDarkMode,
                toggleTheme = toggleTheme
            )
        }
        composable("AppSettingsScreen") {
            AppSettingsScreen(
                navController,
                isDarkMode = isDarkMode,
                toggleTheme = toggleTheme
            )
        }
        composable("ProxySettingsScreen") {
            ProxySettingsScreen(
                navController,
                isDarkMode = isDarkMode,
                toggleTheme = toggleTheme,
                onResetLanguage
            )
        }

        composable("getpro") {
            GetProScreen(
                navController
            )
        }
        composable(
            route = "addProxy?proxyId={proxyId}",
            arguments = listOf(navArgument("proxyId") {
                type = NavType.IntType
                defaultValue = -1 // Means "new"
            })
        ) { backStackEntry ->

            val proxyId = backStackEntry.arguments?.getInt("proxyId") ?: -1
            val proxies by proxyViewModel.allProxies.collectAsState()
            val proxyToEdit = if (proxyId != -1) {
                proxies.find { it.id == proxyId }
            } else null

            AddProxyScreen(
                navController = navController,
                proxy = proxyToEdit
            )
        }


    }
}