package com.example.myapplication.ui.logs

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.myapplication.R
import com.example.myapplication.data.LogWithCategory
import com.example.myapplication.data.effectiveAttachments
import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.model.LogAttachment
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.supabase.SupabaseConnectionStatus
import com.example.myapplication.service.LogServerService
import com.example.myapplication.ui.components.LogsSkeletonList
import com.example.myapplication.ui.theme.GeistFontFamily
import com.example.myapplication.ui.theme.SpaceGroteskFontFamily
import com.example.myapplication.ui.theme.SpaceMonoFontFamily
import com.example.myapplication.ui.theme.VazirmatnFontFamily
import com.example.myapplication.ui.theme.containsRtlScript
import com.example.myapplication.util.FileUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogListScreen(
    viewModel: LogViewModel,
    onToolsClick: () -> Unit
) {
    val logsUiState by viewModel.logsUiState.collectAsState()
    val logs = (logsUiState as? LogsUiState.Ready)?.logs ?: emptyList()
    val categories by viewModel.allCategories.collectAsState()
    val tags by viewModel.allTags.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val selectedTagId by viewModel.selectedTagId.collectAsState()
    val selectedCategoryId by viewModel.selectedCategoryId.collectAsState()
    val filterPinned by viewModel.filterPinned.collectAsState()
    val filterHasFile by viewModel.filterHasFile.collectAsState()

    val context = LocalContext.current
    val databaseMode by viewModel.databaseMode.collectAsState()
    val cloudProvider by viewModel.cloudProvider.collectAsState()
    val supabaseConnectionStatus by viewModel.supabaseConnectionStatus.collectAsState()
    val supabaseError by viewModel.supabaseError.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val isSwitchingDatabase by viewModel.isSwitchingDatabase.collectAsState()
    val databaseSwitchError by viewModel.databaseSwitchError.collectAsState()
    val currentUsername by viewModel.currentUsername.collectAsState()
    val isLoadingLogs = logsUiState is LogsUiState.Loading || isSwitchingDatabase || isRefreshing
    val toastState by viewModel.toastState.collectAsState()
    val mustChangePassword by viewModel.mustChangePassword.collectAsState()

    val serverPort by viewModel.serverPort.collectAsState()
    val isServerRunning by LogServerService.isRunningFlow.collectAsState()
    val activeServerPort by LogServerService.activePortFlow.collectAsState()
    val serverError by LogServerService.serverErrorFlow.collectAsState()

    var showComposerOverlay by remember { mutableStateOf(false) }
    var editingLog by remember { mutableStateOf<LogWithCategory?>(null) }
    var logToDelete by remember { mutableStateOf<LogEntry?>(null) }
    var showDbDialog by remember { mutableStateOf(false) }
    var selectedLogIds by remember { mutableStateOf(emptySet<String>()) }
    var showBulkCategoryDialog by remember { mutableStateOf(false) }
    var showBulkTagDialog by remember { mutableStateOf(false) }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(databaseMode) {
        if (databaseMode == DatabaseMode.SUPABASE) {
            viewModel.checkSupabaseConnection()
        }
    }

    val selectedLogs = remember(logs, selectedLogIds) {
        logs.filter { it.log.id in selectedLogIds }
    }
    val isSelectionMode = selectedLogs.isNotEmpty()
    val allSelected = logs.isNotEmpty() && selectedLogs.size == logs.size
    val allSelectedPinned = isSelectionMode && selectedLogs.all { it.log.pinned }

    LaunchedEffect(logs) {
        if (selectedLogIds.isNotEmpty()) {
            val validIds = logs.map { it.log.id }.toSet()
            val pruned = selectedLogIds.intersect(validIds)
            if (pruned.size != selectedLogIds.size) {
                selectedLogIds = pruned
            }
        }
    }

    BackHandler(enabled = isSelectionMode) {
        selectedLogIds = emptySet()
    }

    val bulkExportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null && selectedLogs.isNotEmpty()) {
            viewModel.exportLogs(context, uri, "json", subsetLogs = selectedLogs)
            selectedLogIds = emptySet()
        }
    }
    val bulkExportCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null && selectedLogs.isNotEmpty()) {
            viewModel.exportLogs(context, uri, "csv", subsetLogs = selectedLogs)
            selectedLogIds = emptySet()
        }
    }

    LaunchedEffect(toastState?.id) {
        if (toastState != null) {
            delay(2600L)
            viewModel.dismissToast()
        }
    }

    LaunchedEffect(serverError) {
        serverError?.let { err ->
            viewModel.showToast(err, isError = true)
            LogServerService.clearServerError()
        }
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

    if (mustChangePassword) {
        ChangePasswordDialog(
            forced = true,
            minPasswordLength = 6,
            onDismiss = {},
            onConfirm = { currentPw, newPw, onError ->
                viewModel.changePassword(currentPw, newPw) { ok, err ->
                    if (ok) {
                        viewModel.showToast("Password updated successfully")
                    } else {
                        onError(err ?: "Failed to update password")
                    }
                }
            },
            onLogout = { viewModel.logout() }
        )
    }

    logToDelete?.let { target ->
        DeleteLogConfirmDialog(
            log = target,
            onDismiss = { logToDelete = null },
            onConfirm = {
                viewModel.deleteLog(it, filesDir = context.filesDir)
                logToDelete = null
            }
        )
    }

    if (showBulkCategoryDialog && isSelectionMode) {
        BulkCategoryDialog(
            selectedCount = selectedLogs.size,
            categories = categories,
            onDismiss = { showBulkCategoryDialog = false },
            onSelectCategory = { catId, label ->
                showBulkCategoryDialog = false
                viewModel.bulkSetCategory(selectedLogs, catId, label) {
                    selectedLogIds = emptySet()
                }
            }
        )
    }

    if (showBulkTagDialog && isSelectionMode) {
        BulkTagDialog(
            selectedCount = selectedLogs.size,
            tags = tags,
            onDismiss = { showBulkTagDialog = false },
            onApplyTag = { tagId, pendingName, add ->
                showBulkTagDialog = false
                viewModel.bulkModifyTag(selectedLogs, tagId, pendingName, add) {
                    selectedLogIds = emptySet()
                }
            }
        )
    }

    if (showBulkDeleteDialog && isSelectionMode) {
        BulkDeleteConfirmDialog(
            selectedCount = selectedLogs.size,
            onDismiss = { showBulkDeleteDialog = false },
            onConfirm = {
                showBulkDeleteDialog = false
                viewModel.bulkDeleteLogs(selectedLogs, filesDir = context.filesDir) {
                    selectedLogIds = emptySet()
                }
            }
        )
    }

    if (showDbDialog) {
        DatabaseSourceDialog(
            viewModel = viewModel,
            context = context,
            databaseMode = databaseMode,
            supabaseConnectionStatus = supabaseConnectionStatus,
            isSwitchingDatabase = isSwitchingDatabase,
            databaseSwitchError = databaseSwitchError,
            currentUsername = currentUsername,
            onDismiss = { showDbDialog = false }
        )
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            floatingActionButton = {
                AnimatedVisibility(
                    visible = !isSelectionMode,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            editingLog = null
                            showComposerOverlay = true
                        },
                        shape = CircleShape,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        elevation = FloatingActionButtonDefaults.elevation(
                            defaultElevation = 6.dp,
                            pressedElevation = 8.dp
                        ),
                        modifier = Modifier
                            .navigationBarsPadding()
                            .testTag("add_log_fab")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Create new log",
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "New Log",
                            fontFamily = GeistFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                    }
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
            ) {
                // Sticky Obsidian Log Feed Header + Search + Filter Strip
                ObsidianFeedHeader(
                    isSelectionMode = isSelectionMode,
                    selectedCount = selectedLogs.size,
                    allSelected = allSelected,
                    onClearSelection = { selectedLogIds = emptySet() },
                    onToggleSelectAll = {
                        selectedLogIds = if (allSelected) emptySet() else logs.map { it.log.id }.toSet()
                    },
                    databaseMode = databaseMode,
                    cloudProviderLabel = cloudProvider.shortLabel,
                    supabaseConnectionStatus = supabaseConnectionStatus,
                    supabaseError = supabaseError,
                    onDatabaseBadgeClick = { showDbDialog = true },
                    isServerRunning = isServerRunning,
                    activeServerPort = activeServerPort,
                    onToggleServer = { toggleServer() },
                    onToolsClick = onToolsClick,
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

                if (databaseMode == DatabaseMode.SUPABASE && !supabaseError.isNullOrBlank() && !isLoadingLogs) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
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
                                    text = "${cloudProvider.shortLabel} Connection Error",
                                    fontWeight = FontWeight.SemiBold,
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
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.testTag("supabase_retry_button")
                                ) {
                                    Text("Retry", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { viewModel.switchDatabaseMode(DatabaseMode.LOCAL) },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.testTag("supabase_switch_local_button")
                                ) {
                                    Text("Switch to Local", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                PullToRefreshBox(
                    isRefreshing = isRefreshing && !isLoadingLogs,
                    onRefresh = { viewModel.refreshLogs(manual = true) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("logs_pull_to_refresh")
                ) {
                    if (isLoadingLogs) {
                        LogsLoadingState()
                    } else if (logs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 28.dp),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            val isSupabaseOffline = databaseMode == DatabaseMode.SUPABASE && !supabaseError.isNullOrBlank()
                            val hasActiveFilter = searchQuery.isNotEmpty() || selectedTagId.isNotEmpty() || selectedCategoryId.isNotEmpty() || filterPinned || filterHasFile
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = when {
                                            isSupabaseOffline -> Icons.Default.CloudOff
                                            hasActiveFilter -> Icons.Default.SearchOff
                                            else -> Icons.Default.Terminal
                                        },
                                        contentDescription = null,
                                        tint = if (isSupabaseOffline) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Text(
                                        text = when {
                                            isSupabaseOffline -> "Cannot load logs from ${cloudProvider.shortLabel}"
                                            hasActiveFilter -> "No matching logs"
                                            else -> "No logs yet"
                                        },
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 16.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = when {
                                            isSupabaseOffline -> supabaseError ?: "Check your internet connection and try again."
                                            hasActiveFilter -> "Try clearing your search query or active filters."
                                            else -> "Create your first log to start tracking notes, links, and events."
                                        },
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 12.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    if (!isSupabaseOffline) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        if (hasActiveFilter) {
                                            OutlinedButton(
                                                onClick = { viewModel.clearFilters() },
                                                shape = CircleShape,
                                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                                                modifier = Modifier.testTag("empty_clear_filters_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "Clear Filters",
                                                    fontFamily = GeistFontFamily,
                                                    fontWeight = FontWeight.Medium,
                                                    fontSize = 13.sp
                                                )
                                            }
                                        } else {
                                            Button(
                                                onClick = {
                                                    editingLog = null
                                                    showComposerOverlay = true
                                                },
                                                shape = CircleShape,
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                                ),
                                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                                                modifier = Modifier.testTag("empty_add_log_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Add,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "New Log",
                                                    fontFamily = GeistFontFamily,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 13.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 12.dp,
                                bottom = 96.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(logs, key = { it.log.id }) { logWithCat ->
                                val logId = logWithCat.log.id
                                val isSelected = logId in selectedLogIds
                                ObsidianLogCard(
                                    logWithCat = logWithCat,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = isSelected,
                                    onToggleSelect = {
                                        selectedLogIds = if (isSelected) {
                                            selectedLogIds - logId
                                        } else {
                                            selectedLogIds + logId
                                        }
                                    },
                                    onLogClick = {
                                        editingLog = logWithCat
                                        showComposerOverlay = true
                                    },
                                    onPinClick = { viewModel.togglePin(logId) },
                                    onTagClick = { tagId ->
                                        viewModel.onTagSelected(if (selectedTagId == tagId) "" else tagId)
                                    },
                                    onEditClick = {
                                        editingLog = logWithCat
                                        showComposerOverlay = true
                                    },
                                    onCopyClick = { viewModel.showToast("Log copied") },
                                    onDeleteClick = { logToDelete = logWithCat.log },
                                    onDownloadClick = { att ->
                                        downloadAttachment(context, att.filePath, att.fileName, viewModel)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Floating Bottom Bulk Action Bar (replaces FAB during selection mode)
        BulkActionBar(
            visible = isSelectionMode,
            allSelectedPinned = allSelectedPinned,
            onPinToggle = {
                viewModel.bulkSetPinned(selectedLogs, pinned = !allSelectedPinned) {
                    selectedLogIds = emptySet()
                }
            },
            onCategoryClick = { showBulkCategoryDialog = true },
            onTagClick = { showBulkTagDialog = true },
            onExportJsonClick = {
                bulkExportJsonLauncher.launch("logs_selected_${System.currentTimeMillis()}.json")
            },
            onExportCsvClick = {
                bulkExportCsvLauncher.launch("logs_selected_${System.currentTimeMillis()}.csv")
            },
            onCopyJsonClick = {
                val json = viewModel.formatLogsAsJson(selectedLogs)
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Selected Logs JSON", json))
                viewModel.showToast("Copied ${selectedLogs.size} logs as JSON")
                selectedLogIds = emptySet()
            },
            onDeleteClick = { showBulkDeleteDialog = true },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        )

        // Floating Toast Pill above FAB / BulkActionBar
        AnimatedVisibility(
            visible = toastState != null,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 92.dp)
        ) {
            toastState?.let { toast ->
                FloatingToastPill(
                    toast = toast,
                    onDismiss = { viewModel.dismissToast() }
                )
            }
        }

        // In-Page Floating New / Edit Log Card Overlay
        NewLogCardOverlay(
            visible = showComposerOverlay,
            viewModel = viewModel,
            existingLogWithCat = editingLog,
            onDismiss = {
                showComposerOverlay = false
                editingLog = null
            }
        )
    }
}

@Composable
private fun LogsLoadingState() {
    LogsSkeletonList()
}

@Composable
private fun ObsidianFeedHeader(
    isSelectionMode: Boolean,
    selectedCount: Int,
    allSelected: Boolean,
    onClearSelection: () -> Unit,
    onToggleSelectAll: () -> Unit,
    databaseMode: DatabaseMode,
    cloudProviderLabel: String,
    supabaseConnectionStatus: SupabaseConnectionStatus,
    supabaseError: String?,
    onDatabaseBadgeClick: () -> Unit,
    isServerRunning: Boolean,
    activeServerPort: Int,
    onToggleServer: () -> Unit,
    onToolsClick: () -> Unit,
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
    val activeServerHost by LogServerService.activeHostFlow.collectAsState()
    val ip = remember(isServerRunning, activeServerPort, activeServerHost) {
        LogServerService.getDisplayHost(activeServerHost)
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isSelectionMode) {
                    BulkSelectionTopBar(
                        selectedCount = selectedCount,
                        allSelected = allSelected,
                        onClearSelection = onClearSelection,
                        onToggleSelectAll = onToggleSelectAll
                    )
                } else {
                    // Row 1: Terminal Brand + Database Source Badge + Server Status Pill + Tools Hub Button
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val isSupabase = databaseMode == DatabaseMode.SUPABASE
                        val isChecking = isSupabase && supabaseConnectionStatus is SupabaseConnectionStatus.Checking
                        val isCloudError = isSupabase && (
                            !supabaseError.isNullOrBlank() ||
                                supabaseConnectionStatus is SupabaseConnectionStatus.Disconnected ||
                                supabaseConnectionStatus is SupabaseConnectionStatus.SessionRequired ||
                                supabaseConnectionStatus is SupabaseConnectionStatus.NotConfigured
                            )
                        val dotColor = when {
                            !isSupabase -> MaterialTheme.colorScheme.primary
                            isChecking -> Color(0xFFF59E0B)
                            isCloudError -> MaterialTheme.colorScheme.error
                            else -> Color(0xFF10B981)
                        }
                        val badgeText = if (isSupabase) cloudProviderLabel else "Local"

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = onDatabaseBadgeClick)
                                .padding(end = 6.dp)
                                .testTag("header_db_source_pill")
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_logbook_mark_dark),
                                contentDescription = "Logbook logo",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(30.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "Logbook",
                                    fontFamily = SpaceGroteskFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 17.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                    Text(
                                        text = badgeText,
                                        fontFamily = GeistFontFamily,
                                        fontSize = 11.sp,
                                        color = if (isCloudError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                        if (isServerRunning) {
                            // Live Server Address Pill + Stop action
                            Surface(
                                onClick = onToggleServer,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .testTag("toggle_server_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.secondary)
                                    )
                                    Text(
                                        text = "$ip:$activeServerPort",
                                        fontFamily = SpaceMonoFontFamily,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.secondary,
                                        maxLines = 1
                                    )
                                    Icon(
                                        imageVector = Icons.Default.Pause,
                                        contentDescription = "Pause server",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        } else {
                            // Play button when server is offline (like before)
                            Surface(
                                onClick = onToggleServer,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.38f)),
                                modifier = Modifier
                                    .size(38.dp)
                                    .testTag("toggle_server_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "Start server",
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        // Tools / Hub Button
                        Surface(
                            onClick = onToolsClick,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .size(38.dp)
                                .testTag("main_menu_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = "Open server and management tools",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                    }
                }

                // Row 2: Search Input
                var searchFocused by remember { mutableStateOf(false) }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (searchFocused) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search logs by message...",
                                    fontFamily = GeistFontFamily,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = onSearchChange,
                                singleLine = true,
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                textStyle = TextStyle(
                                    fontFamily = if (containsRtlScript(searchQuery)) VazirmatnFontFamily else GeistFontFamily,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textDirection = TextDirection.Content
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { searchFocused = it.isFocused }
                                    .testTag("search_logs_input")
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable { onSearchChange("") }
                            )
                        }
                    }
                }

                // Row 3: Edge-to-edge Horizontal Filter Strip (Tag -> Category -> Has File -> Pinned)
                val filterScrollState = rememberScrollState()
                val filterScope = rememberCoroutineScope()
                val canScrollForward by remember {
                    derivedStateOf { filterScrollState.canScrollForward }
                }
                val canScrollBackward by remember {
                    derivedStateOf { filterScrollState.canScrollBackward }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = if (canScrollBackward) 10.dp else 16.dp,
                            end = if (canScrollForward) 10.dp else 16.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Leading scroll button placed cleanly beside chips (never overlapping)
                    androidx.compose.animation.AnimatedVisibility(visible = canScrollBackward) {
                        Surface(
                            onClick = {
                                filterScope.launch {
                                    filterScrollState.animateScrollTo(
                                        (filterScrollState.value - 220).coerceAtLeast(0)
                                    )
                                }
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.size(28.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.ChevronLeft,
                                    contentDescription = "Scroll filters left",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clipToBounds()
                            .horizontalScroll(filterScrollState),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 1. Tag dropdown pill
                        var tagMenuExpanded by remember { mutableStateOf(false) }
                        val activeTag = tags.find { it.id == selectedTagId }
                        Box {
                            DropdownPill(
                                label = activeTag?.let { "#${it.name}" } ?: "All tags",
                                active = selectedTagId.isNotEmpty(),
                                leadingIcon = Icons.Default.Tag,
                                activeDotColor = activeTag?.let { parseColor(it.color) },
                                onClick = { tagMenuExpanded = true },
                                modifier = Modifier.testTag("tag_filter_button")
                            )
                            DropdownMenu(
                                expanded = tagMenuExpanded,
                                onDismissRequest = { tagMenuExpanded = false },
                                modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("All tags", color = MaterialTheme.colorScheme.onSurface) },
                                    onClick = {
                                        onTagChange("")
                                        tagMenuExpanded = false
                                    }
                                )
                                tags.forEach { tag ->
                                    DropdownMenuItem(
                                        text = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(parseColor(tag.color))
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    "#${tag.name}",
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    fontFamily = SpaceMonoFontFamily
                                                )
                                            }
                                        },
                                        onClick = {
                                            onTagChange(tag.id)
                                            tagMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        // 2. Category dropdown pill
                        var categoryMenuExpanded by remember { mutableStateOf(false) }
                        val activeCat = categories.find { it.id == selectedCategoryId }
                        Box {
                            DropdownPill(
                                label = activeCat?.name ?: "All categories",
                                active = selectedCategoryId.isNotEmpty(),
                                leadingIcon = Icons.Default.Category,
                                activeDotColor = activeCat?.let { resolveCategoryColor(it.name, it.color) },
                                onClick = { categoryMenuExpanded = true },
                                modifier = Modifier.testTag("category_filter_button")
                            )
                            DropdownMenu(
                                expanded = categoryMenuExpanded,
                                onDismissRequest = { categoryMenuExpanded = false },
                                modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("All categories", color = MaterialTheme.colorScheme.onSurface) },
                                    onClick = {
                                        onCategoryChange("")
                                        categoryMenuExpanded = false
                                    }
                                )
                                categories.forEach { category ->
                                    val catColor = resolveCategoryColor(category.name, category.color) ?: parseColor(category.color)
                                    DropdownMenuItem(
                                        text = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(catColor)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(category.name, color = MaterialTheme.colorScheme.onSurface)
                                            }
                                        },
                                        onClick = {
                                            onCategoryChange(category.id)
                                            categoryMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        // 3. Has Attachment toggle chip
                        FilterTogglePill(
                            label = "Has Attachment",
                            icon = Icons.Default.AttachFile,
                            selected = filterHasFile,
                            onClick = { onFilterHasFileChange(!filterHasFile) }
                        )

                        // 4. Pinned toggle chip (last)
                        FilterTogglePill(
                            label = "Pinned",
                            icon = Icons.Default.PushPin,
                            selected = filterPinned,
                            onClick = { onFilterPinnedChange(!filterPinned) }
                        )

                        if (searchQuery.isNotEmpty() || selectedTagId.isNotEmpty() || selectedCategoryId.isNotEmpty() || filterPinned || filterHasFile) {
                            Surface(
                                onClick = onClearFilters,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Reset filters",
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "Reset",
                                        fontFamily = GeistFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }

                    // Trailing scroll button placed cleanly beside chips (never overlapping)
                    androidx.compose.animation.AnimatedVisibility(visible = canScrollForward) {
                        Surface(
                            onClick = {
                                filterScope.launch {
                                    filterScrollState.animateScrollTo(
                                        (filterScrollState.value + 220).coerceAtMost(filterScrollState.maxValue)
                                    )
                                }
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.size(28.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = "Scroll filters right",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)
        }
    }
}

@Composable
private fun FilterTogglePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                fontFamily = GeistFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DropdownPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    activeDotColor: Color? = null
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val activeTint = remember(active, activeDotColor, isDark) {
        when {
            !active -> null
            activeDotColor != null && isDark && activeDotColor.luminance() < 0.18f ->
                lerp(activeDotColor, Color.White, 0.35f)
            activeDotColor != null -> activeDotColor
            else -> null
        }
    }
    val resolvedAccent = activeTint ?: MaterialTheme.colorScheme.primary

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (active && activeTint != null) {
            activeTint.copy(alpha = 0.14f)
        } else if (active) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = BorderStroke(
            1.dp,
            if (active) resolvedAccent.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(start = 11.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (active && activeDotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(activeDotColor)
                )
            } else if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (active) resolvedAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = label,
                fontFamily = GeistFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = if (active) resolvedAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = if (active) resolvedAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ObsidianLogCard(
    logWithCat: LogWithCategory,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onLogClick: () -> Unit,
    onPinClick: () -> Unit,
    onTagClick: (String) -> Unit,
    onEditClick: () -> Unit,
    onCopyClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onDownloadClick: (LogAttachment) -> Unit
) {
    val log = logWithCat.log
    val catName = logWithCat.categoryName ?: "Uncategorized"
    val rawCatColor = resolveCategoryColor(logWithCat.categoryName, logWithCat.categoryColor)
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val catTextColor = remember(rawCatColor, isDarkSurface) {
        when {
            rawCatColor == null -> null
            isDarkSurface && rawCatColor.luminance() < 0.18f -> lerp(rawCatColor, Color.White, 0.35f)
            else -> rawCatColor
        }
    }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var copiedFlash by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFlash) {
        if (copiedFlash) {
            delay(1200L)
            copiedFlash = false
        }
    }

    fun copyMessage() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Log Message", log.message))
        copiedFlash = true
        onCopyClick()
    }

    val cardColor = if (isSelected) {
        lerp(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.primaryContainer, 0.24f)
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val cardBorder = when {
        isSelected -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        log.pinned -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cardColor,
        border = cardBorder,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = { if (isSelectionMode) onToggleSelect() else onLogClick() },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggleSelect()
                }
            )
            .testTag("log_item_${log.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Card Header: Selection indicator + Category + Tags on left; Timestamp + Copy + Menu on right
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isSelectionMode) {
                        Icon(
                            imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                            contentDescription = if (isSelected) "Selected" else "Not selected",
                            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            modifier = Modifier
                                .size(20.dp)
                                .align(Alignment.CenterVertically)
                                .testTag("log_select_indicator_${log.id}")
                        )
                    }

                    // Category pill: neutral surface + crisp colored dot (keeps chrome quiet)
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (log.pinned) {
                                Icon(
                                    imageVector = Icons.Default.PushPin,
                                    contentDescription = "Pinned",
                                    tint = catTextColor ?: MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(12.dp)
                                )
                            } else if (rawCatColor != null) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(rawCatColor)
                                )
                            }
                            Text(
                                text = catName,
                                fontFamily = GeistFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Tag pills
                    logWithCat.tags.forEach { tag ->
                        val tagColor = parseColor(tag.color)
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.clickable {
                                if (isSelectionMode) onToggleSelect() else onTagClick(tag.id)
                            }
                        ) {
                            Text(
                                text = "#${tag.name}",
                                fontFamily = SpaceMonoFontFamily,
                                fontSize = 11.sp,
                                color = tagColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = fmtTimeRelative(log.createdAt),
                        fontFamily = SpaceMonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.outline
                    )

                    if (!isSelectionMode) {
                        Icon(
                            imageVector = if (copiedFlash) Icons.Default.Check else Icons.Default.ContentCopy,
                            contentDescription = "Copy log message",
                            tint = if (copiedFlash) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(17.dp)
                                .clickable { copyMessage() }
                        )

                        var menuExpanded by remember { mutableStateOf(false) }
                        Box {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Actions",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable { menuExpanded = true }
                            )
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (log.pinned) "Unpin" else "Pin", color = MaterialTheme.colorScheme.onSurface) },
                                leadingIcon = {
                                    Icon(Icons.Default.PushPin, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                },
                                onClick = {
                                    onPinClick()
                                    menuExpanded = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Edit", color = MaterialTheme.colorScheme.onSurface) },
                                leadingIcon = {
                                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                },
                                onClick = {
                                    onEditClick()
                                    menuExpanded = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Copy", color = MaterialTheme.colorScheme.onSurface) },
                                leadingIcon = {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                },
                                onClick = {
                                    copyMessage()
                                    menuExpanded = false
                                }
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            DropdownMenuItem(
                                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    onDeleteClick()
                                    menuExpanded = false
                                }
                            )
                        }
                        }
                    }
                }
            }

            // Inner Message Box (surface-container-lowest #0C0E13)
            val isRtl = remember(log.message) { containsRtlScript(log.message) }
            val trimmed = remember(log.message) { log.message.trim() }
            val isUrl = remember(trimmed) {
                trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true)
            }
            val isCodeOrKv = remember(trimmed, isRtl) {
                !isRtl && (isUrl || trimmed.contains('\n') || trimmed.contains(" : ") || trimmed.length <= 48)
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = log.message,
                    style = TextStyle(
                        fontFamily = when {
                            isRtl -> VazirmatnFontFamily
                            isCodeOrKv -> SpaceMonoFontFamily
                            else -> GeistFontFamily
                        },
                        fontSize = if (isCodeOrKv) 13.sp else 14.sp,
                        lineHeight = if (isCodeOrKv) 20.sp else 21.sp,
                        color = if (isUrl) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                        textDirection = TextDirection.Content
                    ),
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(12.dp)
                )
            }

            // Attachment Download Chips (single file: direct download; multi-file: first filename + "+N" button opening all-files dialog)
            val attachments = remember(logWithCat) { logWithCat.effectiveAttachments() }
            if (attachments.isNotEmpty()) {
                val attachmentIconColor = resolveAttachmentIconColor()
                val attachmentNameColor = resolveAttachmentTextColor()
                if (attachments.size == 1) {
                    val att = attachments.first()
                    val displayAttachmentName = FileUtils.resolveLegacyDisplayName(
                        storedFileName = att.filePath.substringAfterLast("/"),
                        attachmentName = att.fileName
                    )
                    val sizeLabel = FileUtils.formatFileSize(att.fileSize)
                    Surface(
                        onClick = { onDownloadClick(att) },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.widthIn(max = 300.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "Save $displayAttachmentName",
                                tint = attachmentIconColor,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (sizeLabel.isNotEmpty()) "$displayAttachmentName · $sizeLabel" else displayAttachmentName,
                                fontFamily = SpaceMonoFontFamily,
                                fontSize = 11.sp,
                                color = attachmentNameColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else {
                    val firstAtt = attachments.first()
                    val firstDisplayName = FileUtils.resolveLegacyDisplayName(
                        storedFileName = firstAtt.filePath.substringAfterLast("/"),
                        attachmentName = firstAtt.fileName
                    )
                    var showAllAttachmentsDialog by remember(log.id, attachments.size) { mutableStateOf(false) }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            onClick = { onDownloadClick(firstAtt) },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = "Save $firstDisplayName",
                                    tint = attachmentIconColor,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = firstDisplayName,
                                    fontFamily = SpaceMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = attachmentNameColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Surface(
                            onClick = { showAllAttachmentsDialog = true },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.testTag("log_attachments_more_${log.id}")
                        ) {
                            Text(
                                text = "+${attachments.size - 1}",
                                fontFamily = SpaceMonoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }

                    if (showAllAttachmentsDialog) {
                        AlertDialog(
                            onDismissRequest = { showAllAttachmentsDialog = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(20.dp),
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AttachFile,
                                        contentDescription = null,
                                        tint = attachmentIconColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "Attachments (${attachments.size})",
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 17.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            },
                            text = {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 320.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    attachments.forEach { att ->
                                        val displayAttachmentName = FileUtils.resolveLegacyDisplayName(
                                            storedFileName = att.filePath.substringAfterLast("/"),
                                            attachmentName = att.fileName
                                        )
                                        val sizeLabel = FileUtils.formatFileSize(att.fileSize)
                                        Surface(
                                            onClick = { onDownloadClick(att) },
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.InsertDriveFile,
                                                    contentDescription = null,
                                                    tint = attachmentIconColor,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = displayAttachmentName,
                                                        fontFamily = SpaceMonoFontFamily,
                                                        fontSize = 12.sp,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (sizeLabel.isNotEmpty()) {
                                                        Text(
                                                            text = sizeLabel,
                                                            fontFamily = SpaceMonoFontFamily,
                                                            fontSize = 10.sp,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                                Icon(
                                                    imageVector = Icons.Default.Download,
                                                    contentDescription = "Download $displayAttachmentName",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showAllAttachmentsDialog = false }) {
                                    Text("Close")
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun downloadAttachment(
    context: Context,
    path: String,
    attachmentName: String?,
    viewModel: LogViewModel
) {
    val file = File(path)
    if (file.exists()) {
        try {
            val originalName = FileUtils.resolveLegacyDisplayName(
                storedFileName = file.name,
                attachmentName = attachmentName
            )
            val mimeType = FileUtils.getMimeType(originalName)

            val resolver = context.contentResolver
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, originalName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
            }
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
            } else {
                val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val destFile = FileUtils.createUniqueFile(downloadDir, originalName)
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
    } else {
        viewModel.showToast("Attachment file not found", isError = true)
    }
}

private fun fmtTimeRelative(timestamp: Long): String {
    val diff = System.currentTimeMillis() - timestamp
    val seconds = diff / 1000
    val minutes = seconds / 60
    val hours = minutes / 60
    val days = hours / 24

    return when {
        seconds < 60 -> "Just now"
        minutes < 60 -> "${minutes}m ago"
        hours < 24 -> "${hours}h ago"
        days < 7 -> "${days}d ago"
        else -> {
            val sdf = SimpleDateFormat("MMM dd", Locale.getDefault())
            sdf.format(Date(timestamp))
        }
    }
}
