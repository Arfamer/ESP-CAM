package com.ancher.vision.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.ancher.vision.ui.screen.main.MainScreen
import com.ancher.vision.ui.screen.settings.SettingsScreen
import com.ancher.vision.ui.screen.stream.StreamScreen

sealed class Screen(val route: String) {
    data object Main     : Screen("main")
    data object Stream   : Screen("stream")
    data object Settings : Screen("settings")
}

@Composable
fun AppNavGraph(navController: NavHostController) {
    NavHost(
        navController = navController,
        startDestination = Screen.Stream.route
    ) {
        composable(Screen.Main.route) {
            MainScreen(
                onNavigateToStream   = { navController.navigate(Screen.Stream.route) },
                onNavigateToSettings = { navController.navigate(Screen.Settings.route) }
            )
        }
        composable(Screen.Stream.route) {
            StreamScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.Settings.route) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
