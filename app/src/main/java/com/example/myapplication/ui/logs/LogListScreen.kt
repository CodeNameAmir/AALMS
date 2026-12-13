package com.example.myapplication.ui.logs

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.myapplication.data.LogWithCategory
import com.example.myapplication.data.UserManager
import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.model.User
import com.example.myapplication.data.supabase.SupabaseConnectionStatus
import com.example.myapplication.data.supabase.SupabaseManager
import com.example.myapplication.service.LogServerService
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogListScreen(
    viewModel: LogViewModel,
    onAddLogClick: () -> Unit,
    onLogClick: (LogWithCategory) -> Unit,
    onStatsClick: () -> Unit
) {
    val logs by viewModel.filteredLogs.collectAsState()
    val categories by viewModel.allCategories.collectAsState()
    val tags by viewModel.allTags.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val selectedTagId by viewModel.selectedTagId.collectAsState()
    val selectedCategoryId by viewModel.selectedCategoryId.collectAsState()
    val filterPinned by viewModel.filterPinned.collectAsState()
    val filterHasFile by viewModel.filterHasFile.collectAsState()

    val context = LocalContext.current
    val databaseMode by viewModel.databaseMode.collectAsState()
    val supabaseConnectionStatus by viewModel.supabaseConnectionStatus.collectAsState()
    val supabaseError by viewModel.supabaseError.collectAsState()
    val isSwitchingDatabase by viewModel.isSwitchingDatabase.collectAsState()
    val databaseSwitchError by viewModel.databaseSwitchError.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val toastState by viewModel.toastState.collectAsState()
    val currentUsername by viewModel.currentUsername.collectAsState()
    val mustChangePassword by viewModel.mustChangePassword.collectAsState()
    val isAdmin by viewModel.isAdmin.collectAsState()
    val adminUsers by viewModel.adminUsers.collectAsState()
    var showDatabaseDialog by remember { mutableStateOf(false) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showAdminUsersDialog by remember { mutableStateOf(false) }

    LaunchedEffect(toastState?.id) {
        if (toastState != null) {
            kotlinx.coroutines.delay(2600L)
            viewModel.dismissToast()
        }
    }

    val serverPort by viewModel.serverPort.collectAsState()
    val isServerRunning by LogServerService.isRunningFlow.collectAsState()
    val activeServerPort by LogServerService.activePortFlow.collectAsState()
    val serverError by LogServerService.serverErrorFlow.collectAsState()
    var showServerPortDialog by remember { mutableStateOf(false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var showDeleteCategoryDialog by remember { mutableStateOf(false) }
    var showAddTagDialog by remember { mutableStateOf(false) }
    var showDeleteTagDialog by remember { mutableStateOf(false) }
    var logToDelete by remember { mutableStateOf<LogEntry?>(null) }

    LaunchedEffect(serverError) {
        serverError?.let { err ->
            viewModel.showToast(err, isError = true)
            LogServerService.clearServerError()
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { viewModel.exportLogs(context, it, "json") }
    }
    val exportCsvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let { viewModel.exportLogs(context, it, "csv") }
    }
    val importJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importLogs(context, it, "json") }
    }
    val importCsvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importLogs(context, it, "csv") }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            startServer(context, serverPort)
        }
    }

    fun toggleServer() {
        if (isServerRunning) {
            stopServer(context)
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    return
                }
            }
            startServer(context, serverPort)
        }
    }

    if (showServerPortDialog) {
        ServerPortDialog(
            currentPort = serverPort,
            isServerRunning = isServerRunning,
            activePort = activeServerPort,
            onDismiss = { showServerPortDialog = false },
            onConfirm = { newPort ->
                showServerPortDialog = false
                viewModel.updateServerPort(newPort) { savedPort ->
                    if (isServerRunning) {
                        restartServer(context, savedPort)
                        viewModel.showToast("Server restarted on port $savedPort")
                    } else {
                        viewModel.showToast("Server port set to $savedPort")
                    }
                }
            }
        )
    }

    if (showAddCategoryDialog) {
        AddCategoryDialog(
            onDismiss = { showAddCategoryDialog = false },
            onConfirm = { name, color ->
                viewModel.insertCategory(Category(name = name, color = color))
                showAddCategoryDialog = false
            }
        )
    }

    if (showDeleteCategoryDialog) {
        DeleteCategoryDialog(
            categories = categories,
            onDismiss = { showDeleteCategoryDialog = false },
            onConfirm = { category ->
                viewModel.deleteCategory(category)
                showDeleteCategoryDialog = false
            }
        )
    }

    if (showAddTagDialog) {
        AddTagDialog(
            onDismiss = { showAddTagDialog = false },
            onConfirm = { name, color ->
                viewModel.insertTag(Tag(name = name, color = color))
                showAddTagDialog = false
            }
        )
    }

    if (showDeleteTagDialog) {
        DeleteTagDialog(
            tags = tags,
            onDismiss = { showDeleteTagDialog = false },
            onConfirm = { tag ->
                viewModel.deleteTag(tag)
                showDeleteTagDialog = false
            }
        )
    }

    if (mustChangePassword || showChangePasswordDialog) {
        ChangePasswordDialog(
            forced = mustChangePassword,
            minPasswordLength = if (databaseMode == DatabaseMode.SUPABASE) 6 else 4,
            onDismiss = {
                if (!mustChangePassword) showChangePasswordDialog = false
            },
            onConfirm = { currentPw, newPw, onError ->
                viewModel.changePassword(currentPw, newPw) { ok, err ->
                    if (ok) {
                        showChangePasswordDialog = false
                        Toast.makeText(context, "Password updated successfully", Toast.LENGTH_SHORT).show()
                    } else {
                        onError(err ?: "Failed to update password")
                    }
                }
            },
            onLogout = {
                showChangePasswordDialog = false
                viewModel.logout()
            }
        )
    }

    if (showAdminUsersDialog && isAdmin) {
        AdminUsersDialog(
            users = adminUsers,
            databaseMode = databaseMode,
            onDismiss = { showAdminUsersDialog = false },
            onRefresh = { viewModel.loadAdminUsers() },
            onCreateUser = { newUsername, newPassword, requireChange, onDone ->
                viewModel.createUserAsAdmin(newUsername, newPassword, requireChange) { ok, err ->
                    if (ok) {
                        Toast.makeText(context, "User \"$newUsername\" created", Toast.LENGTH_SHORT).show()
                    }
                    onDone(ok, err)
                }
            }
        )
    }

    if (logToDelete != null) {
        AlertDialog(
            onDismissRequest = { logToDelete = null },
            title = { Text("Delete Log", fontWeight = FontWeight.Bold) },
            text = { Text("Are you sure you want to delete this log entry? This action cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        logToDelete?.let { viewModel.deleteLog(it) }
                        logToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { logToDelete = null }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (showDatabaseDialog) {
        val supabaseConfigured = remember { SupabaseManager.isConfigured() }
        LaunchedEffect(showDatabaseDialog) {
            viewModel.clearDatabaseSwitchError()
            viewModel.checkSupabaseConnection()
        }

        val selectSupabase: () -> Unit = {
            if (!isSwitchingDatabase) {
                viewModel.switchDatabaseMode(DatabaseMode.SUPABASE) { ok, err ->
                    if (ok) {
                        showDatabaseDialog = false
                        Toast.makeText(context, "Connected to Supabase Cloud", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, err ?: "Cannot connect to Supabase", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        val selectLocal: () -> Unit = {
            if (!isSwitchingDatabase) {
                viewModel.switchDatabaseMode(DatabaseMode.LOCAL) { ok, _ ->
                    if (ok) showDatabaseDialog = false
                }
            }
        }

        val isSupabaseConnected = supabaseConnectionStatus is SupabaseConnectionStatus.Connected

        AlertDialog(
            onDismissRequest = {
                if (!isSwitchingDatabase) showDatabaseDialog = false
            },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = when {
                            databaseMode != DatabaseMode.SUPABASE -> Icons.Default.PhoneAndroid
                            isSupabaseConnected -> Icons.Default.CloudDone
                            else -> Icons.Default.CloudOff
                        },
                        contentDescription = null,
                        tint = when {
                            databaseMode != DatabaseMode.SUPABASE -> MaterialTheme.colorScheme.primary
                            isSupabaseConnected -> Color(0xFF3ECF8E)
                            else -> MaterialTheme.colorScheme.error
                        },
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Select Database Source", color = MaterialTheme.colorScheme.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Choose whether to store and query logs in local SQLite or Supabase Cloud (PostgreSQL).",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )

                    // Option 1: Local
                    Card(
                        onClick = selectLocal,
                        colors = CardDefaults.cardColors(
                            containerColor = if (databaseMode == DatabaseMode.LOCAL)
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            else MaterialTheme.colorScheme.surfaceVariant
                        ),
                        border = BorderStroke(
                            1.5.dp,
                            if (databaseMode == DatabaseMode.LOCAL) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().testTag("select_local_db_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = databaseMode == DatabaseMode.LOCAL,
                                onClick = selectLocal
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text("Local Database (SQLite)", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
                                Text("Stored on device (Room) • Offline", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    // Option 2: Supabase
                    val (statusDesc, statusColor) = when (val st = supabaseConnectionStatus) {
                        is SupabaseConnectionStatus.Checking ->
                            "Checking Supabase connection..." to MaterialTheme.colorScheme.primary
                        is SupabaseConnectionStatus.Connected ->
                            "Connected • User: ${st.username ?: currentUsername ?: "active"}" to Color(0xFF3ECF8E)
                        is SupabaseConnectionStatus.Disconnected ->
                            st.message to MaterialTheme.colorScheme.error
                        is SupabaseConnectionStatus.SessionRequired ->
                            st.message to MaterialTheme.colorScheme.error
                        is SupabaseConnectionStatus.NotConfigured ->
                            st.message to MaterialTheme.colorScheme.error
                        is SupabaseConnectionStatus.Idle -> {
                            if (supabaseConfigured) {
                                "Checking Supabase connection..." to MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                "Set SUPABASE_KEY in Secrets panel" to MaterialTheme.colorScheme.error
                            }
                        }
                    }

                    Card(
                        onClick = selectSupabase,
                        colors = CardDefaults.cardColors(
                            containerColor = if (databaseMode == DatabaseMode.SUPABASE)
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surfaceVariant
                        ),
                        border = BorderStroke(
                            1.5.dp,
                            if (databaseMode == DatabaseMode.SUPABASE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().testTag("select_supabase_db_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isSwitchingDatabase || supabaseConnectionStatus is SupabaseConnectionStatus.Checking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp).padding(2.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                RadioButton(
                                    selected = databaseMode == DatabaseMode.SUPABASE,
                                    onClick = selectSupabase,
                                    colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.primary)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Supabase Cloud (PostgreSQL)", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
                                Text(
                                    statusDesc,
                                    fontSize = 11.sp,
                                    color = statusColor
                                )
                            }
                        }
                    }

                    if (!databaseSwitchError.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = databaseSwitchError ?: "",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                TextButton(
                                    onClick = { viewModel.checkSupabaseConnection() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.align(Alignment.End)
                                ) {
                                    Text("Retry Check", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    Text("Database Sync Actions:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.syncLocalToSupabase(context)
                                showDatabaseDialog = false
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.primary
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                        ) {
                            Text("Local ➔ Cloud", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                viewModel.syncSupabaseToLocal(context)
                                showDatabaseDialog = false
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.primary
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                        ) {
                            Text("Cloud ➔ Local", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showDatabaseDialog = false },
                    enabled = !isSwitchingDatabase
                ) {
                    Text("Done", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "LOG SERVER",
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.5.sp,
                            fontSize = 16.sp
                        )
                        if (isServerRunning) {
                            val ip = LogServerService.getLocalIpAddress() ?: "0.0.0.0"
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { showServerPortDialog = true }
                                    .padding(vertical = 2.dp)
                                    .testTag("server_address_badge")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF22C55E))
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "$ip:$activeServerPort",
                                    fontSize = 11.sp,
                                    color = Color(0xFF86EFAC),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                },
                actions = {
                    FilledTonalIconButton(
                        onClick = { toggleServer() },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (isServerRunning) Color(0xFFEF4444).copy(alpha = 0.2f) else Color(0xFF22C55E).copy(alpha = 0.2f)
                        ),
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("toggle_server_button")
                    ) {
                        Icon(
                            if (isServerRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = "Toggle Server",
                            tint = if (isServerRunning) Color(0xFFF87171) else Color(0xFF4ADE80),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    var menuExpanded by remember { mutableStateOf(false) }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.testTag("main_menu_button")
                        ) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            when {
                                                databaseMode != DatabaseMode.SUPABASE -> Icons.Default.PhoneAndroid
                                                supabaseError != null -> Icons.Default.CloudOff
                                                else -> Icons.Default.CloudDone
                                            },
                                            contentDescription = null,
                                            tint = when {
                                                databaseMode != DatabaseMode.SUPABASE -> MaterialTheme.colorScheme.onSurfaceVariant
                                                supabaseError != null -> MaterialTheme.colorScheme.error
                                                else -> Color(0xFF3ECF8E)
                                            },
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            if (databaseMode == DatabaseMode.SUPABASE) {
                                                if (supabaseError != null) "Database: Supabase (Offline)" else "Database: Supabase"
                                            } else {
                                                "Database: Local"
                                            },
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                },
                                onClick = {
                                    menuExpanded = false
                                    showDatabaseDialog = true
                                }
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            DropdownMenuItem(
                                text = { Text("Statistics", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    onStatsClick()
                                }
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            DropdownMenuItem(
                                text = { Text(if (isServerRunning) "Stop Server" else "Start Server", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    toggleServer()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Default.SettingsEthernet,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Server Port ($serverPort)", color = MaterialTheme.colorScheme.onSurface)
                                    }
                                },
                                onClick = {
                                    menuExpanded = false
                                    showServerPortDialog = true
                                },
                                modifier = Modifier.testTag("menu_server_port")
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            DropdownMenuItem(
                                text = { Text("Add Category", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    showAddCategoryDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete Category", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    showDeleteCategoryDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Add Tag", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    showAddTagDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete Tag", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    showDeleteTagDialog = true
                                }
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            DropdownMenuItem(
                                text = { Text("Import JSON", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    importJsonLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Import CSV", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    importCsvLauncher.launch(
                                        arrayOf(
                                            "text/csv",
                                            "text/comma-separated-values",
                                            "application/csv",
                                            "application/vnd.ms-excel",
                                            "application/octet-stream",
                                            "*/*"
                                        )
                                    )
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Export JSON", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    exportJsonLauncher.launch("logs_${System.currentTimeMillis()}.json")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Export CSV", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    exportCsvLauncher.launch("logs_${System.currentTimeMillis()}.csv")
                                }
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            if (isAdmin) {
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                Icons.Default.ManageAccounts,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Manage Users (Admin)", color = MaterialTheme.colorScheme.onSurface)
                                        }
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        viewModel.loadAdminUsers()
                                        showAdminUsersDialog = true
                                    },
                                    modifier = Modifier.testTag("menu_manage_users")
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Change Password", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    showChangePasswordDialog = true
                                },
                                modifier = Modifier.testTag("menu_change_password")
                            )
                            DropdownMenuItem(
                                text = { Text("Logout", color = MaterialTheme.colorScheme.error) },
                                onClick = {
                                    menuExpanded = false
                                    viewModel.logout()
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddLogClick,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("add_log_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Log")
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            Column(
                modifier = Modifier.fillMaxSize()
            ) {
                FilterSection(
                    searchQuery = searchQuery,
                    onSearchChange = viewModel::onSearchQueryChanged,
                    tags = tags,
                    selectedTagId = selectedTagId,
                    onTagChange = viewModel::onTagSelected,
                    categories = categories,
                    selectedCategoryId = selectedCategoryId,
                    onCategoryChange = viewModel::onCategorySelected,
                    filterPinned = filterPinned,
                    onFilterPinnedChange = viewModel::onFilterPinnedChanged,
                    filterHasFile = filterHasFile,
                    onFilterHasFileChange = viewModel::onFilterHasFileChanged,
                    onClearFilters = viewModel::clearFilters
                )

                if (databaseMode == DatabaseMode.SUPABASE && !supabaseError.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("supabase_error_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.CloudOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Supabase Connection Error",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            Text(
                                text = supabaseError ?: "",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { viewModel.retrySupabaseLoad() },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("supabase_retry_button")
                                ) {
                                    Text("Retry", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { viewModel.switchDatabaseMode(DatabaseMode.LOCAL) },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("supabase_switch_local_button")
                                ) {
                                    Text("Switch to Local", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = { viewModel.refreshLogs(manual = true) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("logs_pull_to_refresh")
                ) {
                    if (logs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                val isSupabaseOffline = databaseMode == DatabaseMode.SUPABASE && !supabaseError.isNullOrBlank()
                                Surface(
                                    modifier = Modifier.size(64.dp),
                                    shape = CircleShape,
                                    color = if (isSupabaseOffline) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSupabaseOffline) MaterialTheme.colorScheme.error.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline
                                    )
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isSupabaseOffline) Icons.Default.CloudOff else Icons.Default.FilterListOff,
                                            contentDescription = null,
                                            tint = if (isSupabaseOffline) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = when {
                                        isSupabaseOffline -> "Cannot load logs from Supabase"
                                        searchQuery.isNotEmpty() || selectedTagId.isNotEmpty() || selectedCategoryId.isNotEmpty() ->
                                            "No matching logs found"
                                        else -> "No logs in this database yet"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 15.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = when {
                                        isSupabaseOffline -> supabaseError ?: "Check your internet connection and try again."
                                        searchQuery.isNotEmpty() || selectedTagId.isNotEmpty() || selectedCategoryId.isNotEmpty() ->
                                            "Try resetting your search query, tag, or category filters"
                                        else -> "Tap the + button below or pull down to refresh"
                                    },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 88.dp)
                        ) {
                            items(logs, key = { it.log.id }) { logWithCat ->
                                LogItem(
                                    logWithCat = logWithCat,
                                    onLogClick = { onLogClick(logWithCat) },
                                    onPinClick = { viewModel.togglePin(logWithCat.log.id) },
                                    onTagClick = { tagId ->
                                        viewModel.onTagSelected(if (selectedTagId == tagId) "" else tagId)
                                    },
                                    onEditClick = { onLogClick(logWithCat) },
                                    onCopyClick = { viewModel.showToast("Log copied") },
                                    onDeleteClick = { logToDelete = logWithCat.log },
                                    onDownloadClick = { path ->
                                        val file = File(path)
                                        if (file.exists()) {
                                            try {
                                                val name = file.name
                                                val originalName = try {
                                                    val parts = name.split("_")
                                                    if (parts.size >= 3) {
                                                        name.substringAfter(parts[1] + "_")
                                                    } else name
                                                } catch (e: Exception) { name }

                                                val resolver = context.contentResolver
                                                val contentValues = ContentValues().apply {
                                                    put(MediaStore.MediaColumns.DISPLAY_NAME, originalName)
                                                    put(MediaStore.MediaColumns.MIME_TYPE, resolver.getType(android.net.Uri.fromFile(file)) ?: "application/octet-stream")
                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                                                    }
                                                }
                                                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                    resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                                                } else {
                                                    val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                                                    val destFile = File(downloadDir, originalName)
                                                    file.inputStream().use { input -> destFile.outputStream().use { output -> input.copyTo(output) } }
                                                    null
                                                }

                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri != null) {
                                                    resolver.openOutputStream(uri)?.use { output ->
                                                        file.inputStream().use { input -> input.copyTo(output) }
                                                    }
                                                }
                                                viewModel.showToast("Saved $originalName")
                                            } catch (e: Exception) {
                                                viewModel.showToast("Download failed: ${e.message}", isError = true)
                                            }
                                        }
                                    }
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), thickness = 0.5.dp)
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = toastState != null,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 88.dp)
            ) {
                toastState?.let { toast ->
                    FloatingToastPill(
                        toast = toast,
                        onDismiss = { viewModel.dismissToast() }
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingToastPill(
    toast: UiToast,
    onDismiss: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bgColor = when {
        toast.isError && isDark -> Color(0xFF261217)
        toast.isError -> Color(0xFFFEF2F2)
        isDark -> Color(0xFF10201A)
        else -> Color(0xFFECFDF5)
    }
    val borderColor = when {
        toast.isError && isDark -> Color(0xFFEF4444).copy(alpha = 0.5f)
        toast.isError -> Color(0xFFDC2626).copy(alpha = 0.45f)
        isDark -> Color(0xFF10B981).copy(alpha = 0.45f)
        else -> Color(0xFF059669).copy(alpha = 0.45f)
    }
    val textColor = when {
        toast.isError && isDark -> Color(0xFFFCA5A5)
        toast.isError -> Color(0xFF991B1B)
        isDark -> Color(0xFFA7F3D0)
        else -> Color(0xFF065F46)
    }

    Surface(
        onClick = onDismiss,
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 6.dp,
        modifier = Modifier.testTag("floating_toast_pill")
    ) {
        Text(
            text = toast.message,
            color = textColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
        )
    }
}

private fun startServer(context: android.content.Context, port: Int) {
    val intent = Intent(context, LogServerService::class.java).apply {
        action = LogServerService.ACTION_START
        putExtra(LogServerService.EXTRA_PORT, port)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        context.startForegroundService(intent)
    } else {
        context.startService(intent)
    }
}

private fun restartServer(context: android.content.Context, port: Int) {
    val intent = Intent(context, LogServerService::class.java).apply {
        action = LogServerService.ACTION_RESTART
        putExtra(LogServerService.EXTRA_PORT, port)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        context.startForegroundService(intent)
    } else {
        context.startService(intent)
    }
}

private fun stopServer(context: android.content.Context) {
    val intent = Intent(context, LogServerService::class.java)
    intent.action = LogServerService.ACTION_STOP
    context.stopService(intent)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterSection(
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    tags: List<Tag>,
    selectedTagId: String,
    onTagChange: (String) -> Unit,
    categories: List<Category>,
    selectedCategoryId: String,
    onCategoryChange: (String) -> Unit,
    filterPinned: Boolean,
    onFilterPinnedChange: (Boolean) -> Unit,
    filterHasFile: Boolean,
    onFilterHasFileChange: (Boolean) -> Unit,
    onClearFilters: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Search logs by message…", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("search_logs_input"),
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear search", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                cursorColor = MaterialTheme.colorScheme.primary,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                focusedTextColor = MaterialTheme.colorScheme.onSurface
            )
        )

        // Row 2: Tag + Category Selectors
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Tag Selector
            var tagMenuExpanded by remember { mutableStateOf(false) }
            Box(modifier = Modifier.weight(1f)) {
                val activeTag = tags.find { it.id == selectedTagId }
                Surface(
                    onClick = { tagMenuExpanded = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tag_filter_button"),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, if (selectedTagId.isNotEmpty()) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f, fill = false)) {
                            Icon(
                                Icons.AutoMirrored.Filled.Label,
                                contentDescription = null,
                                tint = if (activeTag == null) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f) else parseColor(activeTag.color),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = activeTag?.let { "#${it.name}" } ?: "All tags",
                                fontSize = 12.sp,
                                color = if (activeTag == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (activeTag == null) FontWeight.Normal else FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                }
                DropdownMenu(
                    expanded = tagMenuExpanded,
                    onDismissRequest = { tagMenuExpanded = false },
                    modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                ) {
                    DropdownMenuItem(
                        text = { Text("All tags", color = MaterialTheme.colorScheme.onSurface) },
                        onClick = { onTagChange(""); tagMenuExpanded = false }
                    )
                    tags.forEach { tag ->
                        val col = parseColor(tag.color)
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(col))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("#${tag.name}", color = MaterialTheme.colorScheme.onSurface)
                                }
                            },
                            onClick = { onTagChange(tag.id); tagMenuExpanded = false }
                        )
                    }
                }
            }

            // Category Selector
            var categoryMenuExpanded by remember { mutableStateOf(false) }
            Box(modifier = Modifier.weight(1f)) {
                Surface(
                    onClick = { categoryMenuExpanded = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("category_filter_button"),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, if (selectedCategoryId.isNotEmpty()) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val cat = categories.find { it.id == selectedCategoryId }
                        val catName = if (selectedCategoryId.isEmpty()) "All categories" else cat?.name ?: "Unknown"
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f, fill = false)) {
                            Icon(
                                Icons.Default.Category,
                                contentDescription = null,
                                tint = if (selectedCategoryId.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f) else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = catName,
                                fontSize = 12.sp,
                                color = if (selectedCategoryId.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (selectedCategoryId.isEmpty()) FontWeight.Normal else FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                }
                DropdownMenu(
                    expanded = categoryMenuExpanded,
                    onDismissRequest = { categoryMenuExpanded = false },
                    modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                ) {
                    DropdownMenuItem(
                        text = { Text("All categories", color = MaterialTheme.colorScheme.onSurface) },
                        onClick = { onCategoryChange(""); categoryMenuExpanded = false }
                    )
                    categories.forEach { category ->
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(parseColor(category.color)))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(category.name, color = MaterialTheme.colorScheme.onSurface)
                                }
                            },
                            onClick = { onCategoryChange(category.id); categoryMenuExpanded = false }
                        )
                    }
                }
            }
        }

        // Row 3: Filter Chips & Clear
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = filterPinned,
                    onClick = { onFilterPinnedChange(!filterPinned) },
                    label = { Text("Pinned", fontSize = 11.sp, fontWeight = FontWeight.Medium) },
                    leadingIcon = {
                        Icon(
                            Icons.Default.PushPin,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = if (filterPinned) Color(0xFFFACC15) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    shape = RoundedCornerShape(8.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFF713F12).copy(alpha = 0.35f),
                        selectedLabelColor = Color(0xFFFDE047),
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        borderColor = MaterialTheme.colorScheme.outline,
                        selectedBorderColor = Color(0xFFEAB308).copy(alpha = 0.6f),
                        enabled = true,
                        selected = filterPinned
                    )
                )

                FilterChip(
                    selected = filterHasFile,
                    onClick = { onFilterHasFileChange(!filterHasFile) },
                    label = { Text("Has Attachment", fontSize = 11.sp, fontWeight = FontWeight.Medium) },
                    leadingIcon = {
                        Icon(
                            Icons.Default.AttachFile,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = if (filterHasFile) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    shape = RoundedCornerShape(8.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        borderColor = MaterialTheme.colorScheme.outline,
                        selectedBorderColor = MaterialTheme.colorScheme.primary,
                        enabled = true,
                        selected = filterHasFile
                    )
                )
            }

            if (searchQuery.isNotEmpty() || selectedTagId.isNotEmpty() || selectedCategoryId.isNotEmpty() || filterPinned || filterHasFile) {
                TextButton(
                    onClick = onClearFilters,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Icon(Icons.Default.FilterAltOff, contentDescription = null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset", fontSize = 11.sp, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun LogItem(
    logWithCat: LogWithCategory,
    onLogClick: () -> Unit,
    onPinClick: () -> Unit,
    onTagClick: (String) -> Unit,
    onEditClick: () -> Unit,
    onCopyClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onDownloadClick: (String) -> Unit
) {
    val log = logWithCat.log
    val catColor = parseColor(logWithCat.categoryColor ?: "#64748b")
    val catName = logWithCat.categoryName ?: "Uncategorized"
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = onLogClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = android.content.ClipData.newPlainText("Log Message", log.message)
                    clipboard.setPrimaryClip(clip)
                    onCopyClick()
                }
            )
            .testTag("log_item_${log.id}"),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (log.pinned) Color(0xFFEAB308).copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(
            containerColor = if (log.pinned) Color(0xFF1E1C11) else MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(if (log.pinned) Color(0xFFEAB308) else catColor)
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(12.dp)
            ) {
                // Header: Category + Tags + Actions Menu
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            color = catColor.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, catColor.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = catName,
                                color = catColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }

                        logWithCat.tags.forEach { tag ->
                            val tagColor = parseColor(tag.color)
                            Surface(
                                color = tagColor.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, tagColor.copy(alpha = 0.45f)),
                                modifier = Modifier.clickable { onTagClick(tag.id) }
                            ) {
                                Text(
                                    text = "#${tag.name}",
                                    color = tagColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    var menuExpanded by remember { mutableStateOf(false) }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Actions", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (log.pinned) "Unpin" else "Pin", color = MaterialTheme.colorScheme.onSurface) },
                                leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                onClick = {
                                    onPinClick()
                                    menuExpanded = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Edit", color = MaterialTheme.colorScheme.onSurface) },
                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                onClick = {
                                    onEditClick()
                                    menuExpanded = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Copy", color = MaterialTheme.colorScheme.onSurface) },
                                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                onClick = {
                                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    val clip = android.content.ClipData.newPlainText("Log Message", log.message)
                                    clipboard.setPrimaryClip(clip)
                                    onCopyClick()
                                    menuExpanded = false
                                }
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            DropdownMenuItem(
                                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    onDeleteClick()
                                    menuExpanded = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            if (log.pinned) {
                                Icon(
                                    Icons.Default.PushPin,
                                    contentDescription = "Pinned",
                                    tint = Color(0xFFEAB308),
                                    modifier = Modifier.size(14.dp).padding(top = 2.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = log.message,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 13.5.sp,
                                lineHeight = 19.sp,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (log.attachmentPath != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                            modifier = Modifier.clickable { onDownloadClick(log.attachmentPath) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.AttachFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Attachment", color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    Text(
                        text = fmtTimeRelative(log.createdAt),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

private fun fmtTimeRelative(timestamp: Long): String {
    val diff = System.currentTimeMillis() - timestamp
    val seconds = diff / 1000
    val minutes = seconds / 60
    val hours = minutes / 60
    val days = hours / 24

    return when {
        seconds < 60 -> "just now"
        minutes < 60 -> "${minutes}m ago"
        hours < 24 -> "${hours}h ago"
        days < 7 -> "${days}d ago"
        else -> {
            val sdf = SimpleDateFormat("MMM dd", Locale.getDefault())
            sdf.format(Date(timestamp))
        }
    }
}

@Composable
fun AddCategoryDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf("#3b82f6") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Category", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Category Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )
                OutlinedTextField(
                    value = color,
                    onValueChange = { color = it },
                    label = { Text("Color (Hex)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Preview: ", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Box(modifier = Modifier.size(24.dp).clip(CircleShape).background(parseColor(color)))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim(), color.trim()) },
                enabled = name.isNotBlank() && color.startsWith("#"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
fun DeleteCategoryDialog(
    categories: List<Category>,
    onDismiss: () -> Unit,
    onConfirm: (Category) -> Unit
) {
    var selectedCategory by remember { mutableStateOf<Category?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete Category", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Select a category to delete. Logs in this category will become uncategorized.", color = MaterialTheme.colorScheme.onSurfaceVariant)

                var expanded by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(
                        onClick = { expanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                    ) {
                        Text(selectedCategory?.name ?: "Select Category")
                    }
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                    ) {
                        categories.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat.name, color = MaterialTheme.colorScheme.onSurface) },
                                onClick = {
                                    selectedCategory = cat
                                    expanded = false
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { selectedCategory?.let { onConfirm(it) } },
                enabled = selectedCategory != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
fun AddTagDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf("#64748b") }
    val swatches = listOf("#64748b", "#3b82f6", "#10b981", "#f59e0b", "#ef4444", "#8b5cf6", "#ec4899")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Tag", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tag Name") },
                    placeholder = { Text("e.g. urgent") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )
                OutlinedTextField(
                    value = color,
                    onValueChange = { color = it },
                    label = { Text("Color (Hex)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    swatches.forEach { hex ->
                        Surface(
                            onClick = { color = hex },
                            modifier = Modifier.size(24.dp),
                            shape = CircleShape,
                            color = parseColor(hex),
                            border = if (color.equals(hex, ignoreCase = true)) BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface) else null
                        ) {}
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim(), color.trim()) },
                enabled = name.isNotBlank() && color.startsWith("#"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
fun DeleteTagDialog(
    tags: List<Tag>,
    onDismiss: () -> Unit,
    onConfirm: (Tag) -> Unit
) {
    var selectedTag by remember { mutableStateOf<Tag?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete Tag", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Select a tag to delete. It will be removed from all logs.", color = MaterialTheme.colorScheme.onSurfaceVariant)

                var expanded by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(
                        onClick = { expanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                    ) {
                        Text(selectedTag?.let { "#${it.name}" } ?: "Select Tag")
                    }
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                    ) {
                        tags.forEach { tag ->
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(parseColor(tag.color)))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("#${tag.name}", color = MaterialTheme.colorScheme.onSurface)
                                    }
                                },
                                onClick = {
                                    selectedTag = tag
                                    expanded = false
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { selectedTag?.let { onConfirm(it) } },
                enabled = selectedTag != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
fun ChangePasswordDialog(
    forced: Boolean,
    minPasswordLength: Int = 6,
    onDismiss: () -> Unit,
    onConfirm: (currentPassword: String, newPassword: String, onError: (String) -> Unit) -> Unit,
    onLogout: () -> Unit
) {
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!forced) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.LockReset,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    if (forced) "Password Update Required" else "Change Password",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (forced) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = "An administrator requires you to update your password before continuing.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = currentPassword,
                    onValueChange = { currentPassword = it; errorMessage = null },
                    label = { Text("Current Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("current_password_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it; errorMessage = null },
                    label = { Text("New Password (min $minPasswordLength chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_password_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it; errorMessage = null },
                    label = { Text("Confirm New Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("confirm_password_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )
                errorMessage?.let { err ->
                    Text(err, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        currentPassword.isBlank() -> errorMessage = "Enter your current password"
                        newPassword.length < minPasswordLength ->
                            errorMessage = "New password must be at least $minPasswordLength characters"
                        newPassword.length > 128 ->
                            errorMessage = "New password must be at most 128 characters"
                        newPassword != confirmPassword -> errorMessage = "Passwords do not match"
                        else -> {
                            isSubmitting = true
                            onConfirm(currentPassword, newPassword) { msg ->
                                isSubmitting = false
                                errorMessage = msg
                            }
                        }
                    }
                },
                enabled = !isSubmitting,
                modifier = Modifier.testTag("save_password_button")
            ) {
                Text(if (isSubmitting) "Saving..." else "Update Password")
            }
        },
        dismissButton = {
            if (forced) {
                TextButton(onClick = onLogout) {
                    Text("Logout", color = MaterialTheme.colorScheme.error)
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
fun AdminUsersDialog(
    users: List<User>,
    databaseMode: DatabaseMode,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onCreateUser: (
        username: String,
        password: String,
        mustChangePassword: Boolean,
        onDone: (Boolean, String?) -> Unit
    ) -> Unit
) {
    var newUsername by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var requirePasswordChange by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isCreating by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.ManageAccounts,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Admin User Management", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh users", modifier = Modifier.size(18.dp))
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (databaseMode == DatabaseMode.SUPABASE) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = "Public signup is closed. The production CMS RPC API does not expose user listing or account creation from client apps. Manage user accounts directly in your Supabase database.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    Text(
                        text = "Public signup is closed. Create accounts here for Local SQLite.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = newUsername,
                        onValueChange = { newUsername = it; errorMessage = null },
                        label = { Text("New Username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("admin_new_username_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedTextColor = MaterialTheme.colorScheme.onSurface
                        )
                    )

                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it; errorMessage = null },
                        label = { Text("Initial Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("admin_new_password_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedTextColor = MaterialTheme.colorScheme.onSurface
                        )
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { requirePasswordChange = !requirePasswordChange }
                    ) {
                        Checkbox(
                            checked = requirePasswordChange,
                            onCheckedChange = { requirePasswordChange = it }
                        )
                        Text(
                            text = "Require password change on first login",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    errorMessage?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            val cleanName = newUsername.trim()
                            when {
                                cleanName.isBlank() -> errorMessage = "Username is required"
                                newPassword.length < 4 -> errorMessage = "Password must be at least 4 characters"
                                else -> {
                                    isCreating = true
                                    onCreateUser(cleanName, newPassword, requirePasswordChange) { ok, err ->
                                        isCreating = false
                                        if (ok) {
                                            newUsername = ""
                                            newPassword = ""
                                            errorMessage = null
                                        } else {
                                            errorMessage = err ?: "Failed to create user"
                                        }
                                    }
                                }
                            }
                        },
                        enabled = !isCreating,
                        modifier = Modifier.fillMaxWidth().testTag("admin_create_user_button")
                    ) {
                        Text(if (isCreating) "Creating..." else "Create Account")
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    Text(
                        text = "Existing Accounts (${users.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(users, key = { it.id }) { user ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column {
                                        Text(
                                            text = user.username,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        if (user.mustChangePassword) {
                                            Text(
                                                text = "Must change password",
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    if (user.username.equals("admin", ignoreCase = true)) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Text(
                                                text = "ADMIN",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
fun ServerPortDialog(
    currentPort: Int,
    isServerRunning: Boolean,
    activePort: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var portInput by remember(currentPort) { mutableStateOf(currentPort.toString()) }
    val parsedPort = portInput.toIntOrNull()
    val isValid = parsedPort != null && parsedPort in UserManager.MIN_SERVER_PORT..UserManager.MAX_SERVER_PORT
    val presets = listOf(8080, 8081, 3000, 8888)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.SettingsEthernet,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Web Server Port", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Set the TCP port (${UserManager.MIN_SERVER_PORT}–${UserManager.MAX_SERVER_PORT}) used by the local web server.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = portInput,
                    onValueChange = { next ->
                        val digits = next.filter { it.isDigit() }.take(5)
                        portInput = digits
                    },
                    label = { Text("Port Number") },
                    singleLine = true,
                    isError = portInput.isNotEmpty() && !isValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("server_port_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )

                if (portInput.isEmpty() || !isValid) {
                    Text(
                        text = "Enter a valid port between ${UserManager.MIN_SERVER_PORT} and ${UserManager.MAX_SERVER_PORT}.",
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 11.sp
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { preset ->
                        val selected = parsedPort == preset
                        FilterChip(
                            selected = selected,
                            onClick = { portInput = preset.toString() },
                            label = { Text(preset.toString(), fontSize = 11.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (isServerRunning) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = "Server is currently running on port $activePort. Saving will restart it on the new port.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { parsedPort?.let(onConfirm) },
                enabled = isValid,
                modifier = Modifier.testTag("save_server_port_button")
            ) {
                Text(if (isServerRunning) "Save & Restart" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface
    )
}

fun parseColor(colorString: String): Color {
    return try {
        Color(android.graphics.Color.parseColor(colorString))
    } catch (_: Exception) {
        Color.Gray
    }
}
