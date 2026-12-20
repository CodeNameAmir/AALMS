package com.example.myapplication.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.data.model.CloudProviderConfig
import com.example.myapplication.data.model.CloudProviderValidation
import com.example.myapplication.data.supabase.SupabaseManager
import com.example.myapplication.ui.theme.GeistFontFamily
import com.example.myapplication.ui.theme.SpaceGroteskFontFamily
import com.example.myapplication.ui.theme.SpaceMonoFontFamily

@Composable
fun CloudProviderConfigDialog(
    provider: CloudProvider,
    currentOverride: CloudProviderConfig?,
    onDismiss: () -> Unit,
    onSave: (url: String, anonKey: String, onDone: (Boolean, String?) -> Unit) -> Unit
) {
    val defaultConfig = remember(provider) { SupabaseManager.getBuildConfigDefault(provider) }
    var urlInput by remember(provider, currentOverride?.url) {
        mutableStateOf(currentOverride?.url.orEmpty())
    }
    var anonKeyInput by remember(provider, currentOverride?.anonKey) {
        mutableStateOf(currentOverride?.anonKey.orEmpty())
    }
    var errorMessage by remember(provider) { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        focusedTextColor = MaterialTheme.colorScheme.onSurface,
        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cursorColor = MaterialTheme.colorScheme.primary
    )

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(20.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Cloud,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Configure ${provider.label}",
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Set a custom HTTPS endpoint URL and public anon key for ${provider.label}. Leave fields blank to use build defaults.",
                    fontFamily = GeistFontFamily,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp).padding(top = 1.dp)
                        )
                        Text(
                            text = "Use only the public anon key. Never enter service_role or private secret keys in the mobile app.",
                            fontFamily = GeistFontFamily,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = if (defaultConfig.isConfigured()) {
                        "Build default: configured"
                    } else {
                        "Build default: not configured"
                    },
                    fontFamily = SpaceMonoFontFamily,
                    fontSize = 11.sp,
                    color = if (defaultConfig.isConfigured()) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = {
                        urlInput = it
                        errorMessage = null
                    },
                    label = { Text("Endpoint URL (HTTPS)", fontFamily = GeistFontFamily) },
                    placeholder = {
                        Text(
                            text = provider.placeholderUrl,
                            fontFamily = SpaceMonoFontFamily,
                            fontSize = 12.sp
                        )
                    },
                    singleLine = true,
                    enabled = !isSaving,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cloud_provider_url_input")
                )

                OutlinedTextField(
                    value = anonKeyInput,
                    onValueChange = {
                        anonKeyInput = it
                        errorMessage = null
                    },
                    label = { Text("Public Anon Key", fontFamily = GeistFontFamily) },
                    placeholder = {
                        Text(
                            text = provider.placeholderAnonKey,
                            fontFamily = SpaceMonoFontFamily,
                            fontSize = 12.sp
                        )
                    },
                    singleLine = true,
                    enabled = !isSaving,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cloud_provider_anon_key_input")
                )

                errorMessage?.let { err ->
                    Text(
                        text = err,
                        fontFamily = GeistFontFamily,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("cloud_provider_config_error")
                    )
                }

                if (!currentOverride?.url.isNullOrBlank() || !currentOverride?.anonKey.isNullOrBlank()) {
                    TextButton(
                        onClick = {
                            if (isSaving) return@TextButton
                            isSaving = true
                            errorMessage = null
                            onSave("", "") { ok, err ->
                                isSaving = false
                                if (ok) onDismiss() else errorMessage = err
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .align(Alignment.Start)
                            .testTag("reset_cloud_provider_config_button")
                    ) {
                        Text(
                            text = "Reset to Build Defaults",
                            fontFamily = GeistFontFamily,
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val validationErr = CloudProviderValidation.validateCustomOverride(urlInput, anonKeyInput)
                    if (validationErr != null) {
                        errorMessage = validationErr
                        return@Button
                    }
                    isSaving = true
                    errorMessage = null
                    onSave(urlInput.trim(), anonKeyInput.trim()) { ok, err ->
                        isSaving = false
                        if (ok) {
                            onDismiss()
                        } else {
                            errorMessage = err ?: "Unable to save configuration."
                        }
                    }
                },
                enabled = !isSaving,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_cloud_provider_config_button")
            ) {
                Text(
                    text = if (isSaving) "Saving..." else "Save",
                    fontFamily = GeistFontFamily,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSaving,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("cancel_cloud_provider_config_button")
            ) {
                Text(
                    text = "Cancel",
                    fontFamily = GeistFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}
