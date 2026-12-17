package com.example.myapplication.ui.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.myapplication.R
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.supabase.SupabaseManager
import com.example.myapplication.ui.components.PrivacyPolicyDialog
import com.example.myapplication.ui.theme.EmeraldStatus
import com.example.myapplication.ui.theme.EmeraldStatusContainer
import com.example.myapplication.ui.theme.MyApplicationTheme
import com.example.myapplication.ui.theme.ObsidianAccent

private data class LoginStrings(
    val brand: String,
    val title: String,
    val subtitle: String,
    val dbPostgres: String,
    val dbLocal: String,
    val username: String,
    val password: String,
    val signin: String,
    val signingIn: String,
    val signup: String,
    val signingUp: String,
    val needAccount: String,
    val haveAccount: String,
    val signupLink: String,
    val signinLink: String,
    val pgNotConfigured: String,
    val accountCreated: String,
    val footer: String,
    val privacyPolicy: String,
    val langToggle: String,
    val light: String,
    val dark: String,
    val showPassword: String,
    val hidePassword: String,
    val passwordMinHint: String
)

private val EnglishStrings = LoginStrings(
    brand = "Logbook",
    title = "Sign in to Logbook",
    subtitle = "Access your private Supabase-backed log workspace.",
    dbPostgres = "Supabase Postgres",
    dbLocal = "Local SQLite",
    username = "Username",
    password = "Password",
    signin = "Sign In",
    signingIn = "Signing in…",
    signup = "Create Account",
    signingUp = "Creating account…",
    needAccount = "Don't have an account?",
    haveAccount = "Already have an account?",
    signupLink = "Sign Up",
    signinLink = "Sign In",
    pgNotConfigured = "Supabase Postgres is not configured (set SUPABASE_KEY in Secrets).",
    accountCreated = "Account created! You can now sign in.",
    footer = "Per-user isolated storage with encrypted credentials and persistent sessions",
    privacyPolicy = "Privacy Policy",
    langToggle = "فارسی",
    light = "Light",
    dark = "Dark",
    showPassword = "Show password",
    hidePassword = "Hide password",
    passwordMinHint = "Use at least 6 characters"
)

private val PersianStrings = LoginStrings(
    brand = "دفترچه لاگ",
    title = "ورود به دفترچه لاگ",
    subtitle = "به فضای کاری خصوصی خود با ذخیره‌سازی اشتراکی وارد شوید.",
    dbPostgres = "دیتابیس Supabase",
    dbLocal = "دیتابیس لوکال (SQLite)",
    username = "نام کاربری",
    password = "رمز عبور",
    signin = "ورود",
    signingIn = "در حال ورود…",
    signup = "ساخت حساب کاربری",
    signingUp = "در حال ساخت حساب…",
    needAccount = "حساب کاربری ندارید؟",
    haveAccount = "قبلاً حساب ساخته‌اید؟",
    signupLink = "ثبت‌نام",
    signinLink = "ورود",
    pgNotConfigured = "آدرس دیتابیس Supabase در تنظیمات Secrets ثبت نشده است.",
    accountCreated = "حساب کاربری ساخته شد! اکنون می‌توانید وارد شوید.",
    footer = "ذخیره‌سازی ایزوله برای هر کاربر با رمزنگاری و نشست‌های ماندگار",
    privacyPolicy = "حریم خصوصی",
    langToggle = "English",
    light = "روشن",
    dark = "تیره",
    showPassword = "نمایش رمز عبور",
    hidePassword = "مخفی کردن رمز عبور",
    passwordMinHint = "حداقل ۶ کاراکتر وارد کنید"
)

