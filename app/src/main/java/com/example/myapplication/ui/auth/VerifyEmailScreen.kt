package com.example.myapplication.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myapplication.data.model.CloudAuthPolicy
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.ui.components.TurnstileWidget
import com.example.myapplication.ui.theme.GeistFontFamily
import com.example.myapplication.ui.theme.SpaceMonoFontFamily

@Composable
fun VerifyEmailForm(
    initialEmail: String,
    isDarkTheme: Boolean,
    loading: Boolean,
    resendingOtp: Boolean,
    resendCooldownSeconds: Int,
    resendTurnstileResetTrigger: Int,
    onClearError: () -> Unit,
    onVerifyOtp: (email: String, code: String) -> Unit,
    onResendOtp: (email: String, turnstileToken: String, onCompleted: () -> Unit) -> Unit,
    onTurnstileError: (String) -> Unit,
    onBackToSignIn: () -> Unit,
    cloudProvider: CloudProvider = CloudProvider.SUPABASE
) {
    BackHandler(onBack = onBackToSignIn)

    var email by rememberSaveable(initialEmail) { mutableStateOf(initialEmail) }
    var otpCode by remember { mutableStateOf("") }
    var resendTurnstileToken by remember { mutableStateOf<String?>(null) }

    val focusManager = LocalFocusManager.current

    LaunchedEffect(resendTurnstileResetTrigger) {
        if (resendTurnstileResetTrigger > 0) {
            resendTurnstileToken = null
        }
    }

    val cleanEmail = email.trim()
    val isEmailValid = isValidAuthEmail(cleanEmail)
    val isCodeValid = otpCode.length == 6 && otpCode.all { it.isDigit() }
    val isVerifyEnabled = !loading && !resendingOtp && isEmailValid && isCodeValid

    val canResend = CloudAuthPolicy.canResendOtp(cloudProvider)
    val mountTurnstile = CloudAuthPolicy.shouldMountTurnstile(cloudProvider)
    val isResendEnabled = canResend &&
        !loading &&
        !resendingOtp &&
        resendCooldownSeconds == 0 &&
        isEmailValid &&
        (!mountTurnstile || !resendTurnstileToken.isNullOrBlank())

    fun submitVerification() {
        if (!isVerifyEnabled) return
        focusManager.clearFocus()
        onVerifyOtp(cleanEmail, otpCode)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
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
                .testTag("verify_email_input"),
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

        AuthFieldLabel(text = "6-Digit Verification Code")
        OutlinedTextField(
            value = otpCode,
            onValueChange = { raw ->
                val digitsOnly = raw.filter { it.isDigit() }.take(6)
                otpCode = digitsOnly
                onClearError()
            },
            placeholder = {
                Text(
                    text = "000000",
                    fontFamily = SpaceMonoFontFamily
                )
            },
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                fontFamily = SpaceMonoFontFamily,
                letterSpacing = 3.sp
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("verify_otp_input"),
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(
                onDone = { submitVerification() }
            ),
            colors = authOutlinedFieldColors()
        )
        Text(
            text = "Check your inbox (and spam folder) for the 6-digit code.",
            fontFamily = GeistFontFamily,
            fontSize = 11.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp)
        )

        Spacer(modifier = Modifier.height(18.dp))

        Button(
            onClick = { submitVerification() },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("verify_submit_button"),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            enabled = isVerifyEnabled
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Verifying…",
                    fontFamily = GeistFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            } else {
                Icon(
                    imageVector = Icons.Default.MarkEmailRead,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Verify Email",
                    fontFamily = GeistFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
        }

        if (canResend) {
            Spacer(modifier = Modifier.height(20.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(16.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Resend Code",
                    fontFamily = GeistFontFamily,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Need a fresh code? Complete the security check below to resend.",
                    fontFamily = GeistFontFamily,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (mountTurnstile) {
                    TurnstileWidget(
                        resetTrigger = resendTurnstileResetTrigger,
                        onToken = { token -> resendTurnstileToken = token },
                        onExpired = { resendTurnstileToken = null },
                        onError = { msg ->
                            resendTurnstileToken = null
                            onTurnstileError(msg)
                        },
                        isDarkTheme = isDarkTheme,
                        modifier = Modifier.testTag("resend_turnstile_widget")
                    )
                }

                OutlinedButton(
                    onClick = {
                        val token = resendTurnstileToken ?: return@OutlinedButton
                        focusManager.clearFocus()
                        onResendOtp(cleanEmail, token) {
                            resendTurnstileToken = null
                        }
                    },
                    enabled = isResendEnabled,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (isResendEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("resend_otp_button")
                ) {
                    if (resendingOtp) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Sending code…",
                            fontFamily = GeistFontFamily,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Send,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (resendCooldownSeconds > 0) {
                                "Resend Code (${resendCooldownSeconds}s)"
                            } else {
                                "Resend Verification Code"
                            },
                            fontFamily = GeistFontFamily,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            TextButton(
                onClick = onBackToSignIn,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("back_to_signin_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Back to Sign In",
                    fontFamily = GeistFontFamily,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
