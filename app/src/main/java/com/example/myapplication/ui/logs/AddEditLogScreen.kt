package com.example.myapplication.ui.logs

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.Tag
import com.example.myapplication.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private val TAG_COLOR_PALETTE = listOf(
    "#3b82f6", "#f59e0b", "#10b981", "#8b5cf6",
    "#ec4899", "#06b6d4", "#ef4444", "#64748b"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddEditLogScreen(
    viewModel: LogViewModel,
    logId: String? = null,
    onBack: () -> Unit
) {
    val categories by viewModel.allCategories.collectAsState()
    val allTags by viewModel.allTags.collectAsState()
    val logs by viewModel.filteredLogs.collectAsState()
    val databaseMode by viewModel.databaseMode.collectAsState()
    val userId by viewModel.userId.collectAsState()

    val isSupabaseMode = databaseMode == DatabaseMode.SUPABASE

    val existingLogWithDetails = remember(logId, logs) {
        if (logId != null) logs.find { it.log.id == logId } else null
    }
    val existingLog = existingLogWithDetails?.log

    var message by remember(existingLog) { mutableStateOf(existingLog?.message ?: "") }
    var selectedCategoryId by remember(existingLog) {
        mutableStateOf(existingLog?.categoryId ?: "")
    }
    var selectedTagIds by remember(existingLogWithDetails) {
        mutableStateOf(existingLogWithDetails?.tags?.map { it.id }?.toSet() ?: emptySet())
    }
    var tagInput by remember { mutableStateOf("") }
    var pendingTagCreates by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(categories) {
        if (selectedCategoryId.isBlank() && existingLog == null && categories.isNotEmpty()) {
            val generalCat = categories.find { it.name.equals("General", ignoreCase = true) }
            selectedCategoryId = generalCat?.id ?: categories.first().id
        }
    }

    var pinned by remember(existingLog) { mutableStateOf(existingLog?.pinned ?: false) }
    var attachmentPath by remember(existingLog) { mutableStateOf(existingLog?.attachmentPath) }
    var attachmentName by remember(existingLog) { mutableStateOf(existingLog?.attachmentName) }
    var attachmentSize by remember(existingLog) { mutableStateOf(existingLog?.attachmentSize) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (!isSupabaseMode && uri != null) {
            scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    FileUtils.saveFileToInternal(context, uri)
                }
                if (saved != null) {
                    attachmentPath = saved.filePath
                    attachmentName = saved.fileName
                    attachmentSize = saved.fileSize
                }
            }
        }
    }

    fun commitTagTokens(tokens: List<String>) {
        val uid = userId ?: ""
        tokens.forEach { raw ->
            val cleanName = raw.trim().removePrefix("#").trim()
            if (cleanName.isEmpty()) return@forEach
            val existing = allTags.find { it.name.equals(cleanName, ignoreCase = true) }
            if (existing != null) {
                selectedTagIds = selectedTagIds + existing.id
            } else if (pendingTagCreates.none { it.equals(cleanName, ignoreCase = true) }) {
                pendingTagCreates = pendingTagCreates + cleanName
                val color = TAG_COLOR_PALETTE[(allTags.size + pendingTagCreates.size) % TAG_COLOR_PALETTE.size]
                val newTag = Tag(
                    id = UUID.randomUUID().toString(),
                    userId = uid,
                    name = cleanName,
                    color = color
                )
                viewModel.insertTag(newTag, silent = true) { createdId ->
                    selectedTagIds = selectedTagIds + createdId
                    pendingTagCreates = pendingTagCreates.filterNot { it.equals(cleanName, ignoreCase = true) }.toSet()
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (logId == null) "New Log" else "Edit Log",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.surface
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 18.dp, vertical = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Message
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Message",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 150.dp)
                        .testTag("log_message_input"),
                    placeholder = {
                        Text(
                            text = "Write a log note, command snippet, link, or event...",
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp
                        )
                    },
                    textStyle = LocalTextStyle.current.copy(
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedContainerColor = MaterialTheme.colorScheme.background,
                        focusedContainerColor = MaterialTheme.colorScheme.background,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        cursorColor = MaterialTheme.colorScheme.primary
                    ),
                    shape = RoundedCornerShape(10.dp)
                )
            }

            // Category + Pin to top of feed (side by side)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Category",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    var categoryMenuExpanded by remember { mutableStateOf(false) }
                    Box {
                        Surface(
                            onClick = { categoryMenuExpanded = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 46.dp)
                                .testTag("log_category_selector"),
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.background,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val currentCat = categories.find { it.id == selectedCategoryId }
                                Text(
                                    text = currentCat?.name ?: "Uncategorized",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = "Select category",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = categoryMenuExpanded,
                            onDismissRequest = { categoryMenuExpanded = false },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                        ) {
                            DropdownMenuItem(
                                text = { Text("Uncategorized", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                onClick = {
                                    selectedCategoryId = ""
                                    categoryMenuExpanded = false
                                }
                            )
                            categories.forEach { cat ->
                                val catDotColor = resolveCategoryColor(cat.name, cat.color) ?: parseColor(cat.color)
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(catDotColor)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(cat.name, color = MaterialTheme.colorScheme.onSurface)
                                        }
                                    },
                                    onClick = {
                                        selectedCategoryId = cat.id
                                        categoryMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .heightIn(min = 46.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { pinned = !pinned }
                        .padding(horizontal = 4.dp, vertical = 8.dp)
                        .testTag("pin_log_checkbox"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = pinned,
                        onCheckedChange = { pinned = it },
                        modifier = Modifier.size(20.dp),
                        colors = CheckboxDefaults.colors(
                            checkedColor = MaterialTheme.colorScheme.primary,
                            uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Default.PushPin,
                        contentDescription = null,
                        tint = Color(0xFFEAB308),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Pin to top of feed",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }

            // Tags (press Enter or comma to add) + Existing chips
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Tags (press Enter or comma to add)",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                OutlinedTextField(
                    value = tagInput,
                    onValueChange = { next ->
                        if (next.contains(',') || next.contains('\n')) {
                            val parts = next.split(',', '\n')
                            commitTagTokens(parts.dropLast(1))
                            tagInput = parts.last()
                        } else {
                            tagInput = next
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("log_tags_input"),
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "prod, nginx, backup...",
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp
                        )
                    },
                    textStyle = LocalTextStyle.current.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (tagInput.isNotBlank()) {
                                commitTagTokens(tagInput.split(',', '\n'))
                                tagInput = ""
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedContainerColor = MaterialTheme.colorScheme.background,
                        focusedContainerColor = MaterialTheme.colorScheme.background,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        cursorColor = MaterialTheme.colorScheme.primary
                    ),
                    shape = RoundedCornerShape(8.dp)
                )

                FlowRow(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier.height(30.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = "Existing:",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                    if (allTags.isEmpty()) {
                        Box(
                            modifier = Modifier.height(30.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = "none yet",
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        allTags.forEach { tag ->
                            val isSelected = selectedTagIds.contains(tag.id)
                            val tagColor = parseColor(tag.color)
                            Surface(
                                onClick = {
                                    selectedTagIds = if (isSelected) {
                                        selectedTagIds - tag.id
                                    } else {
                                        selectedTagIds + tag.id
                                    }
                                },
                                shape = RoundedCornerShape(6.dp),
                                color = if (isSelected) tagColor.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) tagColor.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outline
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = "#",
                                        color = tagColor,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = tag.name,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Attachment (enabled only in Local SQLite mode; disabled/hidden when connected to Supabase)
            if (!isSupabaseMode) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Attachment",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { filePicker.launch("*/*") },
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("attach_file_button"),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.background,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.AttachFile,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (attachmentPath != null) "Change File" else "Attach File", fontSize = 13.sp)
                        }

                        if (attachmentPath != null) {
                            IconButton(
                                onClick = {
                                    attachmentPath = null
                                    attachmentName = null
                                    attachmentSize = null
                                },
                                colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) {
                                Icon(imageVector = Icons.Default.Delete, contentDescription = "Remove File")
                            }
                        }
                    }

                    if (attachmentPath != null) {
                        val displayFileName = attachmentName ?: attachmentPath?.substringAfterLast("/") ?: "Attachment"
                        val fileTextColor = resolveAttachmentTextColor()
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(
                                text = "File: $displayFileName",
                                color = fileTextColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Footer actions: Cancel + Save Log
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier
                        .height(44.dp)
                        .testTag("cancel_log_button"),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Text("Cancel", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }

                Button(
                    onClick = {
                        val uid = userId ?: ""
                        val now = System.currentTimeMillis()
                        val effectiveAttachmentPath = if (isSupabaseMode) existingLog?.attachmentPath else attachmentPath
                        val effectiveAttachmentName = if (isSupabaseMode) {
                            existingLog?.attachmentName
                        } else {
                            attachmentName
                                ?: attachmentPath?.substringAfterLast("/")
                                ?: existingLog?.attachmentName
                        }
                        val effectiveAttachmentSize = if (isSupabaseMode) {
                            existingLog?.attachmentSize
                        } else {
                            attachmentSize ?: existingLog?.attachmentSize
                        }
                        val log = LogEntry(
                            id = logId ?: UUID.randomUUID().toString(),
                            userId = uid,
                            message = message.trim(),
                            categoryId = selectedCategoryId.takeIf { it.isNotBlank() },
                            pinned = pinned,
                            attachmentName = effectiveAttachmentName,
                            attachmentPath = effectiveAttachmentPath,
                            attachmentSize = effectiveAttachmentSize,
                            createdAt = existingLog?.createdAt ?: now,
                            updatedAt = now
                        )
                        val pendingNames = tagInput
                            .split(',', '\n')
                            .map { it.trim().removePrefix("#").trim() }
                            .filter { it.isNotEmpty() }
                        viewModel.saveLogWithTags(
                            log = log,
                            selectedTagIds = selectedTagIds.toList(),
                            pendingTagNames = pendingNames,
                            isNew = (logId == null)
                        )
                        onBack()
                    },
                    modifier = Modifier
                        .height(44.dp)
                        .testTag("save_log_button"),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    enabled = message.isNotBlank()
                ) {
                    Text("Save Log", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
    }
}
