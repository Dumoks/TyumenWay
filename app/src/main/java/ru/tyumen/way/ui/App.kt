package ru.tyumen.way.ui

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import ru.tyumen.way.di.AppContainer
import ru.tyumen.way.ui.map.MapHomeScreen
import ru.tyumen.way.ui.settings.SettingsScreen

/**
 * Корневой NavHost приложения. Главный экран — карта с карточками остановок и
 * маршрутов в нижней шторке; настройки открываются отдельным пунктом навигации.
 */
@Composable
fun TyumenWayAppRoot(container: AppContainer) {
    val navController = rememberNavController()

    TravelHost { AppNavigation(container, navController) }
}

@Composable
private fun AppNavigation(container: AppContainer, navController: androidx.navigation.NavHostController) {
    NavHost(
        navController = navController,
        startDestination = MapHomeRoute,
    ) {
        composable<MapHomeRoute> {
            MapHomeScreen(
                container = container,
                onOpenSettings = { navController.navigate(SettingsRoute) },
            )
        }
        composable<SettingsRoute> {
            SettingsScreen(
                container = container,
                onBack = { navController.navigateUp() },
            )
        }
    }
}