@Composable
fun LoginScreen(
    viewModel: AuthViewModel,
    accent: ObsidianAccent = ObsidianAccent.BLUE,
    onLoginSuccess: () -> Unit
) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var isSignUpMode by rememberSaveable { mutableStateOf(false) }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var isPersian by rememberSaveable { mutableStateOf(false) }
    var showPrivacyDialog by rememberSaveable { mutableStateOf(false) }

    var isDarkTheme by rememberSaveable { mutableStateOf(true) }

    val currentDbMode by viewModel.databaseMode.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val successMessage by viewModel.successMessage.collectAsStateWithLifecycle()
    val supabaseConfigured = remember { SupabaseManager.isConfigured() }

    LaunchedEffect(Unit) {
        viewModel.refreshLocalUsersState()
    }

    val strings = if (isPersian) PersianStrings else EnglishStrings
    val layoutDirection = if (isPersian) LayoutDirection.Rtl else LayoutDirection.Ltr
    val focusManager = LocalFocusManager.current

    val isLocal = currentDbMode == DatabaseMode.LOCAL
    val canSignUp = isLocal || supabaseConfigured
    val effectiveSignUpMode = isSignUpMode && canSignUp
    val isSubmitEnabled = username.trim().isNotEmpty() &&
        (if (effectiveSignUpMode) password.length in 6..128 else password.isNotEmpty()) &&
        !loading

    fun submitForm() {
        if (!isSubmitEnabled) return
        focusManager.clearFocus()
        if (effectiveSignUpMode) {
            viewModel.register(username, password) {
                isSignUpMode = false
                password = ""
            }
        } else {
            viewModel.login(username, password, onLoginSuccess)
        }
    }

    MyApplicationTheme(darkTheme = isDarkTheme, accent = accent) {
        val bodyFont = if (isPersian) com.example.myapplication.ui.theme.VazirmatnFontFamily else com.example.myapplication.ui.theme.GeistFontFamily
        val displayFont = if (isPersian) com.example.myapplication.ui.theme.VazirmatnFontFamily else com.example.myapplication.ui.theme.SpaceGroteskFontFamily

        CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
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
                    // Top Bar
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
                                painter = painterResource(
                                    id = if (isDarkTheme) R.drawable.ic_logbook_mark_dark else R.drawable.ic_logbook_mark
                                ),
                                contentDescription = "Logbook logo",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = strings.brand,
                                fontFamily = displayFont,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { isPersian = !isPersian },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 40.dp)
                                    .testTag("language_toggle_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Translate,
                                    contentDescription = strings.langToggle,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = strings.langToggle,
                                    fontFamily = bodyFont,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            OutlinedButton(
                                onClick = { isDarkTheme = !isDarkTheme },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 40.dp)
                                    .testTag("theme_toggle_button")
                            ) {
                                Icon(
                                    imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                                    contentDescription = if (isDarkTheme) strings.light else strings.dark,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isDarkTheme) strings.light else strings.dark,
                                    fontFamily = bodyFont,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    // Centered Auth Card with layered slate-gray elevation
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
                                        text = strings.title,
                                        fontFamily = displayFont,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        letterSpacing = (-0.25).sp
                                    )
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                Text(
                                    text = strings.subtitle,
                                    fontFamily = bodyFont,
                                    fontSize = 13.5.sp,
                                    lineHeight = 20.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Spacer(modifier = Modifier.height(20.dp))

                                // 2-Tab Database Selector with slate-gray track & elevated active tab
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
                                        val isSupabaseSelected = currentDbMode == DatabaseMode.SUPABASE
                                        DbSelectorTab(
                                            label = strings.dbPostgres,
                                            selected = isSupabaseSelected,
                                            fontFamily = bodyFont,
                                            onClick = {
                                                viewModel.clearMessages()
                                                viewModel.setDatabaseMode(DatabaseMode.SUPABASE)
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("mode_supabase_button")
                                        )

                                        DbSelectorTab(
                                            label = strings.dbLocal,
                                            selected = isLocal,
                                            fontFamily = bodyFont,
                                            onClick = {
                                                viewModel.clearMessages()
                                                viewModel.setDatabaseMode(DatabaseMode.LOCAL)
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("mode_local_button")
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                // Error Banner
                                if (error != null) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 14.dp)
                                            .testTag("auth_error_banner")
                                    ) {
                                        Text(
                                            text = error!!,
                                            fontFamily = bodyFont,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            fontSize = 13.sp,
                                            lineHeight = 18.sp,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                        )
                                    }
                                }

                                // Success Banner
                                if (successMessage != null) {
                                    val displaySuccess = if (isPersian && successMessage == EnglishStrings.accountCreated) {
                                        strings.accountCreated
                                    } else {
                                        successMessage!!
                                    }
                                    val successColor = if (isDarkTheme) EmeraldStatus else Color(0xFF047857)
                                    Surface(
                                        color = EmeraldStatusContainer.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, EmeraldStatusContainer.copy(alpha = 0.4f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 14.dp)
                                            .testTag("auth_success_banner")
                                    ) {
                                        Text(
                                            text = displaySuccess,
                                            fontFamily = bodyFont,
                                            color = successColor,
                                            fontSize = 13.sp,
                                            lineHeight = 18.sp,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                        )
                                    }
                                }

                                // Username Field
                                Text(
                                    text = strings.username,
                                    fontFamily = bodyFont,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = {
                                        username = it
                                        viewModel.clearError()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("username_input"),
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                    keyboardActions = KeyboardActions(
                                        onNext = { focusManager.moveFocus(FocusDirection.Down) }
                                    ),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                        cursorColor = MaterialTheme.colorScheme.primary
                                    )
                                )

                                Spacer(modifier = Modifier.height(14.dp))

                                // Password Field
                                Text(
                                    text = strings.password,
                                    fontFamily = bodyFont,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = {
                                        password = it
                                        viewModel.clearError()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("password_input"),
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(
                                        onDone = { submitForm() }
                                    ),
                                    trailingIcon = {
                                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                            Icon(
                                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = if (passwordVisible) strings.hidePassword else strings.showPassword,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                        cursorColor = MaterialTheme.colorScheme.primary
                                    )
                                )
                                if (effectiveSignUpMode) {
                                    Text(
                                        text = strings.passwordMinHint,
                                        fontFamily = bodyFont,
                                        fontSize = 11.5.sp,
                                        color = if (password.isNotEmpty() && password.length < 6) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.height(20.dp))

                                // Primary Submit Button
                                Button(
                                    onClick = { submitForm() },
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
                                    enabled = isSubmitEnabled
                                ) {
                                    if (loading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = if (effectiveSignUpMode) strings.signingUp else strings.signingIn,
                                            fontFamily = bodyFont,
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
                                            text = if (effectiveSignUpMode) strings.signup else strings.signin,
                                            fontFamily = bodyFont,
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
                                            text = if (effectiveSignUpMode) strings.haveAccount else strings.needAccount,
                                            fontFamily = bodyFont,
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        TextButton(
                                            onClick = {
                                                isSignUpMode = !isSignUpMode
                                                viewModel.clearMessages()
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("auth_switch_mode_button")
                                        ) {
                                            Text(
                                                text = if (effectiveSignUpMode) strings.signinLink else strings.signupLink,
                                                fontFamily = bodyFont,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        text = strings.pgNotConfigured,
                                        fontFamily = bodyFont,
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
                                text = strings.footer,
                                fontFamily = bodyFont,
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
                                text = strings.privacyPolicy,
                                fontFamily = bodyFont,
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
                    isPersian = isPersian,
                    onDismiss = { showPrivacyDialog = false }
                )
            }
        }
    }
}

@Composable
private fun DbSelectorTab(
    label: String,
    selected: Boolean,
    fontFamily: androidx.compose.ui.text.font.FontFamily,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(40.dp),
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
                fontFamily = fontFamily,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
