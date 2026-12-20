package com.example.myapplication.ui.logs

import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myapplication.data.UserManager
import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.model.User
import com.example.myapplication.data.supabase.SupabaseConnectionStatus
import com.example.myapplication.data.supabase.SupabaseManager
import com.example.myapplication.service.LogServerService
import com.example.myapplication.ui.components.CloudProviderConfigDialog
import com.example.myapplication.ui.theme.SpaceGroteskFontFamily
import com.example.myapplication.ui.theme.SpaceMonoFontFamily

fun parseColor(colorString: String): Color {
    return try {
        Color(android.graphics.Color.parseColor(colorString))
    } catch (_: Exception) {
        Color(0xFF8C909F)
    }
}

@Composable
fun resolveCategoryColor(categoryName: String?, storedColorHex: String?): Color? {
    if (categoryName.equals("General", ignoreCase = true)) {
        val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        return if (isDark) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary
    }
    return storedColorHex?.takeIf { it.isNotBlank() }?.let { parseColor(it) }
}

@Composable
fun resolveAttachmentIconColor(): Color {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val accentColor = if (isDark) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary
    return lerp(MaterialTheme.colorScheme.onSurface, accentColor, if (isDark) 0.62f else 0.78f)
}

@Composable
fun resolveAttachmentTextColor(): Color {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val accentColor = if (isDark) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary
    return lerp(MaterialTheme.colorScheme.onSurface, accentColor, if (isDark) 0.36f else 0.60f)
}

