package io.github.cloudjah86.xbulkload.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.cloudjah86.xbulkload.ui.theme.XBulkLoadTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            XBulkLoadTheme {
                AppNavigation()
            }
        }
    }
}

private data class BottomDestination(
    val route: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

private val bottomDestinations = listOf(
    BottomDestination("accounts", "Accounts", Icons.Default.AccountCircle),
    BottomDestination("downloads", "Downloads", Icons.Default.Download),
    BottomDestination("history", "Verlauf", Icons.Default.History),
    BottomDestination("settings", "Einstellungen", Icons.Default.Settings)
)

@Composable
private fun AppNavigation() {
    val navController = rememberNavController()
    val currentEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentEntry?.destination?.route
    val showBottomBar = bottomDestinations.any { it.route == currentRoute }

    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    bottomDestinations.forEach { destination ->
                        NavigationBarItem(
                            selected = currentRoute == destination.route,
                            onClick = {
                                if (currentRoute != destination.route) {
                                    navController.navigate(destination.route) {
                                        popUpTo("accounts") { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = { Icon(destination.icon, contentDescription = destination.label) },
                            label = { Text(destination.label) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = "accounts",
            modifier = Modifier.padding(padding)
        ) {
            composable("accounts") {
                AccountsScreen(
                    onOpenLogin = { navController.navigate("login") },
                    onStartBatchOptions = { handle ->
                        if (handle == null) navController.navigate("batch_options")
                        else navController.navigate("batch_options?handle=$handle")
                    },
                    onResumeBatch = { batchId -> navController.navigate("collector/$batchId") }
                )
            }
            composable("login") {
                LoginScreen(onBack = { navController.popBackStack() })
            }
            composable(
                route = "batch_options?handle={handle}",
                arguments = listOf(
                    navArgument("handle") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { entry ->
                val handle = entry.arguments?.getString("handle")
                BatchOptionsScreen(
                    singleHandle = handle,
                    onBack = { navController.popBackStack() },
                    onBatchStarted = { batchId ->
                        navController.navigate("collector/$batchId") {
                            popUpTo("batch_options?handle={handle}") { inclusive = true }
                        }
                    }
                )
            }
            composable(
                route = "collector/{batchId}",
                arguments = listOf(navArgument("batchId") { type = NavType.LongType })
            ) { entry ->
                val batchId = entry.arguments?.getLong("batchId") ?: 0L
                CollectorScreen(
                    batchId = batchId,
                    onClose = { navController.popBackStack() },
                    onOpenLogin = {
                        navController.navigate("login") {
                            popUpTo("accounts")
                        }
                    },
                    onOpenDownloads = { navController.navigate("downloads") }
                )
            }
            composable("downloads") {
                DownloadsScreen()
            }
            composable("history") {
                HistoryScreen()
            }
            composable("settings") {
                SettingsScreen(onOpenLogin = { navController.navigate("login") })
            }
        }
    }
}

@Suppress("unused")
private fun NavHostController.topLevel(route: String) {
    navigate(route) {
        popUpTo("accounts") { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
