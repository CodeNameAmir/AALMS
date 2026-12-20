package com.example.myapplication.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myapplication.data.model.CloudAuthPolicy
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.ui.components.TurnstileWidget
import com.example.myapplication.ui.theme.GeistFontFamily

@Composable
fun SignUpForm(
    isLocalMode: Boolean,
    isDarkTheme: Boolean,
    loading: Boolean,
    turnstileResetTrigger: Int,
    onClearError: () -> Unit,
    onSubmitLocal: (username: String, password: String) -> Unit,
    onSubmitSupabase: (email: String, username: String, password: String, turnstileToken: String) -> Unit,
    onTurnstileError: (String) -> Unit,
    onSwitchToSignIn: () -> Unit,
    cloudProvider: CloudProvider = CloudProvider.SUPABASE
) {
    BackHandler(onBack = onSwitchToSignIn)

    var email by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var confirmPasswordVisible by rememberSaveable { mutableStateOf(false) }
    var turnstileToken by remember { mutableStateOf<String?>(null) }

    val focusManager = LocalFocusManager.current

    LaunchedEffect(turnstileResetTrigger) {
        if (turnstileResetTrigger > 0) {
            turnstileToken = null
        }
    }

    val cleanEmail = email.trim()
    val cleanUsername = username.trim()
    val isEmailValid = isLocalMode || isValidAuthEmail(cleanEmail)
    val isUsernameValid = cleanUsername.length in 2..64
    val isPasswordValid = password.length in 6..128
    val isConfirmValid = isLocalMode || (confirmPassword == password && confirmPassword.isNotEmpty())
    val mountTurnstile = !isLocalMode && CloudAuthPolicy.shouldMountTurnstile(cloudProvider)
    val hasValidToken = !mountTurnstile || !turnstileToken.isNullOrBlank()

    val isSubmitEnabled = !loading &&
        isEmailValid &&
        isUsernameValid &&
        isPasswordValid &&
        isConfirmValid &&
        hasValidToken

    fun submit() {
        if (!isSubmitEnabled) return
        focusManager.clearFocus()
        if (isLocalMode) {
            onSubmitLocal(cleanUsername, password)
        } else {
            val token = turnstileToken ?: return
            onSubmitSupabase(cleanEmail, cleanUsername, password, token)
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (!isLocalMode) {
            AuthFieldLabel(text = "Email")
            OutlinedTextField(
                value = email,
                onValueChange = {
                    email = it
                    onClearError()
                },
                placeholder = { Text("you@example.com", fontFamily = GeistFontFamily) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("signup_email_input"),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next
                ),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Down) }
                ),
                colors = authOutlinedFieldColors()
            )
            if (email.isNotEmpty() && !isEmailValid) {
                Text(
                    text = "Enter a valid email address",
                    fontFamily = GeistFontFamily,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        AuthFieldLabel(text = "Username")
        OutlinedTextField(
            value = username,
            onValueChange = {
                username = it
                onClearError()
            },
            placeholder = { Text("Choose a username", fontFamily = GeistFontFamily) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("username_input"),
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(
                onNext = { focusManager.moveFocus(FocusDirection.Down) }
            ),
            colors = authOutlinedFieldColors()
        )
        if (username.isNotEmpty() && !isUsernameValid) {
            Text(
                text = "Username must be between 2 and 64 characters",
                fontFamily = GeistFontFamily,
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        AuthFieldLabel(text = "Password")
        OutlinedTextField(
            value = password,
            onValueChange = {
                password = it
                onClearError()
            },
            placeholder = { Text("At least 6 characters", fontFamily = GeistFontFamily) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("password_input"),
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = if (isLocalMode) ImeAction.Done else ImeAction.Next
            ),
            keyboardActions = KeyboardActions(
                onNext = { focusManager.moveFocus(FocusDirection.Down) },
                onDone = { submit() }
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
        Text(
            text = "Use at least 6 characters",
            fontFamily = GeistFontFamily,
            fontSize = 11.5.sp,
            color = if (password.isNotEmpty() && !isPasswordValid) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(top = 6.dp)
        )

        if (!isLocalMode) {
            Spacer(modifier = Modifier.height(14.dp))

            AuthFieldLabel(text = "Confirm Password")
            OutlinedTextField(
                value = confirmPassword,
                onValueChange = {
                    confirmPassword = it
                    onClearError()
                },
                placeholder = { Text("Re-enter your password", fontFamily = GeistFontFamily) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("confirm_password_input"),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                visualTransformation = if (confirmPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        if (isSubmitEnabled) submit()
                    }
                ),
                trailingIcon = {
                    IconButton(onClick = { confirmPasswordVisible = !confirmPasswordVisible }) {
                        Icon(
                            imageVector = if (confirmPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (confirmPasswordVisible) "Hide confirm password" else "Show confirm password",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                colors = authOutlinedFieldColors()
            )
            if (confirmPassword.isNotEmpty() && confirmPassword != password) {
                Text(
                    text = "Passwords do not match",
                    fontFamily = GeistFontFamily,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (mountTurnstile) {
                Spacer(modifier = Modifier.height(16.dp))

                TurnstileWidget(
                    resetTrigger = turnstileResetTrigger,
                    onToken = { token -> turnstileToken = token },
                    onExpired = { turnstileToken = null },
                    onError = { msg ->
                        turnstileToken = null
                        onTurnstileError(msg)
                    },
                    isDarkTheme = isDarkTheme,
                    modifier = Modifier.testTag("signup_turnstile_widget")
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Button(
            onClick = { submit() },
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
                    text = "Creating account…",
                    fontFamily = GeistFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            } else {
                Icon(
                    imageVector = Icons.Default.PersonAdd,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Create Account",
                    fontFamily = GeistFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Already have an account?",
                fontFamily = GeistFontFamily,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                onClick = onSwitchToSignIn,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("auth_switch_mode_button")
            ) {
                Text(
                    text = "Sign In",
                    fontFamily = GeistFontFamily,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
