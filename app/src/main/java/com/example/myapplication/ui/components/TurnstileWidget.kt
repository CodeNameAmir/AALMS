package com.example.myapplication.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.myapplication.data.supabase.SupabaseManager
import com.example.myapplication.ui.theme.EmeraldStatus
import com.example.myapplication.ui.theme.GeistFontFamily

private class TurnstileBridge(
    private val mainHandler: Handler,
    private val onTokenReceived: (String) -> Unit,
    private val onExpiredReceived: () -> Unit,
    private val onErrorReceived: (String) -> Unit
) {
    @JavascriptInterface
    fun onToken(token: String?) {
        val clean = token?.trim().orEmpty()
        if (clean.isNotEmpty()) {
            mainHandler.post { onTokenReceived(clean) }
        }
    }

    @JavascriptInterface
    fun onExpired() {
        mainHandler.post { onExpiredReceived() }
    }

    @JavascriptInterface
    fun onError(message: String?) {
        val clean = message?.trim().orEmpty().ifBlank { "unknown" }
        mainHandler.post { onErrorReceived(clean) }
    }
}

private data class WebViewTurnstileState(
    val resetTrigger: Int,
    val reloadNonce: Int,
    val siteKey: String
)

private fun buildTurnstileHtml(siteKey: String): String {
    val safeSiteKey = siteKey.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
    return """
        <!DOCTYPE html>
        <html>
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
          <style>
            html, body {
              margin: 0;
              padding: 0;
              width: 100%;
              min-height: 92px;
              background: transparent;
              display: flex;
              align-items: center;
              justify-content: center;
            }
            #cf-turnstile-container {
              width: 100%;
              display: flex;
              justify-content: center;
              align-items: center;
            }
          </style>
          <script
            src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit&onload=onTurnstileLoad"
            async
            defer
            onerror="if (window.TurnstileBridge) { window.TurnstileBridge.onError('script_load_failed'); }"
          ></script>
        </head>
        <body>
          <div id="cf-turnstile-container"></div>
          <script>
            var turnstileWidgetId = null;
            function onTurnstileLoad() {
              try {
                if (!window.turnstile) {
                  if (window.TurnstileBridge) {
                    window.TurnstileBridge.onError('turnstile_unavailable');
                  }
                  return;
                }
                turnstileWidgetId = window.turnstile.render('#cf-turnstile-container', {
                  sitekey: '$safeSiteKey',
                  theme: 'auto',
                  size: 'normal',
                  callback: function(token) {
                    if (window.TurnstileBridge) {
                      window.TurnstileBridge.onToken(token);
                    }
                  },
                  'expired-callback': function() {
                    if (window.TurnstileBridge) {
                      window.TurnstileBridge.onExpired();
                    }
                  },
                  'error-callback': function(errorCode) {
                    if (window.TurnstileBridge) {
                      window.TurnstileBridge.onError(String(errorCode || 'unknown'));
                    }
                    return true;
                  }
                });
              } catch (e) {
                if (window.TurnstileBridge) {
                  window.TurnstileBridge.onError(String(e && e.message ? e.message : 'render_exception'));
                }
              }
            }
            function resetTurnstileWidget() {
              try {
                if (window.turnstile && turnstileWidgetId !== null) {
                  window.turnstile.reset(turnstileWidgetId);
                  return true;
                }
              } catch (e) {}
              return false;
            }
          </script>
        </body>
        </html>
    """.trimIndent()
}

private fun isAllowedTurnstileNavigation(urlString: String, scheme: String?, host: String?): Boolean {
    if (urlString.equals("about:blank", ignoreCase = true)) return true
    if (scheme == "about" || scheme == "blob" || scheme == "data") return true
    if (scheme == "https") {
        val h = host.orEmpty().lowercase()
        if (h == "localhost" ||
            h == "challenges.cloudflare.com" ||
            h == "cloudflare.com" ||
            h.endsWith(".cloudflare.com") ||
            h == "cloudflareinsights.com" ||
            h.endsWith(".cloudflareinsights.com")
        ) {
            return true
        }
    }
    return false
}

