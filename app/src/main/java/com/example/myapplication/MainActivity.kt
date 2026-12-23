package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.service.quicksettings.TileService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.myapplication.service.LogServerService
import com.example.myapplication.service.LogServerTileService
import com.example.myapplication.ui.auth.AuthViewModel
import com.example.myapplication.ui.auth.AuthViewModelFactory
import com.example.myapplication.ui.auth.LoginScreen
import com.example.myapplication.ui.logs.AddEditLogScreen
import com.example.myapplication.ui.logs.LogListScreen
import com.example.myapplication.ui.logs.LogViewModel
import com.example.myapplication.ui.logs.LogViewModelFactory
import com.example.myapplication.ui.logs.ServerToolsScreen
import com.example.myapplication.ui.stats.StatsScreen
import com.example.myapplication.ui.stats.StatsViewModel
import com.example.myapplication.ui.stats.StatsViewModelFactory
import com.example.myapplication.ui.theme.ObsidianAccent
import com.example.myapplication.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {

    private val logViewModel: LogViewModel by viewModels {
        val app = application as LogApplication
        LogViewModelFactory(app.repository, app.userManager)
    }

    private val statsViewModel: StatsViewModel by viewModels {
        val app = application as LogApplication
        StatsViewModelFactory(app.repository, app.userManager)
    }

    private val authViewModel: AuthViewModel by viewModels {
        val app = application as LogApplication
        AuthViewModelFactory(app.userManager, app.databaseManager)
    }

    private var openServerToolsFromTile by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleTileIntent(intent)
        setContent {
            val accentTheme by logViewModel.accentTheme.collectAsState()
            MyApplicationTheme(darkTheme = true, accent = accentTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    LogManagerApp(
                        logViewModel = logViewModel,
                        statsViewModel = statsViewModel,
                        authViewModel = authViewModel,
                        accentTheme = accentTheme,
                        openServerToolsFromTile = openServerToolsFromTile,
                        onConsumedTileNav = { openServerToolsFromTile = false }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTileIntent(intent)
    }

    private fun handleTileIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(LogServerTileService.EXTRA_START_SERVER_FROM_TILE, false)) {
            intent.removeExtra(LogServerTileService.EXTRA_START_SERVER_FROM_TILE)
            if (!LogServerService.isRunning) {
                val startIntent = Intent(this, LogServerService::class.java).apply {
                    action = LogServerService.ACTION_START
                }
                ContextCompat.startForegroundService(this, startIntent)
            }
        }
        if (intent.action == TileService.ACTION_QS_TILE_PREFERENCES) {
            openServerToolsFromTile = true
        }
    }
}

@Composable
fun LogManagerApp(
    logViewModel: LogViewModel,
    statsViewModel: StatsViewModel,
    authViewModel: AuthViewModel,
    accentTheme: ObsidianAccent,
    openServerToolsFromTile: Boolean = false,
    onConsumedTileNav: () -> Unit = {}
) {
    val navController = rememberNavController()
    val userId by authViewModel.loggedInUserId.collectAsState()
    val loading by authViewModel.loading.collectAsState()

    LaunchedEffect(userId) {
        if (userId == null) {
            navController.navigate("login") {
                popUpTo(0) { inclusive = true }
            }
        } else if (navController.currentDestination?.route == "login") {
            navController.navigate("logs") {
                popUpTo("login") { inclusive = true }
            }
        }
    }

    LaunchedEffect(userId, openServerToolsFromTile) {
        if (userId != null && openServerToolsFromTile) {
            onConsumedTileNav()
            navController.navigate("server_tools") {
                launchSingleTop = true
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = if (userId == null) "login" else "logs"
        ) {
            composable("login") {
                LoginScreen(
                    viewModel = authViewModel,
                    accent = accentTheme,
                    onLoginSuccess = {
                        navController.navigate("logs") {
                            popUpTo("login") { inclusive = true }
                        }
                    }
                )
            }
            composable("logs") {
                LogListScreen(
                    viewModel = logViewModel,
                    onToolsClick = { navController.navigate("server_tools") }
                )
            }
            composable("server_tools") {
                ServerToolsScreen(
                    viewModel = logViewModel,
                    onBack = { navController.popBackStack() },
                    onStatsClick = { navController.navigate("stats") }
                )
            }
            composable("add_log") {
                AddEditLogScreen(
                    viewModel = logViewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(
                route = "edit_log/{logId}",
                arguments = listOf(navArgument("logId") { type = NavType.StringType })
            ) { backStackEntry ->
                val logId = backStackEntry.arguments?.getString("logId")
                AddEditLogScreen(
                    viewModel = logViewModel,
                    logId = logId,
                    onBack = { navController.popBackStack() }
                )
            }
            composable("stats") {
                StatsScreen(
                    viewModel = statsViewModel,
                    onBack = { navController.popBackStack() }
                )
            }
        }

        if (loading) {
            Dialog(onDismissRequest = {}) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            "Please wait...",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
