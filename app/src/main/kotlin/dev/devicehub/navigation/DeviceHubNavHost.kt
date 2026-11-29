package dev.devicehub.navigation

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.devicehub.core.designsystem.DevIcons
import dev.devicehub.feature.automations.AutomationsScreen
import dev.devicehub.feature.dashboard.DashboardScreen
import dev.devicehub.feature.devices.DeviceDetailScreen
import dev.devicehub.feature.devices.DevicesScreen
import dev.devicehub.feature.diagnostics.DiagnosticsScreen
import dev.devicehub.feature.remote.RemoteScreen
import dev.devicehub.feature.settings.SettingsScreen

object Routes {
    const val DASHBOARD = "dashboard"
    const val DEVICES = "devices"
    const val NETWORK = "network"
    const val AUTOMATIONS = "automations"
    const val SETTINGS = "settings"
    const val DEVICE_DETAIL = "device/{deviceId}"
    const val REMOTE = "remote/{deviceId}"

    fun deviceDetail(deviceId: String) = "device/$deviceId"
    fun remote(deviceId: String) = "remote/$deviceId"
}

private data class Tab(
    val route: String,
    val label: String,
    val icon: @Composable () -> Painter,
)

@Composable
fun DeviceHubApp(
    navController: NavHostController = rememberNavController(),
) {
    val tabs = listOf(
        Tab(Routes.DASHBOARD, "Accueil") { DevIcons.dashboard },
        Tab(Routes.DEVICES, "Appareils") { DevIcons.devices },
        Tab(Routes.NETWORK, "Réseau") { DevIcons.network },
        Tab(Routes.AUTOMATIONS, "Règles") { DevIcons.automations },
        Tab(Routes.SETTINGS, "Réglages") { DevIcons.settings },
    )

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { }

    val requestPermissions: () -> Unit = {
        val permissions = buildList {
            add(Manifest.permission.POST_NOTIFICATIONS)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
        }
        permissionLauncher.launch(permissions.toTypedArray())
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
            ) {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = { navController.navigateToTab(tab.route) },
                        icon = { Icon(tab.icon(), contentDescription = tab.label) },
                        label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.DASHBOARD,
            modifier = Modifier.padding(padding),
        ) {
            composable(Routes.DASHBOARD) {
                DashboardScreen(
                    onOpenDevice = { navController.navigate(Routes.deviceDetail(it)) },
                    onOpenDevices = { navController.navigateToTab(Routes.DEVICES) },
                    onOpenNetwork = { navController.navigateToTab(Routes.NETWORK) },
                    onOpenSettings = { navController.navigateToTab(Routes.SETTINGS) },
                )
            }
            composable(Routes.DEVICES) {
                DevicesScreen(
                    onOpenDevice = { navController.navigate(Routes.deviceDetail(it)) },
                )
            }
            composable(Routes.DEVICE_DETAIL) {
                DeviceDetailScreen(
                    onBack = { navController.popBackStack() },
                    onOpenRemote = { navController.navigate(Routes.remote(it)) },
                )
            }
            composable(Routes.REMOTE) {
                RemoteScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.NETWORK) { DiagnosticsScreen() }
            composable(Routes.AUTOMATIONS) { AutomationsScreen() }
            composable(Routes.SETTINGS) {
                SettingsScreen(onRequestPermissions = requestPermissions)
            }
        }
    }
}

private fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
