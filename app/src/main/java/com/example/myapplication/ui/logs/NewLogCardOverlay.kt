package com.example.myapplication.ui.logs

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myapplication.data.LogWithCategory
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.Tag
import com.example.myapplication.ui.theme.GeistFontFamily
import com.example.myapplication.ui.theme.SpaceGroteskFontFamily
import com.example.myapplication.ui.theme.SpaceMonoFontFamily
import com.example.myapplication.ui.theme.VazirmatnFontFamily
import com.example.myapplication.ui.theme.containsRtlScript
import com.example.myapplication.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private val QUICK_TAG_PALETTE = listOf(
    "#4D8EFF", "#4EDEA3", "#D0BCFF", "#FFB786",
    "#FFB2BE", "#10B981", "#F59E0B", "#8C909F"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewLogCardOverlay(
    visible: Boolean,
    viewModel: LogViewModel,
    existingLogWithCat: LogWithCategory?,
    onDismiss: () -> Unit
) {
    val categories by viewModel.allCategories.collectAsState()
    val allTags by viewModel.allTags.collectAsState()
    val databaseMode by viewModel.databaseMode.collectAsState()
    val userId by viewModel.userId.collectAsState()
    val isSupabaseMode = databaseMode == DatabaseMode.SUPABASE

    val existingLog = existingLogWithCat?.log

    var message by remember(visible, existingLog?.id) { mutableStateOf(existingLog?.message ?: "") }
    var selectedCategoryId by remember(visible, existingLog?.id) {
        mutableStateOf(existingLog?.categoryId ?: "")
    }
    var selectedTagIds by remember(visible, existingLog?.id) {
        mutableStateOf(existingLogWithCat?.tags?.map { it.id }?.toSet() ?: emptySet())
    }
    var tagInput by remember(visible, existingLog?.id) { mutableStateOf("") }
    var pendingTagCreates by remember(visible, existingLog?.id) { mutableStateOf<Set<String>>(emptySet()) }
    var pinned by remember(visible, existingLog?.id) { mutableStateOf(existingLog?.pinned ?: false) }
    var attachmentPath by remember(visible, existingLog?.id) { mutableStateOf(existingLog?.attachmentPath) }
    var attachmentName by remember(visible, existingLog?.id) { mutableStateOf(existingLog?.attachmentName) }
    var attachmentSize by remember(visible, existingLog?.id) { mutableStateOf(existingLog?.attachmentSize) }

    LaunchedEffect(visible, categories) {
        if (visible && selectedCategoryId.isBlank() && existingLog == null && categories.isNotEmpty()) {
            val generalCat = categories.find { it.name.equals("General", ignoreCase = true) }
            selectedCategoryId = generalCat?.id ?: categories.first().id
        }
    }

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
                val color = QUICK_TAG_PALETTE[(allTags.size + pendingTagCreates.size) % QUICK_TAG_PALETTE.size]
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

    if (visible) {
        BackHandler(onBack = onDismiss)
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.70f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut()
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 24.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 480.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                        .testTag("new_log_card_overlay")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Drag Pill + Header Row
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .width(40.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.outlineVariant)
                                    .align(Alignment.CenterHorizontally)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.EditNote,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        text = if (existingLog == null) "New Log" else "Edit Log",
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 20.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                Surface(
                                    onClick = onDismiss,
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Close new log card",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Message Input + Live Character Counter
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Message",
                                    fontFamily = GeistFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${message.length} chars",
                                    fontFamily = SpaceMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }

                            var msgFocused by remember { mutableStateOf(false) }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                border = BorderStroke(
                                    1.dp,
                                    if (msgFocused) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 112.dp, max = 200.dp)
                            ) {
                                Box(modifier = Modifier.padding(12.dp)) {
                                    if (message.isEmpty()) {
                                        Text(
                                            text = "Write a log note, command snippet, link, or event...",
                                            fontFamily = SpaceMonoFontFamily,
                                            fontSize = 13.sp,
                                            lineHeight = 20.sp,
                                            color = MaterialTheme.colorScheme.outline
                                        )
                                    }
                                    BasicTextField(
                                        value = message,
                                        onValueChange = { message = it },
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        textStyle = TextStyle(
                                            fontFamily = if (containsRtlScript(message)) VazirmatnFontFamily else SpaceMonoFontFamily,
                                            fontSize = 13.sp,
                                            lineHeight = 20.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textDirection = TextDirection.Content
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 88.dp)
                                            .onFocusChanged { msgFocused = it.isFocused }
                                            .testTag("log_message_input")
                                    )
                                }
                            }
                        }

                        // Category + Pin Compact 2-Column Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            var categoryMenuExpanded by remember { mutableStateOf(false) }
                            val currentCat = categories.find { it.id == selectedCategoryId }
                            val currentCatColor = currentCat?.let { resolveCategoryColor(it.name, it.color) }
                            Box(modifier = Modifier.weight(1f)) {
                                Surface(
                                    onClick = { categoryMenuExpanded = true },
                                    shape = RoundedCornerShape(12.dp),
                                    color = currentCatColor?.copy(alpha = 0.10f) ?: MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        1.dp,
                                        currentCatColor?.copy(alpha = 0.45f) ?: MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .testTag("log_category_selector")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (currentCatColor != null) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(currentCatColor)
                                                )
                                            }
                                            Text(
                                                text = currentCat?.name ?: "Uncategorized",
                                                fontFamily = GeistFontFamily,
                                                fontSize = 13.sp,
                                                fontWeight = if (currentCat != null) FontWeight.Medium else FontWeight.Normal,
                                                color = currentCatColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowDown,
                                            contentDescription = "Select category",
                                            tint = currentCatColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = categoryMenuExpanded,
                                    onDismissRequest = { categoryMenuExpanded = false },
                                    modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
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

                            // Pin to top compact button
                            Surface(
                                onClick = { pinned = !pinned },
                                shape = RoundedCornerShape(12.dp),
                                color = if (pinned) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    1.dp,
                                    if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .testTag("pin_log_checkbox")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PushPin,
                                        contentDescription = null,
                                        tint = if (pinned) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Pin to top",
                                        fontFamily = GeistFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.sp,
                                        color = if (pinned) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        // Tags Input + Selected Tags + Quick Pills
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            var tagFocused by remember { mutableStateOf(false) }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    1.dp,
                                    if (tagFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    if (tagInput.isEmpty()) {
                                        Text(
                                            text = "Tags: prod, nginx, backup...",
                                            fontFamily = SpaceMonoFontFamily,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.outline
                                        )
                                    }
                                    BasicTextField(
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
                                        singleLine = true,
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        textStyle = TextStyle(
                                            fontFamily = SpaceMonoFontFamily,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurface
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
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { tagFocused = it.isFocused }
                                            .testTag("log_tags_input")
                                    )
                                }
                            }

                            // Selected tags removable pills
                            val selectedTagsList = allTags.filter { selectedTagIds.contains(it.id) }
                            if (selectedTagsList.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    selectedTagsList.forEach { tag ->
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = "#${tag.name}",
                                                    fontFamily = SpaceMonoFontFamily,
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = "Remove #${tag.name}",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier
                                                        .size(13.dp)
                                                        .clickable { selectedTagIds = selectedTagIds - tag.id }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Quick tag pills
                            if (allTags.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    allTags.forEach { tag ->
                                        val isSelected = selectedTagIds.contains(tag.id)
                                        val tagColor = parseColor(tag.color)
                                        Surface(
                                            onClick = {
                                                selectedTagIds = if (isSelected) selectedTagIds - tag.id else selectedTagIds + tag.id
                                            },
                                            shape = CircleShape,
                                            color = if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow,
                                            border = BorderStroke(
                                                1.dp,
                                                if (isSelected) tagColor.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant
                                            )
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "#",
                                                    fontFamily = SpaceMonoFontFamily,
                                                    fontSize = 11.sp,
                                                    color = tagColor
                                                )
                                                Text(
                                                    text = tag.name,
                                                    fontFamily = SpaceMonoFontFamily,
                                                    fontSize = 11.sp,
                                                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Attachment Row (Local SQLite mode only)
                        if (!isSupabaseMode) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    onClick = { filePicker.launch("*/*") },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .testTag("attach_file_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        val attachedIconTint = resolveAttachmentIconColor()
                                        val attachedFileTextColor = resolveAttachmentTextColor()
                                        Icon(
                                            imageVector = Icons.Default.AttachFile,
                                            contentDescription = null,
                                            tint = if (attachmentPath != null) attachedIconTint else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = attachmentName ?: attachmentPath?.substringAfterLast("/") ?: "Attach File",
                                            fontFamily = GeistFontFamily,
                                            fontSize = 12.sp,
                                            color = if (attachmentPath != null) attachedFileTextColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                if (attachmentPath != null) {
                                    Surface(
                                        onClick = {
                                            attachmentPath = null
                                            attachmentName = null
                                            attachmentSize = null
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Default.Delete,
                                                contentDescription = "Remove File",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Card Action Footer
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                onClick = onDismiss,
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .testTag("cancel_log_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "Cancel",
                                        fontFamily = GeistFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            val saveEnabled = message.isNotBlank()
                            Button(
                                onClick = {
                                    val uid = userId ?: ""
                                    val now = System.currentTimeMillis()
                                    val effectiveAttachmentPath = if (isSupabaseMode) existingLog?.attachmentPath else attachmentPath
                                    val effectiveAttachmentName = if (isSupabaseMode) {
                                        existingLog?.attachmentName
                                    } else {
                                        attachmentName ?: attachmentPath?.substringAfterLast("/") ?: existingLog?.attachmentName
                                    }
                                    val effectiveAttachmentSize = if (isSupabaseMode) {
                                        existingLog?.attachmentSize
                                    } else {
                                        attachmentSize ?: existingLog?.attachmentSize
                                    }
                                    val log = LogEntry(
                                        id = existingLog?.id ?: UUID.randomUUID().toString(),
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
                                        isNew = (existingLog == null)
                                    )
                                    onDismiss()
                                },
                                enabled = saveEnabled,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    disabledContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                                    disabledContentColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.4f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .testTag("save_log_button")
                            ) {
                                Text(
                                    text = "Save Log",
                                    fontFamily = GeistFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
