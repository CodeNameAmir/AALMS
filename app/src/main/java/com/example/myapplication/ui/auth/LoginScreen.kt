package com.example.myapplication.ui.auth

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.filled.Settings
import com.example.myapplication.R
import com.example.myapplication.data.model.CloudAuthPolicy
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.supabase.SupabaseManager
import com.example.myapplication.service.LogServerService
import com.example.myapplication.ui.components.CloudProviderConfigDialog
import com.example.myapplication.ui.components.PrivacyPolicyDialog
import com.example.myapplication.ui.logs.restartServer
import com.example.myapplication.ui.logs.startServer
import com.example.myapplication.ui.logs.stopServer
import com.example.myapplication.ui.theme.EmeraldStatus
import com.example.myapplication.ui.theme.GeistFontFamily
import com.example.myapplication.ui.theme.MyApplicationTheme
import com.example.myapplication.ui.theme.ObsidianAccent
import com.example.myapplication.ui.theme.SpaceGroteskFontFamily
import com.example.myapplication.ui.theme.SpaceMonoFontFamily
import kotlinx.coroutines.delay

@Composable
fun LoginScreen(
    viewModel: AuthViewModel,
    accent: ObsidianAccent = ObsidianAccent.BLUE,
    onLoginSuccess: () -> Unit
) {
    var identifier by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var showPrivacyDialog by rememberSaveable { mutableStateOf(false) }
    var showProviderConfigDialog by rememberSaveable { mutableStateOf(false) }
    var addressCopied by remember { mutableStateOf(false) }
    val isDarkTheme = true

    val currentDbMode by viewModel.databaseMode.collectAsStateWithLifecycle()
    val cloudProvider by viewModel.cloudProvider.collectAsStateWithLifecycle()
    val cloudProviderOverrides by viewModel.cloudProviderOverrides.collectAsStateWithLifecycle()
    val cloudProviderConfigs by viewModel.cloudProviderConfigs.collectAsStateWithLifecycle()
    val authStep by viewModel.authStep.collectAsStateWithLifecycle()
    val pendingVerificationEmail by viewModel.pendingVerificationEmail.collectAsStateWithLifecycle()
    val loginPrefillIdentifier by viewModel.loginPrefillIdentifier.collectAsStateWithLifecycle()
    val emailNotVerifiedBanner by viewModel.emailNotVerifiedBanner.collectAsStateWithLifecycle()
    val unverifiedEmailHint by viewModel.unverifiedEmailHint.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val resendingOtp by viewModel.resendingOtp.collectAsStateWithLifecycle()
    val resendCooldownSeconds by viewModel.resendCooldownSeconds.collectAsStateWithLifecycle()
    val signupTurnstileResetTrigger by viewModel.signupTurnstileResetTrigger.collectAsStateWithLifecycle()
    val resendTurnstileResetTrigger by viewModel.resendTurnstileResetTrigger.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val infoMessage by viewModel.infoMessage.collectAsStateWithLifecycle()
    val successMessage by viewModel.successMessage.collectAsStateWithLifecycle()
    val serverPort by viewModel.serverPort.collectAsStateWithLifecycle()
    val isServerRunning by LogServerService.isRunningFlow.collectAsStateWithLifecycle()
    val activeServerPort by LogServerService.activePortFlow.collectAsStateWithLifecycle()
    val activeServerHost by LogServerService.activeHostFlow.collectAsStateWithLifecycle()
    val serverError by LogServerService.serverErrorFlow.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val activeCloudConfig = cloudProviderConfigs[cloudProvider] ?: SupabaseManager.getProviderConfig(cloudProvider)
    val activeCloudConfigured = activeCloudConfig.isConfigured()
    val displayedHost = remember(isServerRunning, activeServerPort, activeServerHost) {
        LogServerService.getDisplayHost(activeServerHost)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        startServer(context, serverPort)
    }

    fun toggleWebServer() {
        LogServerService.clearServerError()
        if (isServerRunning) {
            stopServer(context)
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
            startServer(context, serverPort)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshLocalUsersState()
    }

    LaunchedEffect(loginPrefillIdentifier) {
        if (loginPrefillIdentifier.isNotBlank()) {
            identifier = viewModel.consumeLoginPrefillIdentifier()
            password = ""
        }
    }

    LaunchedEffect(addressCopied) {
        if (addressCopied) {
            delay(1800)
            addressCopied = false
        }
    }

    val focusManager = LocalFocusManager.current
    val isLocal = currentDbMode == DatabaseMode.LOCAL
    val allowPublicSignUp = isLocal || CloudAuthPolicy.canShowSignUp(cloudProvider)
    val allowOtpFlow = !isLocal && CloudAuthPolicy.canShowOtpVerification(cloudProvider) && activeCloudConfigured
    val canSignUp = isLocal || (allowPublicSignUp && activeCloudConfigured)
    val effectiveAuthStep = when {
        !isLocal && !CloudAuthPolicy.canShowSignUp(cloudProvider) && authStep == AuthScreenStep.SIGN_UP -> AuthScreenStep.SIGN_IN
        !isLocal && !CloudAuthPolicy.canShowOtpVerification(cloudProvider) && authStep == AuthScreenStep.VERIFY_EMAIL -> AuthScreenStep.SIGN_IN
        else -> authStep
    }
    val isSignInSubmitEnabled = identifier.trim().isNotEmpty() && password.isNotEmpty() && !loading

    fun submitSignIn() {
        if (!isSignInSubmitEnabled) return
        focusManager.clearFocus()
        viewModel.login(identifier, password, onLoginSuccess)
    }

    if (showProviderConfigDialog) {
        CloudProviderConfigDialog(
            provider = cloudProvider,
            currentOverride = cloudProviderOverrides[cloudProvider],
            onDismiss = { showProviderConfigDialog = false },
            onSave = { url, anonKey, onDone ->
                viewModel.saveCloudProviderConfig(cloudProvider, url, anonKey, onDone)
            }
        )
    }

    MyApplicationTheme(darkTheme = isDarkTheme, accent = accent) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Bar + Server Status Banner
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val copyServerUrl: () -> Unit = {
                        val serverUrl = "http://$displayedHost:$activeServerPort"
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Web Server URL", serverUrl))
                        addressCopied = true
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_logbook_mark_dark),
                                contentDescription = "Logbook logo",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = "Logbook",
                                fontFamily = SpaceGroteskFontFamily,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Surface(
                            onClick = { toggleWebServer() },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("login_server_toggle_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (isServerRunning) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(EmeraldStatus)
                                    )
                                    Text(
                                        text = "Stop Server",
                                        fontFamily = GeistFontFamily,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "Start web server",
                                        tint = EmeraldStatus,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Start Server",
                                        fontFamily = GeistFontFamily,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = isServerRunning,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        val serverUrl = "http://$displayedHost:$activeServerPort"
                        val mutedSchemeColor = MaterialTheme.colorScheme.onSurfaceVariant
                        val hostColor = MaterialTheme.colorScheme.onSurface
                        val formattedUrl = remember(displayedHost, activeServerPort, mutedSchemeColor, hostColor) {
                            buildAnnotatedString {
                                withStyle(SpanStyle(color = mutedSchemeColor)) {
                                    append("http://")
                                }
                                withStyle(SpanStyle(color = hostColor, fontWeight = FontWeight.Medium)) {
                                    append(displayedHost)
                                }
                                withStyle(SpanStyle(color = mutedSchemeColor)) {
                                    append(":")
                                    append(activeServerPort.toString())
                                }
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 420.dp)
                                .padding(top = 12.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = copyServerUrl)
                                .testTag("login_server_address_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(EmeraldStatus)
                                )
                                Text(
                                    text = formattedUrl,
                                    fontFamily = SpaceMonoFontFamily,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("login_server_address_text")
                                )
                                IconButton(
                                    onClick = copyServerUrl,
                                    modifier = Modifier.testTag("login_server_copy_button")
                                ) {
                                    Icon(
                                        imageVector = if (addressCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                                        contentDescription = if (addressCopied) "Server address copied" else "Copy server address: $serverUrl",
                                        tint = if (addressCopied) EmeraldStatus else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (!serverError.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.42f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 420.dp)
                                .padding(top = 12.dp)
                                .testTag("login_server_error_banner")
                        ) {
                            Text(
                                text = serverError.orEmpty(),
                                fontFamily = GeistFontFamily,
                                fontSize = 12.5.sp,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                // Centered Auth Card
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 420.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp)
                        ) {
                            val headerTitle = when (effectiveAuthStep) {
                                AuthScreenStep.SIGN_IN -> "Sign in to Logbook"
                                AuthScreenStep.SIGN_UP -> "Create Account"
                                AuthScreenStep.VERIFY_EMAIL -> "Verify Email"
                            }
                            val headerSubtitle = when (effectiveAuthStep) {
                                AuthScreenStep.SIGN_IN -> if (isLocal) {
                                    "Access your offline SQLite log workspace."
                                } else {
                                    "Access your private ${cloudProvider.label} log workspace."
                                }
                                AuthScreenStep.SIGN_UP -> if (isLocal) {
                                    "Create an offline local SQLite workspace account."
                                } else {
                                    "Sign up with email verification for your ${cloudProvider.shortLabel} workspace."
                                }
                                AuthScreenStep.VERIFY_EMAIL ->
                                    "Enter the 6-digit verification code sent to your email."
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Image(
                                    painter = painterResource(
                                        id = if (isDarkTheme) R.drawable.ic_logbook_mark_dark else R.drawable.ic_logbook_mark
                                    ),
                                    contentDescription = "Logbook",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = headerTitle,
                                    fontFamily = SpaceGroteskFontFamily,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    letterSpacing = (-0.25).sp
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = headerSubtitle,
                                fontFamily = GeistFontFamily,
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Spacer(modifier = Modifier.height(20.dp))

                            if (effectiveAuthStep != AuthScreenStep.VERIFY_EMAIL) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        DbSelectorTab(
                                            label = "Local",
                                            selected = isLocal,
                                            onClick = { viewModel.selectAuthMode(DatabaseMode.LOCAL) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("mode_local_button")
                                        )
                                        DbSelectorTab(
                                            label = CloudProvider.SUPABASE.shortLabel,
                                            selected = !isLocal && cloudProvider == CloudProvider.SUPABASE,
                                            onClick = {
                                                viewModel.selectAuthMode(
                                                    DatabaseMode.SUPABASE,
                                                    CloudProvider.SUPABASE
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("mode_supabase_button")
                                        )
                                        DbSelectorTab(
                                            label = CloudProvider.ARIANET.shortLabel,
                                            selected = !isLocal && cloudProvider == CloudProvider.ARIANET,
                                            onClick = {
                                                viewModel.selectAuthMode(
                                                    DatabaseMode.SUPABASE,
                                                    CloudProvider.ARIANET
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("mode_arianet_button")
                                        )
                                    }
                                }

                                if (!isLocal) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (activeCloudConfigured) {
                                                "${cloudProvider.shortLabel} endpoint ready"
                                            } else {
                                                "${cloudProvider.shortLabel} endpoint not configured"
                                            },
                                            fontFamily = SpaceMonoFontFamily,
                                            fontSize = 10.5.sp,
                                            color = if (activeCloudConfigured) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.error
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = { showProviderConfigDialog = true },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("configure_cloud_provider_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Settings,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Configure",
                                                fontFamily = GeistFontFamily,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))
                            }

                            AuthBanners(
                                error = error,
                                infoMessage = infoMessage,
                                successMessage = successMessage,
                                isDarkTheme = isDarkTheme,
                                showVerifyEmailAction = effectiveAuthStep == AuthScreenStep.SIGN_IN &&
                                    allowOtpFlow &&
                                    emailNotVerifiedBanner,
                                onVerifyEmailClick = {
                                    val prefill = unverifiedEmailHint.ifBlank {
                                        identifier.trim().takeIf { it.contains("@") }.orEmpty()
                                    }
                                    viewModel.navigateToVerifyEmail(prefillEmail = prefill, preserveAutoLogin = true)
                                }
                            )

                            AnimatedContent(
                                targetState = effectiveAuthStep,
                                transitionSpec = { fadeIn() togetherWith fadeOut() },
                                label = "auth_step_transition"
                            ) { step ->
                                when (step) {
                                    AuthScreenStep.SIGN_IN -> {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            AuthFieldLabel(
                                                text = if (isLocal) "Username" else "Username or Email"
                                            )
                                            OutlinedTextField(
                                                value = identifier,
                                                onValueChange = {
                                                    identifier = it
                                                    viewModel.clearError()
                                                },
                                                placeholder = {
                                                    Text(
                                                        text = if (isLocal) "Enter username" else "Enter username or email",
                                                        fontFamily = GeistFontFamily
                                                    )
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("username_input"),
                                                singleLine = true,
                                                shape = RoundedCornerShape(10.dp),
                                                keyboardOptions = KeyboardOptions(
                                                    keyboardType = if (isLocal) KeyboardType.Text else KeyboardType.Email,
                                                    imeAction = ImeAction.Next
                                                ),
                                                keyboardActions = KeyboardActions(
                                                    onNext = { focusManager.moveFocus(FocusDirection.Down) }
                                                ),
                                                colors = authOutlinedFieldColors()
                                            )

                                            Spacer(modifier = Modifier.height(14.dp))

                                            AuthFieldLabel(text = "Password")
                                            OutlinedTextField(
                                                value = password,
                                                onValueChange = {
                                                    password = it
                                                    viewModel.clearError()
                                                },
                                                placeholder = {
                                                    Text("Enter password", fontFamily = GeistFontFamily)
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("password_input"),
                                                singleLine = true,
                                                shape = RoundedCornerShape(10.dp),
                                                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                                keyboardOptions = KeyboardOptions(
                                                    keyboardType = KeyboardType.Password,
                                                    imeAction = ImeAction.Done
                                                ),
                                                keyboardActions = KeyboardActions(
                                                    onDone = { submitSignIn() }
                                                ),
                                                trailingIcon = {
                                                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                                        Icon(
                                                            imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                            contentDescription = if (passwordVisible) "Hide password" else "Show password",
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                },
                                                colors = authOutlinedFieldColors()
                                            )

                                            Spacer(modifier = Modifier.height(20.dp))

                                            Button(
                                                onClick = { submitSignIn() },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(48.dp)
                                                    .testTag("auth_submit_button"),
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                                ),
                                                enabled = isSignInSubmitEnabled
                                            ) {
                                                if (loading) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(18.dp),
                                                        strokeWidth = 2.dp,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text(
                                                        text = "Signing in…",
                                                        fontFamily = GeistFontFamily,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 14.sp
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Default.Lock,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text(
                                                        text = "Sign In",
                                                        fontFamily = GeistFontFamily,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 14.sp
                                                    )
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(14.dp))

                                            if (canSignUp) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.Center,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "Don't have an account?",
                                                        fontFamily = GeistFontFamily,
                                                        fontSize = 13.sp,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    TextButton(
                                                        onClick = { viewModel.navigateToSignUp() },
                                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                                        modifier = Modifier
                                                            .defaultMinSize(minHeight = 48.dp)
                                                            .testTag("auth_switch_mode_button")
                                                    ) {
                                                        Text(
                                                            text = "Sign Up",
                                                            fontFamily = GeistFontFamily,
                                                            fontSize = 13.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                }
                                            } else if (!isLocal && !activeCloudConfigured) {
                                                Text(
                                                    text = "${cloudProvider.label} is not configured. Tap Configure above to set the endpoint URL and public anon key.",
                                                    fontFamily = GeistFontFamily,
                                                    fontSize = 12.sp,
                                                    lineHeight = 18.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(top = 2.dp)
                                                        .testTag("pg_not_configured_notice")
                                                )
                                            }

                                            if (allowOtpFlow) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.Center
                                                ) {
                                                    TextButton(
                                                        onClick = {
                                                            val prefill = identifier.trim().takeIf { it.contains("@") }.orEmpty()
                                                            viewModel.navigateToVerifyEmail(prefillEmail = prefill)
                                                        },
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                                        modifier = Modifier
                                                            .defaultMinSize(minHeight = 48.dp)
                                                            .testTag("have_verification_code_button")
                                                    ) {
                                                        Text(
                                                            text = "Have a verification code?",
                                                            fontFamily = GeistFontFamily,
                                                            fontSize = 12.5.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    AuthScreenStep.SIGN_UP -> {
                                        SignUpForm(
                                            isLocalMode = isLocal,
                                            isDarkTheme = isDarkTheme,
                                            loading = loading,
                                            turnstileResetTrigger = signupTurnstileResetTrigger,
                                            onClearError = { viewModel.clearError() },
                                            onSubmitLocal = { uname, pass ->
                                                viewModel.registerLocal(uname, pass) {
                                                    password = ""
                                                    onLoginSuccess()
                                                }
                                            },
                                            onSubmitSupabase = { mail, uname, pass, token ->
                                                viewModel.signupSupabase(
                                                    email = mail,
                                                    username = uname,
                                                    passwordPlain = pass,
                                                    turnstileToken = token
                                                ) {
                                                    password = ""
                                                }
                                            },
                                            onTurnstileError = { /* Error is rendered inside TurnstileWidget */ },
                                            onSwitchToSignIn = { viewModel.navigateToSignIn() },
                                            cloudProvider = cloudProvider
                                        )
                                    }

                                    AuthScreenStep.VERIFY_EMAIL -> {
                                        VerifyEmailForm(
                                            initialEmail = pendingVerificationEmail,
                                            isDarkTheme = isDarkTheme,
                                            loading = loading,
                                            resendingOtp = resendingOtp,
                                            resendCooldownSeconds = resendCooldownSeconds,
                                            resendTurnstileResetTrigger = resendTurnstileResetTrigger,
                                            onClearError = { viewModel.clearError() },
                                            onVerifyOtp = { mail, code ->
                                                viewModel.verifyEmailOtp(
                                                    email = mail,
                                                    code = code,
                                                    onVerified = { verifiedEmail ->
                                                        identifier = verifiedEmail
                                                        password = ""
                                                    },
                                                    onAutoLoginSuccess = {
                                                        password = ""
                                                        onLoginSuccess()
                                                    }
                                                )
                                            },
                                            onResendOtp = { mail, token, onCompleted ->
                                                viewModel.resendVerificationOtp(mail, token, onCompleted)
                                            },
                                            onTurnstileError = { /* Error is rendered inside TurnstileWidget */ },
                                            onBackToSignIn = { viewModel.navigateToSignIn() },
                                            cloudProvider = cloudProvider
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Footer
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .padding(top = 8.dp, bottom = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Per-user isolated storage with encrypted credentials and persistent sessions",
                            fontFamily = GeistFontFamily,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            textAlign = TextAlign.Center
                        )
                    }
                    TextButton(
                        onClick = { showPrivacyDialog = true },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("login_privacy_policy_button")
                    ) {
                        Text(
                            text = "Privacy Policy",
                            fontFamily = GeistFontFamily,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        if (showPrivacyDialog) {
            PrivacyPolicyDialog(
                isPersian = false,
                onDismiss = { showPrivacyDialog = false }
            )
        }
    }
}

@Composable
private fun DbSelectorTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(9.dp),
        color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)) else null
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Text(
                text = label,
                fontFamily = GeistFontFamily,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
