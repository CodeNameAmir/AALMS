package com.example.myapplication.ui.logs

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.myapplication.R
import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.model.Tag
import com.example.myapplication.service.LogServerService
import com.example.myapplication.service.LogServerTileService
import com.example.myapplication.ui.components.PrivacyPolicyDialog
import com.example.myapplication.ui.theme.GeistFontFamily
import com.example.myapplication.ui.theme.ObsidianAccent
import com.example.myapplication.ui.theme.SpaceGroteskFontFamily
import com.example.myapplication.ui.theme.SpaceMonoFontFamily
import kotlinx.coroutines.delay

@Composable
fun ServerToolsScreen(
    viewModel: LogViewModel,
    onBack: () -> Unit,
    onStatsClick: () -> Unit
) {
    val context = LocalContext.current
    val categories by viewModel.allCategories.collectAsState()
    val tags by viewModel.allTags.collectAsState()
    val databaseMode by viewModel.databaseMode.collectAsState()
    val cloudProvider by viewModel.cloudProvider.collectAsState()
    val supabaseConnectionStatus by viewModel.supabaseConnectionStatus.collectAsState()
    val supabaseError by viewModel.supabaseError.collectAsState()
    val isSwitchingDatabase by viewModel.isSwitchingDatabase.collectAsState()
    val databaseSwitchError by viewModel.databaseSwitchError.collectAsState()
    val currentUsername by viewModel.currentUsername.collectAsState()
    val isAdmin by viewModel.isAdmin.collectAsState()
    val adminUsers by viewModel.adminUsers.collectAsState()
    val toastState by viewModel.toastState.collectAsState()
    val accentTheme by viewModel.accentTheme.collectAsState()

    val serverPort by viewModel.serverPort.collectAsState()
    val isServerRunning by LogServerService.isRunningFlow.collectAsState()
    val activeServerPort by LogServerService.activePortFlow.collectAsState()
    val activeServerHost by LogServerService.activeHostFlow.collectAsState()

    var showDatabaseDialog by remember { mutableStateOf(false) }
    var showServerPortDialog by remember { mutableStateOf(false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var showDeleteCategoryDialog by remember { mutableStateOf(false) }
    var showAddTagDialog by remember { mutableStateOf(false) }
    var showDeleteTagDialog by remember { mutableStateOf(false) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showAdminUsersDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }

    LaunchedEffect(toastState?.id) {
        if (toastState != null) {
            delay(2600L)
            viewModel.dismissToast()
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

    if (showDatabaseDialog) {
        DatabaseSourceDialog(
            viewModel = viewModel,
            context = context,
            databaseMode = databaseMode,
            supabaseConnectionStatus = supabaseConnectionStatus,
            isSwitchingDatabase = isSwitchingDatabase,
            databaseSwitchError = databaseSwitchError,
            currentUsername = currentUsername,
            onDismiss = { showDatabaseDialog = false }
        )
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

    if (showChangePasswordDialog) {
        ChangePasswordDialog(
            forced = false,
            minPasswordLength = 6,
            onDismiss = { showChangePasswordDialog = false },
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
            },
            cloudProvider = cloudProvider
        )
    }

    if (showPrivacyDialog) {
        PrivacyPolicyDialog(onDismiss = { showPrivacyDialog = false })
    }

    if (showDeleteAccountDialog) {
        DeleteAccountDialog(
            username = currentUsername ?: "account",
            databaseMode = databaseMode,
            onDismiss = { showDeleteAccountDialog = false },
            onConfirm = { password, onError ->
                viewModel.deleteAccount(
                    currentPassword = password,
                    filesDir = context.filesDir
                ) { ok, err ->
                    if (ok) {
                        showDeleteAccountDialog = false
                        Toast.makeText(context, "Account deleted permanently", Toast.LENGTH_SHORT).show()
                    } else {
                        onError(err ?: "Failed to delete account")
                    }
                }
            },
            cloudProvider = cloudProvider
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Sticky Header
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            onClick = onBack,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back to log feed",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Text(
                            text = "Server & Tools",
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 20.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                // 1. Server & Sync Section
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Server & Sync")

                    // Live Server Card
                    val ip = remember(isServerRunning, activeServerPort, activeServerHost) {
                        LogServerService.getDisplayHost(activeServerHost)
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isServerRunning) MaterialTheme.colorScheme.secondary
                                                else MaterialTheme.colorScheme.outline
                                            )
                                    )
                                    Text(
                                        text = if (isServerRunning) "Server Running" else "Server Stopped",
                                        fontFamily = GeistFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.sp,
                                        color = if (isServerRunning) MaterialTheme.colorScheme.secondary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = if (isServerRunning) "$ip:$activeServerPort" else "Port $serverPort idle",
                                    fontFamily = SpaceMonoFontFamily,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            Button(
                                onClick = { toggleServer() },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isServerRunning) MaterialTheme.colorScheme.errorContainer
                                    else MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = if (isServerRunning) MaterialTheme.colorScheme.onErrorContainer
                                    else MaterialTheme.colorScheme.onSecondaryContainer
                                ),
                                modifier = Modifier.testTag("hub_server_toggle")
                            ) {
                                Text(
                                    text = if (isServerRunning) "Stop Server" else "Start Server",
                                    fontFamily = GeistFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    // Grouped Database, Port, Statistics Card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            val isSupabase = databaseMode == DatabaseMode.SUPABASE
                            val hasSupabaseErr = isSupabase && !supabaseError.isNullOrBlank()
                            Surface(
                                onClick = { showDatabaseDialog = true },
                                color = Color.Transparent,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = when {
                                                !isSupabase -> Icons.Default.PhoneAndroid
                                                hasSupabaseErr -> Icons.Default.CloudOff
                                                else -> Icons.Default.CloudDone
                                            },
                                            contentDescription = null,
                                            tint = when {
                                                !isSupabase -> MaterialTheme.colorScheme.primary
                                                hasSupabaseErr -> MaterialTheme.colorScheme.error
                                                else -> MaterialTheme.colorScheme.secondary
                                            },
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column {
                                            Text(
                                                text = if (isSupabase) "Database: ${cloudProvider.label}" else "Database: Local SQLite",
                                                fontFamily = GeistFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.sp,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = when {
                                                    !isSupabase -> "Stored on device"
                                                    hasSupabaseErr -> "Connection issue — tap to manage"
                                                    else -> "Connected and synced"
                                                },
                                                fontFamily = GeistFontFamily,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Text(
                                            text = when {
                                                !isSupabase -> "Local"
                                                hasSupabaseErr -> "Offline"
                                                else -> "Live"
                                            },
                                            fontFamily = SpaceMonoFontFamily,
                                            fontSize = 11.sp,
                                            color = when {
                                                !isSupabase -> MaterialTheme.colorScheme.primary
                                                hasSupabaseErr -> MaterialTheme.colorScheme.error
                                                else -> MaterialTheme.colorScheme.secondary
                                            },
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)

                            // Server Port row
                            Surface(
                                onClick = { showServerPortDialog = true },
                                color = Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("menu_server_port")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Lan,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = "Server Port",
                                            fontFamily = GeistFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = serverPort.toString(),
                                            fontFamily = SpaceMonoFontFamily,
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Icon(
                                            imageVector = Icons.Default.ChevronRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.outline,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)

                            // Statistics row
                            Surface(
                                onClick = onStatsClick,
                                color = Color.Transparent,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.BarChart,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = "Statistics",
                                            fontFamily = GeistFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)

                            // Quick Settings Tile row
                            Surface(
                                onClick = {
                                    requestAddQuickSettingsTile(context) { message, isError ->
                                        viewModel.showToast(message, isError = isError)
                                    }
                                },
                                color = Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("menu_add_quick_tile")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DashboardCustomize,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column {
                                            Text(
                                                text = stringResource(R.string.qs_tile_add_title),
                                                fontFamily = GeistFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.sp,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = stringResource(R.string.qs_tile_add_subtitle),
                                                fontFamily = GeistFontFamily,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Icon(
                                        imageVector = Icons.Default.AddCircleOutline,
                                        contentDescription = stringResource(R.string.qs_tile_add_title),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Accent Color Picker
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Accent Color",
                            fontFamily = GeistFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = accentTheme.label,
                            fontFamily = SpaceMonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ObsidianAccent.entries.forEach { option ->
                                val selected = option == accentTheme
                                Surface(
                                    onClick = { viewModel.setAccentTheme(option) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .testTag("accent_swatch_${option.key}")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Box(
                                            modifier = Modifier
                                                .size(16.dp)
                                                .clip(CircleShape)
                                                .background(option.swatchColor)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Categories & Tags (2x2 Grid)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Categories & Tags")
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HubTileButton(
                                label = "Add Category",
                                icon = Icons.Default.CreateNewFolder,
                                iconTint = MaterialTheme.colorScheme.primary,
                                onClick = { showAddCategoryDialog = true },
                                modifier = Modifier.weight(1f)
                            )
                            HubTileButton(
                                label = "Delete Category",
                                icon = Icons.Default.FolderDelete,
                                iconTint = MaterialTheme.colorScheme.error,
                                onClick = { showDeleteCategoryDialog = true },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HubTileButton(
                                label = "Add Tag",
                                icon = Icons.Default.NewLabel,
                                iconTint = MaterialTheme.colorScheme.secondary,
                                onClick = { showAddTagDialog = true },
                                modifier = Modifier.weight(1f)
                            )
                            HubTileButton(
                                label = "Delete Tag",
                                icon = Icons.Default.LabelOff,
                                iconTint = MaterialTheme.colorScheme.error,
                                onClick = { showDeleteTagDialog = true },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // 4. Data Portability (2x2 Grid)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Data Portability")
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HubTileButton(
                                label = "Import JSON",
                                icon = Icons.Default.UploadFile,
                                iconTint = MaterialTheme.colorScheme.tertiary,
                                onClick = { importJsonLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*")) },
                                modifier = Modifier.weight(1f)
                            )
                            HubTileButton(
                                label = "Import CSV",
                                icon = Icons.Default.TableView,
                                iconTint = MaterialTheme.colorScheme.tertiary,
                                onClick = {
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
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HubTileButton(
                                label = "Export JSON",
                                icon = Icons.Default.Download,
                                iconTint = MaterialTheme.colorScheme.primary,
                                onClick = { exportJsonLauncher.launch("logs_${System.currentTimeMillis()}.json") },
                                modifier = Modifier.weight(1f)
                            )
                            HubTileButton(
                                label = "Export CSV",
                                icon = Icons.Default.SaveAlt,
                                iconTint = MaterialTheme.colorScheme.primary,
                                onClick = { exportCsvLauncher.launch("logs_${System.currentTimeMillis()}.csv") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // 5. Account & Security
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Account & Security")
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            if (isAdmin) {
                                Surface(
                                    onClick = {
                                        viewModel.loadAdminUsers()
                                        showAdminUsersDialog = true
                                    },
                                    color = Color.Transparent,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("menu_manage_users")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ManageAccounts,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Text(
                                                text = "Manage Users (Admin)",
                                                fontFamily = GeistFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.sp,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Default.ChevronRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.outline,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)
                            }

                            Surface(
                                onClick = { showChangePasswordDialog = true },
                                color = Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("menu_change_password")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Key,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = "Change Password",
                                            fontFamily = GeistFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)

                            Surface(
                                onClick = { showPrivacyDialog = true },
                                color = Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("menu_privacy_policy")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Policy,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = "Privacy Policy",
                                            fontFamily = GeistFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)

                            Surface(
                                onClick = { viewModel.logout() },
                                color = Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("menu_logout")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Logout,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "Logout",
                                        fontFamily = GeistFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)

                            Surface(
                                onClick = { showDeleteAccountDialog = true },
                                color = Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("menu_delete_account")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteForever,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "Delete Account",
                                        fontFamily = GeistFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }

        AnimatedVisibility(
            visible = toastState != null,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 20.dp)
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

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        fontFamily = GeistFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun HubTileButton(
    label: String,
    icon: ImageVector,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                fontFamily = GeistFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun requestAddQuickSettingsTile(
    context: Context,
    onResult: (message: String, isError: Boolean) -> Unit
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val statusBarManager = context.getSystemService(StatusBarManager::class.java)
        if (statusBarManager == null) {
            onResult("Quick Settings manager unavailable", true)
            return
        }
        statusBarManager.requestAddTileService(
            ComponentName(context, LogServerTileService::class.java),
            context.getString(R.string.qs_tile_server_label),
            Icon.createWithResource(context, R.drawable.ic_notification_logbook),
            ContextCompat.getMainExecutor(context)
        ) { result ->
            when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                    onResult("Added to Quick Panel", false)
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                    onResult("Already in Quick Panel", false)
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED ->
                    onResult("Tile was not added", false)
                else ->
                    onResult("Open Quick Settings -> Edit to add Logbook Server", false)
            }
        }
    } else {
        onResult("Open Quick Settings -> Edit -> drag \"Logbook Server\"", false)
    }
}