fun startServer(context: Context, port: Int) {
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

fun restartServer(context: Context, port: Int) {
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

fun stopServer(context: Context) {
    val intent = Intent(context, LogServerService::class.java)
    intent.action = LogServerService.ACTION_STOP
    context.stopService(intent)
}

@Composable
fun FloatingToastPill(
    toast: UiToast,
    onDismiss: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bgColor = when {
        toast.isError && isDark -> Color(0xFF261217)
        toast.isError -> Color(0xFFFEF2F2)
        isDark -> Color(0xFF12231D)
        else -> Color(0xFFECFDF5)
    }
    val borderColor = when {
        toast.isError && isDark -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
        toast.isError -> Color(0xFFDC2626).copy(alpha = 0.45f)
        isDark -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
        else -> Color(0xFF059669).copy(alpha = 0.45f)
    }
    val textColor = when {
        toast.isError && isDark -> MaterialTheme.colorScheme.error
        toast.isError -> Color(0xFF991B1B)
        isDark -> MaterialTheme.colorScheme.secondary
        else -> Color(0xFF065F46)
    }

    Surface(
        onClick = onDismiss,
        shape = RoundedCornerShape(12.dp),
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

@Composable
fun DeleteLogConfirmDialog(
    log: LogEntry,
    onDismiss: () -> Unit,
    onConfirm: (LogEntry) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "Delete Log",
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Text("Are you sure you want to delete this log entry? This action cannot be undone.")
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(log) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        shape = RoundedCornerShape(20.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
fun DatabaseSourceDialog(
    viewModel: LogViewModel,
    context: Context,
    databaseMode: DatabaseMode,
    supabaseConnectionStatus: SupabaseConnectionStatus,
    isSwitchingDatabase: Boolean,
    databaseSwitchError: String?,
    currentUsername: String?,
    onDismiss: () -> Unit
) {
    val cloudProvider by viewModel.cloudProvider.collectAsState()
    val cloudProviderOverrides by viewModel.cloudProviderOverrides.collectAsState()
    val cloudProviderConfigs by viewModel.cloudProviderConfigs.collectAsState()
    var showConfigDialog by remember { mutableStateOf(false) }
    val activeCloudConfig = cloudProviderConfigs[cloudProvider] ?: SupabaseManager.getProviderConfig(cloudProvider)
    val cloudConfigured = activeCloudConfig.isConfigured()

    LaunchedEffect(cloudProvider) {
        viewModel.clearDatabaseSwitchError()
        viewModel.checkSupabaseConnection()
    }

    if (showConfigDialog) {
        CloudProviderConfigDialog(
            provider = cloudProvider,
            currentOverride = cloudProviderOverrides[cloudProvider],
            onDismiss = { showConfigDialog = false },
            onSave = { url, anonKey, onDone ->
                viewModel.saveCloudProviderConfig(cloudProvider, url, anonKey) { ok, err ->
                    if (ok) {
                        viewModel.checkSupabaseConnection()
                    }
                    onDone(ok, err)
                }
            }
        )
    }

    val selectCloud: (CloudProvider) -> Unit = { targetProvider ->
        if (!isSwitchingDatabase) {
            viewModel.switchDatabaseMode(DatabaseMode.SUPABASE, targetProvider) { ok, err ->
                if (ok) {
                    onDismiss()
                    Toast.makeText(context, "Connected to ${targetProvider.label}", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, err ?: "Cannot connect to ${targetProvider.shortLabel}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val selectLocal: () -> Unit = {
        if (!isSwitchingDatabase) {
            viewModel.switchDatabaseMode(DatabaseMode.LOCAL) { ok, _ ->
                if (ok) onDismiss()
            }
        }
    }

    val isSupabaseConnected = supabaseConnectionStatus is SupabaseConnectionStatus.Connected

    AlertDialog(
        onDismissRequest = { if (!isSwitchingDatabase) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(20.dp),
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
                        isSupabaseConnected -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "Select Database Source",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Choose Local SQLite, Supabase, or Arianet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val isLocalSelected = databaseMode == DatabaseMode.LOCAL
                        Surface(
                            onClick = selectLocal,
                            shape = RoundedCornerShape(8.dp),
                            color = if (isLocalSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("dialog_mode_local_button")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
                                Text(
                                    text = "Local",
                                    fontSize = 12.sp,
                                    fontWeight = if (isLocalSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isLocalSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        CloudProvider.entries.forEach { provider ->
                            val selected = databaseMode == DatabaseMode.SUPABASE && cloudProvider == provider
                            Surface(
                                onClick = { selectCloud(provider) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("dialog_provider_${provider.id}_button")
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
                                    Text(
                                        text = provider.shortLabel,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                val (statusDesc, statusColor) = if (databaseMode == DatabaseMode.LOCAL) {
                    "Stored offline on device (SQLite)" to MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    when (val st = supabaseConnectionStatus) {
                        is SupabaseConnectionStatus.Checking ->
                            "Checking ${cloudProvider.shortLabel} connection..." to MaterialTheme.colorScheme.primary
                        is SupabaseConnectionStatus.Connected ->
                            "Connected • User: ${st.username ?: currentUsername ?: "active"}" to MaterialTheme.colorScheme.secondary
                        is SupabaseConnectionStatus.Disconnected ->
                            st.message to MaterialTheme.colorScheme.error
                        is SupabaseConnectionStatus.SessionRequired ->
                            st.message to MaterialTheme.colorScheme.error
                        is SupabaseConnectionStatus.NotConfigured ->
                            st.message to MaterialTheme.colorScheme.error
                        is SupabaseConnectionStatus.Idle -> {
                            if (cloudConfigured) {
                                "Checking ${cloudProvider.shortLabel} connection..." to MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                "${cloudProvider.label} is not configured yet" to MaterialTheme.colorScheme.error
                            }
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isSwitchingDatabase || (databaseMode == DatabaseMode.SUPABASE && supabaseConnectionStatus is SupabaseConnectionStatus.Checking)) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (databaseMode == DatabaseMode.LOCAL) "Local Database (SQLite)" else cloudProvider.label,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 13.5.sp
                            )
                            Text(statusDesc, fontSize = 11.sp, color = statusColor)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (databaseMode == DatabaseMode.LOCAL) {
                            "Offline workspace"
                        } else {
                            "Public signup & OTP enabled"
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = { showConfigDialog = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("dialog_configure_cloud_button")
                    ) {
                        Text("Configure Endpoint", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                if (!databaseSwitchError.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = databaseSwitchError,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            TextButton(
                                onClick = { viewModel.checkSupabaseConnection() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)
                            ) {
                                Text("Retry Check", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text("Database Sync Actions", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            viewModel.syncLocalToSupabase(context)
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.primary
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text("Local -> Cloud", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }

                    OutlinedButton(
                        onClick = {
                            viewModel.syncSupabaseToLocal(context)
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.primary
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text("Cloud -> Local", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSwitchingDatabase
            ) {
                Text("Done", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

@Composable
fun AddCategoryDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf("#4D8EFF") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        title = { Text("New Category", fontFamily = SpaceGroteskFontFamily, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Category Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = obsidianDialogFieldColors()
                )
                OutlinedTextField(
                    value = color,
                    onValueChange = { color = it },
                    label = { Text("Color (Hex)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    textStyle = LocalTextStyle.current.copy(fontFamily = SpaceMonoFontFamily),
                    colors = obsidianDialogFieldColors()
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
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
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
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
        shape = RoundedCornerShape(20.dp),
        title = { Text("Delete Category", fontFamily = SpaceGroteskFontFamily, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Select a category to delete. Logs in this category will become uncategorized.", color = MaterialTheme.colorScheme.onSurfaceVariant)

                var expanded by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(
                        onClick = { expanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            selectedCategory?.let { cat ->
                                val dotColor = resolveCategoryColor(cat.name, cat.color) ?: parseColor(cat.color)
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                            }
                            Text(selectedCategory?.name ?: "Select Category")
                        }
                    }
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        categories.forEach { cat ->
                            val dotColor = resolveCategoryColor(cat.name, cat.color) ?: parseColor(cat.color)
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(dotColor)
                                        )
                                        Text(cat.name, color = MaterialTheme.colorScheme.onSurface)
                                    }
                                },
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
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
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
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
    var color by remember { mutableStateOf("#4EDEA3") }
    val swatches = listOf("#4D8EFF", "#4EDEA3", "#D0BCFF", "#FFB786", "#FFB2BE", "#8C909F", "#FFB4AB")

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        title = { Text("New Tag", fontFamily = SpaceGroteskFontFamily, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tag Name") },
                    placeholder = { Text("e.g. urgent") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    textStyle = LocalTextStyle.current.copy(fontFamily = SpaceMonoFontFamily),
                    colors = obsidianDialogFieldColors()
                )
                OutlinedTextField(
                    value = color,
                    onValueChange = { color = it },
                    label = { Text("Color (Hex)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    textStyle = LocalTextStyle.current.copy(fontFamily = SpaceMonoFontFamily),
                    colors = obsidianDialogFieldColors()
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
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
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
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
        shape = RoundedCornerShape(20.dp),
        title = { Text("Delete Tag", fontFamily = SpaceGroteskFontFamily, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Select a tag to delete. It will be removed from all logs.", color = MaterialTheme.colorScheme.onSurfaceVariant)

                var expanded by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(
                        onClick = { expanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Text(selectedTag?.let { "#${it.name}" } ?: "Select Tag", fontFamily = SpaceMonoFontFamily)
                    }
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        tags.forEach { tag ->
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(parseColor(tag.color)))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("#${tag.name}", color = MaterialTheme.colorScheme.onSurface, fontFamily = SpaceMonoFontFamily)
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
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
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
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
        shape = RoundedCornerShape(20.dp),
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
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (forced) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = "An administrator requires you to update your password before continuing.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface,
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
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("current_password_input"),
                    colors = obsidianDialogFieldColors()
                )
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it; errorMessage = null },
                    label = { Text("New Password (min $minPasswordLength chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("new_password_input"),
                    colors = obsidianDialogFieldColors()
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it; errorMessage = null },
                    label = { Text("Confirm New Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("confirm_password_input"),
                    colors = obsidianDialogFieldColors()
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
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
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
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
fun DeleteAccountDialog(
    username: String,
    databaseMode: DatabaseMode,
    onDismiss: () -> Unit,
    onConfirm: (currentPassword: String, onError: (String) -> Unit) -> Unit,
    cloudProvider: CloudProvider = CloudProvider.SUPABASE
) {
    var currentPassword by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isDeleting by remember { mutableStateOf(false) }

    val scopeText = if (databaseMode == DatabaseMode.SUPABASE) {
        "This permanently deletes your cloud account ($username) and all synced logs, categories, tags, sessions, and API tokens from ${cloudProvider.label}. This action cannot be undone."
    } else {
        "This permanently deletes your local account ($username) and all local logs, categories, tags, attachments, and API tokens from this device. This action cannot be undone."
    }

    AlertDialog(
        onDismissRequest = { if (!isDeleting) onDismiss() },
        shape = RoundedCornerShape(20.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Delete Account",
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = scopeText,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = currentPassword,
                    onValueChange = {
                        currentPassword = it
                        errorMessage = null
                    },
                    label = { Text("Confirm Current Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    enabled = !isDeleting,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("delete_account_password_input"),
                    colors = obsidianDialogFieldColors()
                )
                errorMessage?.let { err ->
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (currentPassword.isBlank()) {
                        errorMessage = "Enter your current password to confirm."
                        return@Button
                    }
                    isDeleting = true
                    onConfirm(currentPassword) { msg ->
                        isDeleting = false
                        errorMessage = msg
                    }
                },
                enabled = !isDeleting,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_delete_account_button")
            ) {
                Text(if (isDeleting) "Deleting..." else "Delete Permanently")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isDeleting,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("cancel_delete_account_button")
            ) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
    ) -> Unit,
    cloudProvider: CloudProvider = CloudProvider.SUPABASE
) {
    var newUsername by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var requirePasswordChange by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isCreating by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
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
                    Text(
                        "Admin User Management",
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 17.sp
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh users", modifier = Modifier.size(18.dp))
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (databaseMode == DatabaseMode.SUPABASE) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = "Public signup is closed. The production CMS RPC API does not expose user listing or account creation from client apps. Manage user accounts directly in your ${cloudProvider.label} backend.",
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
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("admin_new_username_input"),
                        colors = obsidianDialogFieldColors()
                    )

                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it; errorMessage = null },
                        label = { Text("Initial Password (min 6 chars)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("admin_new_password_input"),
                        colors = obsidianDialogFieldColors()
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
                                newPassword.length < 6 -> errorMessage = "Password must be at least 6 characters"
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
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("admin_create_user_button")
                    ) {
                        Text(if (isCreating) "Creating..." else "Create Account")
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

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
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Text(
                                                text = "ADMIN",
                                                fontSize = 10.sp,
                                                fontFamily = SpaceMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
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
                Text("Close", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
        shape = RoundedCornerShape(20.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Lan,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Web Server Port", fontFamily = SpaceGroteskFontFamily, fontWeight = FontWeight.SemiBold)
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
                    shape = RoundedCornerShape(12.dp),
                    isError = portInput.isNotEmpty() && !isValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = LocalTextStyle.current.copy(fontFamily = SpaceMonoFontFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("server_port_input"),
                    colors = obsidianDialogFieldColors()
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
                            label = {
                                Text(
                                    preset.toString(),
                                    fontSize = 11.sp,
                                    fontFamily = SpaceMonoFontFamily
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (isServerRunning) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = "Server is currently running on port $activePort. Saving will restart it on the new port.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurface,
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
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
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
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun obsidianDialogFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    cursorColor = MaterialTheme.colorScheme.primary
)