private sealed class TurnstileStatus {
    data object Loading : TurnstileStatus()
    data object Verified : TurnstileStatus()
    data object Expired : TurnstileStatus()
    data class Error(val errorCode: String) : TurnstileStatus()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TurnstileWidget(
    resetTrigger: Int,
    onToken: (String) -> Unit,
    onExpired: () -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
    siteKey: String = SupabaseManager.getTurnstileSiteKey(),
    baseUrl: String = SupabaseManager.getTurnstileBaseUrl(),
    isDarkTheme: Boolean = true
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val currentOnToken by rememberUpdatedState(onToken)
    val currentOnExpired by rememberUpdatedState(onExpired)
    val currentOnError by rememberUpdatedState(onError)

    var status by remember { mutableStateOf<TurnstileStatus>(TurnstileStatus.Loading) }
    var manualReloadCount by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val htmlContent = remember(siteKey) {
        buildTurnstileHtml(siteKey = siteKey)
    }

    val bridge = remember(mainHandler) {
        TurnstileBridge(
            mainHandler = mainHandler,
            onTokenReceived = { token ->
                status = TurnstileStatus.Verified
                currentOnToken(token)
            },
            onExpiredReceived = {
                status = TurnstileStatus.Expired
                currentOnExpired()
            },
            onErrorReceived = { code ->
                status = TurnstileStatus.Error(code)
                currentOnError(code)
            }
        )
    }

    fun triggerManualReload() {
        status = TurnstileStatus.Loading
        currentOnExpired()
        manualReloadCount += 1
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                removeJavascriptInterface("TurnstileBridge")
                destroy()
            }
            webViewRef = null
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = when (status) {
                is TurnstileStatus.Verified -> EmeraldStatus.copy(alpha = 0.55f)
                is TurnstileStatus.Error -> MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val (statusIcon, statusTint, statusLabel) = when (val st = status) {
                        is TurnstileStatus.Verified -> Triple(
                            Icons.Default.CheckCircle,
                            if (isDarkTheme) EmeraldStatus else MaterialTheme.colorScheme.secondary,
                            "Human verification passed"
                        )
                        is TurnstileStatus.Expired -> Triple(
                            Icons.Default.ErrorOutline,
                            MaterialTheme.colorScheme.error,
                            "Verification expired — please retry"
                        )
                        is TurnstileStatus.Error -> Triple(
                            Icons.Default.ErrorOutline,
                            MaterialTheme.colorScheme.error,
                            "Turnstile error (${st.errorCode})"
                        )
                        is TurnstileStatus.Loading -> Triple(
                            Icons.Default.Shield,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                            "Complete security verification below"
                        )
                    }
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = statusLabel,
                        tint = statusTint,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = statusLabel,
                        fontFamily = GeistFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = statusTint
                    )
                }

                if (status is TurnstileStatus.Error || status is TurnstileStatus.Expired) {
                    TextButton(
                        onClick = { triggerManualReload() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("turnstile_retry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Retry CAPTCHA",
                            fontFamily = GeistFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    IconButton(
                        onClick = { triggerManualReload() },
                        modifier = Modifier.testTag("turnstile_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh security verification",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 96.dp),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 96.dp),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            setBackgroundColor(AndroidColor.TRANSPARENT)

                            val cookieManager = CookieManager.getInstance()
                            cookieManager.setAcceptCookie(true)
                            cookieManager.setAcceptThirdPartyCookies(this, true)

                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                                allowFileAccess = false
                                allowContentAccess = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                userAgentString = userAgentString
                                    .replace("; wv", "")
                                    .replace(";wv", "")
                            }

                            webChromeClient = WebChromeClient()
                            addJavascriptInterface(bridge, "TurnstileBridge")
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val url = request?.url ?: return true
                                    val urlString = url.toString()
                                    val scheme = url.scheme?.lowercase()
                                    val host = url.host?.lowercase()

                                    if (isAllowedTurnstileNavigation(urlString, scheme, host)) {
                                        return false
                                    }

                                    if (request.isForMainFrame && (scheme == "https" || scheme == "http")) {
                                        try {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, url))
                                        } catch (_: Exception) {
                                            // Ignore if no browser is available
                                        }
                                    }
                                    return true
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        val code = error?.errorCode?.toString() ?: "network_error"
                                        status = TurnstileStatus.Error(code)
                                        currentOnError(code)
                                    }
                                }
                            }

                            tag = WebViewTurnstileState(
                                resetTrigger = resetTrigger,
                                reloadNonce = manualReloadCount,
                                siteKey = siteKey
                            )
                            webViewRef = this
                            loadDataWithBaseURL(baseUrl, htmlContent, "text/html", "UTF-8", null)
                        }
                    },
                    update = { view ->
                        webViewRef = view
                        val previous = view.tag as? WebViewTurnstileState
                        when {
                            previous == null || previous.siteKey != siteKey || previous.reloadNonce != manualReloadCount -> {
                                view.tag = WebViewTurnstileState(
                                    resetTrigger = resetTrigger,
                                    reloadNonce = manualReloadCount,
                                    siteKey = siteKey
                                )
                                status = TurnstileStatus.Loading
                                view.loadDataWithBaseURL(baseUrl, htmlContent, "text/html", "UTF-8", null)
                            }
                            resetTrigger > previous.resetTrigger -> {
                                view.tag = WebViewTurnstileState(
                                    resetTrigger = resetTrigger,
                                    reloadNonce = manualReloadCount,
                                    siteKey = siteKey
                                )
                                status = TurnstileStatus.Loading
                                view.evaluateJavascript(
                                    "window.resetTurnstileWidget ? window.resetTurnstileWidget() : false;"
                                ) { result ->
                                    if (result != "true") {
                                        view.loadDataWithBaseURL(baseUrl, htmlContent, "text/html", "UTF-8", null)
                                    }
                                }
                            }
                        }
                    }
                )
            }
        }
    }
}
