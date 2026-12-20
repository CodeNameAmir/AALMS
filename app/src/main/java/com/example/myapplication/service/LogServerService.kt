package com.example.myapplication.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.myapplication.BuildConfig
import com.example.myapplication.LogApplication
import com.example.myapplication.MainActivity
import com.example.myapplication.data.LogWithCategory
import com.example.myapplication.data.effectiveAttachments
import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.model.ExternalLogEntry
import com.example.myapplication.data.model.LogAttachment
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.model.User
import com.example.myapplication.data.supabase.SupabaseLoginResult
import com.example.myapplication.data.supabase.SupabaseManager
import com.example.myapplication.util.AttachmentTooLargeException
import com.example.myapplication.util.FileUtils
import com.example.myapplication.util.ImportExportUtils
import com.example.myapplication.util.ImportPayloadTooLargeException
import com.example.myapplication.util.PasswordUtils
import com.example.myapplication.util.SavedAttachment
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.http.content.streamProvider
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.origin
import io.ktor.server.request.contentType
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.request.receiveMultipart
import io.ktor.server.request.receiveStream
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.sessions.clear
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import io.ktor.server.sessions.set
import io.ktor.server.sse.SSE
import io.ktor.server.sse.sse
import io.ktor.sse.ServerSentEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

@Serializable
data class WebSession(
    val userId: String,
    val databaseMode: String = "LOCAL",
    val username: String = "",
    val supabaseToken: String = "",
    val localUserId: String? = null,
    val supabaseUserId: String? = null,
    val isApiToken: Boolean = false,
    val cloudProvider: String = CloudProvider.SUPABASE.name
)

@Serializable
data class DatabaseModeRequest(val mode: String)

@Serializable
data class DatabaseModeResponse(
    val current_mode: String,
    val is_supabase_configured: Boolean,
    val supabase_status: String = "unknown",
    val supabase_message: String? = null,
    val cloud_provider: String = CloudProvider.SUPABASE.id,
    val cloud_provider_label: String = CloudProvider.SUPABASE.label,
    val public_signup_enabled: Boolean = true
)

@Serializable
data class SyncResponse(
    val success: Boolean,
    val count: Int,
    val message: String
)

@Serializable
data class LogCreateRequest(
    val message: String,
    val category_id: String? = null,
    val tag_ids: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val pinned: Boolean = false
)

@Serializable
data class CategoryCreateRequest(
    val name: String,
    val color: String = "#3b82f6"
)

@Serializable
data class CategoryApiResponse(
    val id: String,
    val user_id: String,
    val name: String,
    val color: String,
    val created_at: String,
    val log_count: Int = 0
)

@Serializable
data class TagCreateRequest(
    val name: String,
    val color: String = "#64748b"
)

@Serializable
data class TagApiResponse(
    val id: String,
    val name: String,
    val color: String,
    val log_count: Int = 0
)

@Serializable
data class AttachmentApiResponse(
    val id: String,
    val name: String,
    val path: String,
    val size: Long = 0L
)

@Serializable
data class LogApiResponse(
    val id: String,
    val user_id: String,
    val message: String,
    val category_id: String? = null,
    val category_name: String? = null,
    val category_color: String? = null,
    val tags: List<TagApiResponse> = emptyList(),
    val pinned: Boolean,
    val created_at: String,
    val updated_at: String,
    val attachment_name: String? = null,
    val attachment_path: String? = null,
    val attachment_size: Long? = null,
    val attachments: List<AttachmentApiResponse> = emptyList()
)

@Serializable
data class LogsListResponse(
    val logs: List<LogApiResponse>,
    val total: Int
)

@Serializable
data class BootstrapUserResponse(
    val username: String,
    val dialect: String,
    val must_change_password: Boolean = false
)

@Serializable
data class BootstrapStatsResponse(
    val total_logs: Int,
    val pinned_logs: Int,
    val total_categories: Int,
    val active_tags: Int
)

@Serializable
data class BootstrapResponse(
    val user: BootstrapUserResponse,
    val storage_label: String,
    val categories: List<CategoryApiResponse>,
    val tags: List<TagApiResponse>,
    val logs: List<LogApiResponse>,
    val total: Int,
    val stats: BootstrapStatsResponse
)

@Serializable
data class BulkLogRequest(
    val ids: List<String> = emptyList(),
    val action: String,
    val category_id: String? = null,
    val tag: String? = null
)

@Serializable
data class BulkLogResponse(
    val affected: Int
)

@Serializable
data class TagCountApiResponse(
    val tag_id: String,
    val tag_name: String,
    val tag_color: String,
    val count: Int
)

@Serializable
data class CategoryCountApiResponse(
    val category_id: String,
    val category_name: String,
    val category_color: String,
    val count: Int
)

@Serializable
data class DayCountApiResponse(
    val day: String,
    val count: Int
)

@Serializable
data class StatsApiResponse(
    val total_logs: Int,
    val total_categories: Int,
    val total_tags: Int,
    val active_days: Int,
    val pinned_logs: Int = 0,
    val active_tags: Int = 0,
    val by_tag: List<TagCountApiResponse>,
    val by_category: List<CategoryCountApiResponse>,
    val by_day: List<DayCountApiResponse>
)

@Serializable
data class ImportedPreviewRecord(
    val message: String,
    val category: String? = null,
    val tags: List<String> = emptyList(),
    val status: String = "imported"
)

@Serializable
data class ImportPreviewTag(
    val name: String
)

@Serializable
data class ImportPreviewItem(
    val message: String,
    val category_name: String? = null,
    val tags: List<ImportPreviewTag> = emptyList()
)

@Serializable
data class ImportResponse(
    val imported: Int,
    val skipped: Int,
    val failed: Int,
    val total: Int = imported + skipped + failed,
    val categories: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val preview: List<ImportPreviewItem> = emptyList(),
    val preview_records: List<ImportedPreviewRecord> = emptyList(),
    val errors: List<String> = emptyList()
)

@Serializable
data class ErrorResponse(val error: String)

@Serializable
data class SuccessResponse(val success: Boolean)

@Serializable
data class ConfigResponse(
    val postgres_connected: Boolean,
    val cloud_provider: String = CloudProvider.SUPABASE.id,
    val cloud_provider_label: String = CloudProvider.SUPABASE.label,
    val public_signup_enabled: Boolean = true,
    val supabase_configured: Boolean = false,
    val arianet_configured: Boolean = false
)

@Serializable
data class WebSignupResponse(
    val ok: Boolean,
    val auto_logged_in: Boolean = false,
    val username: String? = null,
    val message: String? = null
)

@Serializable
data class LogMutationResponse(
    val success: Boolean,
    val log: LogApiResponse? = null
)

@Serializable
data class MeResponse(
    val user_id: String,
    val username: String,
    val is_admin: Boolean = false,
    val must_change_password: Boolean = false
)

@Serializable
data class AdminCreateUserRequest(
    val username: String,
    val password: String,
    val must_change_password: Boolean = true
)

@Serializable
data class UserSummaryResponse(
    val id: String,
    val username: String,
    val must_change_password: Boolean = false,
    val created_at: String
)

@Serializable
data class AdminUsersListResponse(
    val users: List<UserSummaryResponse>
)

@Serializable
data class ApiTokenCreateRequest(
    val name: String
)

@Serializable
data class ApiTokenResponse(
    val id: String,
    val name: String,
    val token_prefix: String,
    val created_at: String? = null,
    val last_used_at: String? = null,
    val raw_token: String? = null
)

@Serializable
data class WebhookLogRequest(
    val message: String,
    val category_id: String? = null,
    val category: String? = null,
    val tag_ids: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val pinned: Boolean = false
)

@Serializable
data class ExportCategoryItem(
    val id: String,
    val name: String,
    val color: String
)

@Serializable
data class ExportTagItem(
    val id: String,
    val name: String,
    val color: String
)

@Serializable
data class ExportJsonPayload(
    val exported_at: String,
    val categories: List<ExportCategoryItem>,
    val tags: List<ExportTagItem> = emptyList(),
    val logs: List<ExternalLogEntry>
)

private fun ApplicationCall.resolvedSession(): WebSession? {
    return attributes.getOrNull(ResolvedWebSessionKey) ?: sessions.get<WebSession>()
}

class LogServerService : Service() {

    private var server: EmbeddedServer<*, *>? = null
    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private val serverMutex = Mutex()
    private var wifiLock: WifiManager.WifiLock? = null

    private val _logFlow = MutableSharedFlow<LogApiResponse>(extraBufferCapacity = 10)
    private val logFlow = _logFlow.asSharedFlow()

    private val _eventFlow = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 32)
    private val eventFlow = _eventFlow.asSharedFlow()

    private suspend fun emitWorkspaceEvent(userId: String, eventName: String) {
        _eventFlow.emit(userId to eventName)
    }

    companion object {
        const val ACTION_START = "START_SERVER"
        const val ACTION_STOP = "STOP_SERVER"
        const val ACTION_RESTART = "RESTART_SERVER"
        const val EXTRA_PORT = "EXTRA_PORT"
        const val BIND_LOCALHOST = "127.0.0.1"
        const val BIND_ALL_INTERFACES = "0.0.0.0"
        const val DEFAULT_PORT = 8080
        const val MIN_PORT = 1024
        const val MAX_PORT = 65535
        const val NOTIFICATION_ID = 101
        const val CHANNEL_ID = "log_server_channel"
        private const val TAG = "LogServerService"
        private const val DASHBOARD_CSP =
            "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; font-src 'self' https://fonts.gstatic.com; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'"
        private const val LOGIN_CSP =
            "default-src 'self'; script-src 'self' 'unsafe-inline' https://challenges.cloudflare.com; style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; font-src 'self' https://fonts.gstatic.com; img-src 'self' data:; frame-src https://challenges.cloudflare.com; connect-src 'self' https://challenges.cloudflare.com; frame-ancestors 'none'; base-uri 'self'; form-action 'self'"

        private fun logDebugError(message: String, error: Throwable) {
            if (BuildConfig.DEBUG) {
                Log.w(TAG, message, error)
            }
        }

        var isRunning = false
        var activePort = DEFAULT_PORT
        var activeHost = BIND_ALL_INTERFACES

        private val _isRunningFlow = MutableStateFlow(false)
        val isRunningFlow: StateFlow<Boolean> = _isRunningFlow.asStateFlow()

        private val _activePortFlow = MutableStateFlow(DEFAULT_PORT)
        val activePortFlow: StateFlow<Int> = _activePortFlow.asStateFlow()

        private val _activeHostFlow = MutableStateFlow(BIND_ALL_INTERFACES)
        val activeHostFlow: StateFlow<String> = _activeHostFlow.asStateFlow()

        private val _serverErrorFlow = MutableStateFlow<String?>(null)
        val serverErrorFlow: StateFlow<String?> = _serverErrorFlow.asStateFlow()

        fun clearServerError() {
            _serverErrorFlow.value = null
        }

        fun getDisplayHost(bindHost: String = activeHost): String {
            return if (bindHost == BIND_ALL_INTERFACES) {
                getLocalIpAddress() ?: BIND_LOCALHOST
            } else {
                BIND_LOCALHOST
            }
        }

        fun getLocalIpAddress(): String? {
            try {
                val en = NetworkInterface.getNetworkInterfaces()
                while (en.hasMoreElements()) {
                    val intf = en.nextElement()
                    val enumIpAddr = intf.inetAddresses
                    while (enumIpAddr.hasMoreElements()) {
                        val inetAddress = enumIpAddr.nextElement()
                        if (!inetAddress.isLoopbackAddress && inetAddress is Inet4Address) {
                            return inetAddress.hostAddress
                        }
                    }
                }
            } catch (ex: Exception) {
                logDebugError("Failed to enumerate network interfaces", ex)
            }
            return null
        }
    }

    private fun startDataSyncForeground(message: String) {
        val notification = createNotification(message)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        _serverErrorFlow.value = "Local web server stopped automatically after reaching the system background time limit."
        isRunning = false
        _isRunningFlow.value = false
        LogServerTileService.requestTileUpdate(applicationContext)
        try {
            server?.stop(300, 600)
        } catch (_: Exception) {
        }
        server = null
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requestedPort = intent?.getIntExtra(EXTRA_PORT, -1)?.takeIf { it in MIN_PORT..MAX_PORT }
        when (intent?.action) {
            ACTION_START -> {
                createNotificationChannel()
                startDataSyncForeground("Starting server...")
                startServer(requestedPort = requestedPort, forceRestart = false)
            }
            ACTION_RESTART -> {
                createNotificationChannel()
                startDataSyncForeground("Restarting server...")
                startServer(requestedPort = requestedPort, forceRestart = true)
            }
            ACTION_STOP -> {
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun formatIsoUtc(millis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(millis))
    }

    private fun LogWithCategory.toApiResponse(): LogApiResponse {
        val attItems = effectiveAttachments().map { att ->
            AttachmentApiResponse(
                id = att.id,
                name = FileUtils.resolveLegacyDisplayName(
                    storedFileName = att.filePath.substringAfterLast("/"),
                    attachmentName = att.fileName
                ),
                path = att.filePath.substringAfterLast("/"),
                size = att.fileSize
            )
        }
        val firstAtt = attItems.firstOrNull()
        return LogApiResponse(
            id = log.id,
            user_id = log.userId,
            message = log.message,
            category_id = log.categoryId,
            category_name = categoryName,
            category_color = categoryColor,
            tags = tags.map { TagApiResponse(id = it.id, name = it.name, color = it.color) },
            pinned = log.pinned,
            created_at = formatIsoUtc(log.createdAt),
            updated_at = formatIsoUtc(log.updatedAt),
            attachment_name = firstAtt?.name ?: log.attachmentName,
            attachment_path = firstAtt?.path ?: log.attachmentPath?.substringAfterLast("/"),
            attachment_size = firstAtt?.size ?: log.attachmentSize,
            attachments = attItems
        )
    }

    private fun startServer(
        requestedPort: Int? = null,
        forceRestart: Boolean = false
    ) {
        val logApp = application as LogApplication
        val repository = logApp.repository
        val logDao = logApp.database.logDao()

        suspend fun seedLocalDefaultsIfEmpty(userId: String) {
            if (logDao.getCategoryCount(userId) == 0) {
                listOf(
                    Category(userId = userId, name = "General", color = "#3b82f6"),
                    Category(userId = userId, name = "System", color = "#10b981"),
                    Category(userId = userId, name = "Download", color = "#f59e0b"),
                    Category(userId = userId, name = "API", color = "#8b5cf6"),
                    Category(userId = userId, name = "Temp", color = "#ef4444")
                ).forEach { logDao.insertCategory(it) }
            }
            if (logDao.getAllTags(userId).first().isEmpty()) {
                listOf(
                    Tag(userId = userId, name = "important", color = "#ef4444"),
                    Tag(userId = userId, name = "network", color = "#3b82f6"),
                    Tag(userId = userId, name = "review", color = "#f59e0b"),
                    Tag(userId = userId, name = "resolved", color = "#10b981")
                ).forEach { logDao.insertTag(it) }
            }
        }

        suspend fun buildLogApiResponse(
            log: LogEntry,
            userId: String,
            mode: DatabaseMode
        ): LogApiResponse {
            val cat = log.categoryId?.takeIf { it.isNotBlank() }?.let {
                repository.getCategoryByIdForMode(it, mode, userId)
            }
            val tags = repository.getTagsForLogForMode(log.id, userId, mode)
            val storedAttachments = if (mode == DatabaseMode.LOCAL) {
                repository.getAttachmentsForLogForMode(log.id, userId, mode)
            } else {
                emptyList()
            }
            val attItems = when {
                storedAttachments.isNotEmpty() -> storedAttachments.map { att ->
                    AttachmentApiResponse(
                        id = att.id,
                        name = FileUtils.resolveLegacyDisplayName(
                            storedFileName = att.filePath.substringAfterLast("/"),
                            attachmentName = att.fileName
                        ),
                        path = att.filePath.substringAfterLast("/"),
                        size = att.fileSize
                    )
                }
                mode == DatabaseMode.LOCAL && !log.attachmentPath.isNullOrBlank() -> listOf(
                    AttachmentApiResponse(
                        id = "legacy_${log.id}",
                        name = FileUtils.resolveLegacyDisplayName(
                            storedFileName = log.attachmentPath.substringAfterLast("/"),
                            attachmentName = log.attachmentName
                        ),
                        path = log.attachmentPath.substringAfterLast("/"),
                        size = log.attachmentSize ?: 0L
                    )
                )
                else -> emptyList()
            }
            val firstAtt = attItems.firstOrNull()
            return LogApiResponse(
                id = log.id,
                user_id = userId,
                message = log.message,
                category_id = log.categoryId,
                category_name = cat?.name,
                category_color = cat?.color,
                tags = tags.map { TagApiResponse(id = it.id, name = it.name, color = it.color) },
                pinned = log.pinned,
                created_at = formatIsoUtc(log.createdAt),
                updated_at = formatIsoUtc(log.updatedAt),
                attachment_name = firstAtt?.name ?: log.attachmentName,
                attachment_path = firstAtt?.path ?: log.attachmentPath?.substringAfterLast("/"),
                attachment_size = firstAtt?.size ?: log.attachmentSize,
                attachments = attItems
            )
        }

        serviceScope.launch {
            serverMutex.withLock {
                if (isRunning && !forceRestart) return@withLock

                val resolvedPort = requestedPort
                    ?: try {
                        logApp.userManager.serverPort.first().takeIf { it in MIN_PORT..MAX_PORT } ?: DEFAULT_PORT
                    } catch (_: Exception) {
                        DEFAULT_PORT
                    }

                val bindHost = BIND_ALL_INTERFACES
                val loginRateLimiter = InMemoryRateLimiter(maxAttempts = 10, windowMs = 60_000L)
                val signupRateLimiter = InMemoryRateLimiter(maxAttempts = 5, windowMs = 300_000L)

                if (server != null) {
                    try {
                        server?.stop(300, 600)
                    } catch (_: Exception) {
                    }
                    server = null
                    isRunning = false
                    _isRunningFlow.value = false
                }

                if (wifiLock == null) {
                    val wifiLockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        @Suppress("DEPRECATION")
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    wifiLock = (getSystemService(Context.WIFI_SERVICE) as WifiManager)
                        .createWifiLock(wifiLockMode, "LogServerLock")
                }
                if (wifiLock?.isHeld != true) {
                    try {
                        wifiLock?.acquire()
                    } catch (_: Exception) {
                    }
                }

                _serverErrorFlow.value = null

                try {
                    server = embeddedServer(CIO, port = resolvedPort, host = bindHost) {
                    install(ContentNegotiation) {
                        json(Json {
                            prettyPrint = true
                            encodeDefaults = true
                            ignoreUnknownKeys = true
                            isLenient = false
                        })
                    }
                    install(SSE)
                    installWebServerSessions()
                    installWebServerAuthInterceptor { rawToken ->
                        val matched = logApp.userManager.authenticateLocalApiToken(rawToken)
                        matched?.let {
                            val owner = logDao.getUserById(it.userId)
                            AuthenticatedApiTokenOwner(
                                userId = it.userId,
                                username = owner?.username ?: "api"
                            )
                        }
                    }
                    routing {

                        suspend fun serveDashboardHtml(call: ApplicationCall) {
                            val session = call.sessions.get<WebSession>()
                            if (session == null) {
                                call.respondRedirect("/login")
                            } else {
                                try {
                                    val html = assets.open("web/index.html").bufferedReader().use { it.readText() }
                                    call.response.header("Content-Security-Policy", DASHBOARD_CSP)
                                    call.response.header("X-Content-Type-Options", "nosniff")
                                    call.respondText(html, ContentType.Text.Html)
                                } catch (e: Exception) {
                                    logDebugError("Failed to load index.html", e)
                                    call.respondText(
                                        "Unable to load dashboard page.",
                                        status = HttpStatusCode.InternalServerError
                                    )
                                }
                            }
                        }

                        get("/") { serveDashboardHtml(call) }
                        get("/index.html") { serveDashboardHtml(call) }

                        get("/login") {
                            try {
                                val html = assets.open("web/login.html").bufferedReader().use { it.readText() }
                                call.response.header("Content-Security-Policy", LOGIN_CSP)
                                call.response.header("X-Content-Type-Options", "nosniff")
                                call.respondText(html, ContentType.Text.Html)
                            } catch (e: Exception) {
                                logDebugError("Failed to load login.html", e)
                                call.respondText(
                                    "Unable to load login page.",
                                    status = HttpStatusCode.InternalServerError
                                )
                            }
                        }

                        get("/static/{path...}") {
                            val relativePath = call.parameters.getAll("path")
                                ?.joinToString("/")
                                ?.takeIf { !it.contains("..") } ?: ""
                            try {
                                val bytes = assets.open("web/$relativePath").use { it.readBytes() }
                                val contentType = when {
                                    relativePath.endsWith(".js") -> ContentType("application", "javascript")
                                    relativePath.endsWith(".css") -> ContentType.Text.CSS
                                    relativePath.endsWith(".html") -> ContentType.Text.Html
                                    relativePath.endsWith(".svg") -> ContentType.Image.SVG
                                    relativePath.endsWith(".png") -> ContentType.Image.PNG
                                    relativePath.endsWith(".jpg") || relativePath.endsWith(".jpeg") -> ContentType.Image.JPEG
                                    relativePath.endsWith(".woff2") -> ContentType("font", "woff2")
                                    relativePath.endsWith(".woff") -> ContentType("font", "woff")
                                    relativePath.endsWith(".ttf") -> ContentType("font", "ttf")
                                    relativePath.endsWith(".json") -> ContentType.Application.Json
                                    else -> ContentType.Application.OctetStream
                                }
                                call.response.header(HttpHeaders.CacheControl, "public, max-age=31536000")
                                call.respondBytes(bytes, contentType)
                            } catch (_: Exception) {
                                call.respond(HttpStatusCode.NotFound)
                            }
                        }

                        get("/uploads/{name}") {
                            val session = call.resolvedSession() ?: return@get call.respond(HttpStatusCode.Unauthorized)
                            val mode = try {
                                DatabaseMode.valueOf(session.databaseMode)
                            } catch (_: Exception) {
                                DatabaseMode.LOCAL
                            }
                            if (mode != DatabaseMode.LOCAL) {
                                call.respond(HttpStatusCode.NotFound)
                                return@get
                            }
                            val rawName = call.parameters["name"] ?: return@get call.respond(HttpStatusCode.BadRequest)
                            val safeName = File(rawName).name
                            if (safeName.isBlank() || !repository.isAttachmentOwnedByUser(safeName, session.userId)) {
                                call.respond(HttpStatusCode.NotFound)
                                return@get
                            }
                            val file = File(filesDir, safeName)
                            val basePath = filesDir.canonicalFile.toPath()
                            val targetPath = file.canonicalFile.toPath()
                            if (targetPath.startsWith(basePath) && file.exists() && file.isFile) {
                                val originalName = FileUtils.resolveLegacyDisplayName(safeName)
                                call.response.header("X-Content-Type-Options", "nosniff")
                                call.response.header(
                                    HttpHeaders.ContentDisposition,
                                    ContentDisposition.Attachment
                                        .withParameter(ContentDisposition.Parameters.FileName, originalName)
                                        .toString()
                                )
                                call.respondFile(file)
                            } else {
                                call.respond(HttpStatusCode.NotFound)
                            }
                        }

                        route("/api") {
                            get("/health") {
                                val activeProvider = try {
                                    repository.userManager.cloudProvider.first()
                                } catch (_: Exception) {
                                    SupabaseManager.getActiveProvider()
                                }
                                call.respond(
                                    ConfigResponse(
                                        postgres_connected = SupabaseManager.isConfigured(activeProvider),
                                        cloud_provider = activeProvider.id,
                                        cloud_provider_label = activeProvider.label,
                                        public_signup_enabled = activeProvider.publicSignupEnabled,
                                        supabase_configured = SupabaseManager.isConfigured(CloudProvider.SUPABASE),
                                        arianet_configured = SupabaseManager.isConfigured(CloudProvider.ARIANET)
                                    )
                                )
                            }
                            get("/config") {
                                val activeProvider = try {
                                    repository.userManager.cloudProvider.first()
                                } catch (_: Exception) {
                                    SupabaseManager.getActiveProvider()
                                }
                                call.respond(
                                    ConfigResponse(
                                        postgres_connected = SupabaseManager.isConfigured(activeProvider),
                                        cloud_provider = activeProvider.id,
                                        cloud_provider_label = activeProvider.label,
                                        public_signup_enabled = activeProvider.publicSignupEnabled,
                                        supabase_configured = SupabaseManager.isConfigured(CloudProvider.SUPABASE),
                                        arianet_configured = SupabaseManager.isConfigured(CloudProvider.ARIANET)
                                    )
                                )
                            }

                            post("/login") {
                                try {
                                    val clientKey = call.request.origin.remoteHost.ifBlank { "unknown" }
                                    if (!loginRateLimiter.tryAcquire(clientKey)) {
                                        call.respond(
                                            HttpStatusCode.TooManyRequests,
                                            ErrorResponse("Too many login attempts. Please wait a minute and try again.")
                                        )
                                        return@post
                                    }
                                    val params = call.receive<Map<String, String>>()
                                    val username = params["username"]?.trim() ?: ""
                                    val password = params["password"] ?: ""
                                    val requestedDbType = params["db_type"]?.trim()?.lowercase()
                                    val requestedProvider = params["cloud_provider"]?.trim()
                                    if (username.isBlank() || password.isBlank()) {
                                        call.respond(HttpStatusCode.BadRequest, ErrorResponse("Username and password are required"))
                                        return@post
                                    }

                                    val appMode = when (requestedDbType) {
                                        "postgres", "supabase", "cloud" -> DatabaseMode.SUPABASE
                                        "local", "sqlite" -> DatabaseMode.LOCAL
                                        else -> try {
                                            repository.userManager.databaseMode.first()
                                        } catch (_: Exception) {
                                            DatabaseMode.LOCAL
                                        }
                                    }

                                    if (appMode == DatabaseMode.SUPABASE) {
                                        val activeProvider = if (!requestedProvider.isNullOrBlank()) {
                                            CloudProvider.fromKey(requestedProvider)
                                        } else {
                                            try {
                                                repository.userManager.cloudProvider.first()
                                            } catch (_: Exception) {
                                                SupabaseManager.getActiveProvider()
                                            }
                                        }
                                        if (!SupabaseManager.isConfigured(activeProvider)) {
                                            call.respond(
                                                HttpStatusCode.BadRequest,
                                                ErrorResponse("${activeProvider.label} is not configured in this build.")
                                            )
                                            return@post
                                        }
                                        if (!repository.userManager.isInternetAvailable()) {
                                            call.respond(
                                                HttpStatusCode.ServiceUnavailable,
                                                ErrorResponse("No internet connection. Cannot reach ${activeProvider.shortLabel} server.")
                                            )
                                            return@post
                                        }
                                        when (val result = repository.supabaseLogService.login(
                                            username = username,
                                            passwordPlain = password,
                                            persistToClientSession = false,
                                            provider = activeProvider
                                        )) {
                                            is SupabaseLoginResult.Success -> {
                                                val remoteUser = result.user
                                                // Keep cloud web sessions strictly isolated per provider
                                                // from the Android app singleton and from Local SQLite accounts.
                                                loginRateLimiter.reset(clientKey)
                                                call.sessions.set(
                                                    WebSession(
                                                        userId = remoteUser.id,
                                                        databaseMode = DatabaseMode.SUPABASE.name,
                                                        username = remoteUser.username,
                                                        supabaseToken = result.sessionToken,
                                                        localUserId = null,
                                                        supabaseUserId = remoteUser.id,
                                                        cloudProvider = activeProvider.name
                                                    )
                                                )
                                                call.respond(SuccessResponse(true))
                                            }
                                            is SupabaseLoginResult.Failure -> {
                                                call.respond(HttpStatusCode.Unauthorized, ErrorResponse(result.message))
                                            }
                                        }
                                        return@post
                                    }

                                    val localUser = logDao.getUserByUsername(username)
                                        ?: if (username != username.lowercase()) {
                                            logDao.getUserByUsername(username.lowercase())
                                        } else {
                                            null
                                        }
                                    if (localUser != null && PasswordUtils.checkPassword(password, localUser.passwordHash)) {
                                        seedLocalDefaultsIfEmpty(localUser.id)
                                        loginRateLimiter.reset(clientKey)
                                        call.sessions.set(
                                            WebSession(
                                                userId = localUser.id,
                                                databaseMode = DatabaseMode.LOCAL.name,
                                                username = localUser.username,
                                                localUserId = localUser.id
                                            )
                                        )
                                        call.respond(SuccessResponse(true))
                                    } else {
                                        call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Invalid credentials"))
                                    }
                                } catch (e: Exception) {
                                    logDebugError("Web login error", e)
                                    call.respond(HttpStatusCode.InternalServerError, ErrorResponse("Login failed. Please try again."))
                                }
                            }

                            post("/signup") {
                                try {
                                    val clientKey = call.request.origin.remoteHost.ifBlank { "unknown" }
                                    if (!signupRateLimiter.tryAcquire(clientKey)) {
                                        call.respond(
                                            HttpStatusCode.TooManyRequests,
                                            ErrorResponse("Too many sign-up attempts. Please try again later.")
                                        )
                                        return@post
                                    }
                                    val params = call.receive<Map<String, String>>()
                                    val dbType = params["db_type"]?.trim()?.lowercase() ?: "postgres"
                                    if (dbType != "local" && dbType != "sqlite") {
                                        val requestedProvider = params["cloud_provider"]?.trim()
                                        val activeProvider = if (!requestedProvider.isNullOrBlank()) {
                                            CloudProvider.fromKey(requestedProvider)
                                        } else {
                                            try {
                                                repository.userManager.cloudProvider.first()
                                            } catch (_: Exception) {
                                                SupabaseManager.getActiveProvider()
                                            }
                                        }
                                        call.respond(
                                            HttpStatusCode.Forbidden,
                                            ErrorResponse("${activeProvider.label} sign up is only available inside the Android app.")
                                        )
                                        return@post
                                    }

                                    val username = params["username"]?.trim() ?: ""
                                    val password = params["password"] ?: ""
                                    val (signupAllowed, signupDenyMsg) = isLocalSignupAllowed(
                                        username = username
                                    )
                                    if (!signupAllowed) {
                                        call.respond(
                                            HttpStatusCode.Forbidden,
                                            ErrorResponse(signupDenyMsg ?: "Sign up is not permitted.")
                                        )
                                        return@post
                                    }
                                    if (username.length < 2 || username.length > 64) {
                                        call.respond(
                                            HttpStatusCode.BadRequest,
                                            ErrorResponse("Username must be between 2 and 64 characters")
                                        )
                                        return@post
                                    }
                                    if (password.length < 6 || password.length > 128) {
                                        call.respond(
                                            HttpStatusCode.BadRequest,
                                            ErrorResponse("Password must be between 6 and 128 characters")
                                        )
                                        return@post
                                    }

                                    val existing = logDao.getUserByUsername(username)
                                        ?: if (username != username.lowercase()) {
                                            logDao.getUserByUsername(username.lowercase())
                                        } else {
                                            null
                                        }
                                    if (existing != null) {
                                        call.respond(
                                            HttpStatusCode.Conflict,
                                            ErrorResponse("Username \"$username\" already exists")
                                        )
                                        return@post
                                    }

                                    val newUser = User(
                                        username = username,
                                        passwordHash = PasswordUtils.hashPassword(password),
                                        mustChangePassword = false
                                    )
                                    logDao.insertUser(newUser)
                                    seedLocalDefaultsIfEmpty(newUser.id)
                                    call.sessions.set(
                                        WebSession(
                                            userId = newUser.id,
                                            databaseMode = DatabaseMode.LOCAL.name,
                                            username = newUser.username,
                                            localUserId = newUser.id
                                        )
                                    )
                                    call.respond(
                                        HttpStatusCode.Created,
                                        WebSignupResponse(
                                            ok = true,
                                            auto_logged_in = true,
                                            username = newUser.username,
                                            message = "Account created and signed in."
                                        )
                                    )
                                } catch (e: Exception) {
                                    logDebugError("Web sign-up error", e)
                                    call.respond(
                                        HttpStatusCode.InternalServerError,
                                        ErrorResponse("Sign up failed. Please try again.")
                                    )
                                }
                            }

                            run {
                                fun getCurrentMode(session: WebSession): DatabaseMode {
                                    return try {
                                        DatabaseMode.valueOf(session.databaseMode)
                                    } catch (_: Exception) {
                                        DatabaseMode.LOCAL
                                    }
                                }

                                fun getSessionProvider(session: WebSession): CloudProvider {
                                    return CloudProvider.fromKey(session.cloudProvider)
                                }

                                suspend fun <T> withSupabaseSession(session: WebSession, block: suspend () -> T): T {
                                    return repository.supabaseLogService.withIsolatedSession(
                                        getSessionProvider(session),
                                        session.supabaseToken,
                                        block
                                    )
                                }

                                suspend fun <T> withSessionScope(
                                    session: WebSession,
                                    mode: DatabaseMode,
                                    block: suspend () -> T
                                ): T {
                                    return if (mode == DatabaseMode.SUPABASE) {
                                        repository.supabaseLogService.withIsolatedSession(
                                            getSessionProvider(session),
                                            session.supabaseToken,
                                            block
                                        )
                                    } else {
                                        // Local SQLite routes never need a cloud token, and stay isolated
                                        // from the Android app's singleton cloud session.
                                        repository.supabaseLogService.withLocalIsolationScope(block)
                                    }
                                }

                                suspend fun respondMutationError(call: ApplicationCall, label: String, error: Exception) {
                                    logDebugError(label, error)
                                    val msg = error.message.orEmpty()
                                    when {
                                        msg.contains("UNAUTHORIZED", ignoreCase = true) ->
                                            call.respond(
                                                HttpStatusCode.Unauthorized,
                                                ErrorResponse("Session expired or unauthorized. Please sign in again.")
                                            )
                                        error is io.ktor.server.plugins.BadRequestException ||
                                            error is kotlinx.serialization.SerializationException ||
                                            error is IllegalArgumentException ->
                                            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid request payload."))
                                        else ->
                                            call.respond(HttpStatusCode.InternalServerError, ErrorResponse("$label. Please try again."))
                                    }
                                }

                                suspend fun resolveSessionUser(session: WebSession): User? {
                                    val provider = getSessionProvider(session)
                                    if (getCurrentMode(session) == DatabaseMode.SUPABASE && SupabaseManager.isConfigured(provider)) {
                                        val remoteUser = withSupabaseSession(session) {
                                            repository.supabaseLogService.fetchMe()
                                        }
                                        if (remoteUser != null) return remoteUser
                                    }
                                    return logDao.getUserById(session.userId)
                                }

                                suspend fun isAdminSession(session: WebSession): Boolean {
                                    if (session.username.equals("admin", ignoreCase = true)) return true
                                    return resolveSessionUser(session)?.username?.equals("admin", ignoreCase = true) == true
                                }

                                suspend fun resolveTagIds(
                                    userId: String,
                                    mode: DatabaseMode,
                                    explicitIds: List<String>,
                                    tagNames: List<String>
                                ): List<String> {
                                    val resolved = explicitIds.map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
                                    if (tagNames.isNotEmpty()) {
                                        val existingTags = repository.getAllTagsForMode(userId, mode).first().toMutableList()
                                        for (rawName in tagNames) {
                                            val clean = rawName.trim().removePrefix("#").trim()
                                            if (clean.isEmpty()) continue
                                            val matched = existingTags.find { it.name.equals(clean, ignoreCase = true) }
                                            if (matched != null) {
                                                if (!resolved.contains(matched.id)) resolved.add(matched.id)
                                            } else {
                                                val newTag = Tag(
                                                    id = UUID.randomUUID().toString(),
                                                    userId = userId,
                                                    name = clean,
                                                    color = "#64748b"
                                                )
                                                val newId = repository.insertTagForMode(newTag, mode)
                                                existingTags.add(newTag.copy(id = newId))
                                                resolved.add(newId)
                                            }
                                        }
                                    }
                                    return resolved.distinct()
                                }

                                get("/me") {
                                    val session = call.resolvedSession()!!
                                    val user = resolveSessionUser(session)
                                    val uname = user?.username ?: session.username.ifBlank { "User" }
                                    call.respond(
                                        MeResponse(
                                            user_id = session.userId,
                                            username = uname,
                                            is_admin = uname.equals("admin", ignoreCase = true),
                                            must_change_password = user?.mustChangePassword ?: false
                                        )
                                    )
                                }

                                get("/bootstrap") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    try {
                                        val response = withSessionScope(session, mode) {
                                            if (mode == DatabaseMode.SUPABASE) {
                                                repository.ensureSupabaseWorkspaceReachable(session.userId)
                                            }
                                            val user = resolveSessionUser(session)
                                            val uname = user?.username ?: session.username.ifBlank { "User" }
                                            val dialect = if (mode == DatabaseMode.SUPABASE) "postgres" else "sqlite"
                                            val storageLabel = if (mode == DatabaseMode.SUPABASE) {
                                                getSessionProvider(session).label
                                            } else {
                                                "Local SQLite"
                                            }

                                            val rawCats = repository.getAllCategoriesForMode(session.userId, mode).first()
                                            val rawTags = repository.getAllTagsForMode(session.userId, mode).first()
                                            val catCounts = repository.getLogCountsByCategoryForMode(session.userId, mode).first()
                                                .associate { it.categoryId to it.count }
                                            val tagCounts = repository.getLogCountsByTagForMode(session.userId, mode).first()
                                            val tagCountMap = tagCounts.associate { it.tagId to it.count }
                                            val allLogs = repository.getFilteredLogsForMode(session.userId, mode).first()
                                            val pinnedCount = allLogs.count { it.log.pinned }

                                            BootstrapResponse(
                                                user = BootstrapUserResponse(
                                                    username = uname,
                                                    dialect = dialect,
                                                    must_change_password = user?.mustChangePassword ?: false
                                                ),
                                                storage_label = storageLabel,
                                                categories = rawCats.map { c ->
                                                    CategoryApiResponse(
                                                        id = c.id,
                                                        user_id = c.userId,
                                                        name = c.name,
                                                        color = c.color,
                                                        created_at = formatIsoUtc(c.createdAt),
                                                        log_count = catCounts[c.id] ?: 0
                                                    )
                                                },
                                                tags = rawTags.map { t ->
                                                    TagApiResponse(
                                                        id = t.id,
                                                        name = t.name,
                                                        color = t.color,
                                                        log_count = tagCountMap[t.id] ?: 0
                                                    )
                                                },
                                                logs = allLogs.take(20).map { it.toApiResponse() },
                                                total = allLogs.size,
                                                stats = BootstrapStatsResponse(
                                                    total_logs = allLogs.size,
                                                    pinned_logs = pinnedCount,
                                                    total_categories = rawCats.size,
                                                    active_tags = tagCounts.count { it.count > 0 }
                                                )
                                            )
                                        }
                                        call.respond(response)
                                    } catch (e: Exception) {
                                        logDebugError("Web bootstrap failed", e)
                                        call.respond(
                                            HttpStatusCode.ServiceUnavailable,
                                            ErrorResponse("Cannot reach workspace server.")
                                        )
                                    }
                                }

                                sse("/events") {
                                    val session = call.resolvedSession()!!
                                    eventFlow.collect { (ownerId, eventName) ->
                                        if (ownerId == session.userId) {
                                            send(ServerSentEvent(data = "{}", event = eventName))
                                        }
                                    }
                                }

                                suspend fun resolveSupabaseConnectionInfo(session: WebSession): Pair<String, String?> {
                                    val provider = getSessionProvider(session)
                                    if (!SupabaseManager.isConfigured(provider)) {
                                        return "not_configured" to "${provider.label} is not configured in this build."
                                    }
                                    if (session.supabaseToken.isBlank()) {
                                        return "session_required" to "Sign out and sign in with ${provider.label} mode to establish a cloud session."
                                    }
                                    val status = withSupabaseSession(session) {
                                        repository.testSupabaseConnection()
                                    }
                                    return when (status) {
                                        is com.example.myapplication.data.supabase.SupabaseConnectionStatus.Connected ->
                                            "connected" to "Connected"
                                        is com.example.myapplication.data.supabase.SupabaseConnectionStatus.Disconnected ->
                                            "offline" to status.message
                                        is com.example.myapplication.data.supabase.SupabaseConnectionStatus.SessionRequired ->
                                            "session_required" to status.message
                                        is com.example.myapplication.data.supabase.SupabaseConnectionStatus.NotConfigured ->
                                            "not_configured" to status.message
                                        else -> "unknown" to null
                                    }
                                }

                                get("/database-mode") {
                                    val session = call.resolvedSession()!!
                                    val provider = getSessionProvider(session)
                                    val (st, msg) = resolveSupabaseConnectionInfo(session)
                                    call.respond(
                                        DatabaseModeResponse(
                                            current_mode = session.databaseMode,
                                            is_supabase_configured = SupabaseManager.isConfigured(provider),
                                            supabase_status = st,
                                            supabase_message = msg,
                                            cloud_provider = provider.id,
                                            cloud_provider_label = provider.label,
                                            public_signup_enabled = provider.publicSignupEnabled
                                        )
                                    )
                                }

                                post("/database-mode") {
                                    val session = call.resolvedSession()!!
                                    val provider = getSessionProvider(session)
                                    val req = call.receive<DatabaseModeRequest>()
                                    val targetMode = try {
                                        DatabaseMode.valueOf(req.mode)
                                    } catch (_: Exception) {
                                        DatabaseMode.LOCAL
                                    }
                                    if (targetMode == DatabaseMode.SUPABASE && !SupabaseManager.isConfigured(provider)) {
                                        call.respond(
                                            HttpStatusCode.BadRequest,
                                            ErrorResponse("${provider.label} is not configured in this build.")
                                        )
                                        return@post
                                    }
                                    if (targetMode == DatabaseMode.SUPABASE) {
                                        if (session.supabaseToken.isBlank()) {
                                            call.respond(
                                                HttpStatusCode.Unauthorized,
                                                ErrorResponse("Please sign out and sign in with ${provider.label} mode first to establish a secure cloud session.")
                                            )
                                            return@post
                                        }
                                        val connStatus = withSupabaseSession(session) {
                                            repository.testSupabaseConnection()
                                        }
                                        when (connStatus) {
                                            is com.example.myapplication.data.supabase.SupabaseConnectionStatus.Connected -> Unit
                                            is com.example.myapplication.data.supabase.SupabaseConnectionStatus.SessionRequired -> {
                                                call.respond(
                                                    HttpStatusCode.Unauthorized,
                                                    ErrorResponse("Please sign out and sign in with ${provider.label} mode first to establish a secure cloud session.")
                                                )
                                                return@post
                                            }
                                            is com.example.myapplication.data.supabase.SupabaseConnectionStatus.Disconnected -> {
                                                call.respond(
                                                    HttpStatusCode.ServiceUnavailable,
                                                    ErrorResponse(connStatus.message)
                                                )
                                                return@post
                                            }
                                            is com.example.myapplication.data.supabase.SupabaseConnectionStatus.NotConfigured -> {
                                                call.respond(
                                                    HttpStatusCode.BadRequest,
                                                    ErrorResponse(connStatus.message)
                                                )
                                                return@post
                                            }
                                            else -> {
                                                call.respond(
                                                    HttpStatusCode.ServiceUnavailable,
                                                    ErrorResponse("Cannot reach ${provider.shortLabel} server.")
                                                )
                                                return@post
                                            }
                                        }
                                    }
                                    val updatedSession = if (targetMode == DatabaseMode.LOCAL) {
                                        val localId = session.localUserId?.takeIf { it.isNotBlank() }
                                        if (localId == null) {
                                            call.respond(
                                                HttpStatusCode.Forbidden,
                                                ErrorResponse("Please sign in with Local SQLite mode to access local data.")
                                            )
                                            return@post
                                        }
                                        val localUser = logDao.getUserById(localId)
                                        seedLocalDefaultsIfEmpty(localId)
                                        session.copy(
                                            userId = localId,
                                            databaseMode = targetMode.name,
                                            username = localUser?.username ?: session.username,
                                            localUserId = localId
                                        )
                                    } else {
                                        val supaId = session.supabaseUserId?.takeIf { it.isNotBlank() } ?: session.userId
                                        session.copy(
                                            userId = supaId,
                                            databaseMode = targetMode.name,
                                            supabaseUserId = supaId
                                        )
                                    }
                                    call.sessions.set(updatedSession)
                                    val (st, msg) = if (targetMode == DatabaseMode.SUPABASE) {
                                        "connected" to "Connected"
                                    } else {
                                        resolveSupabaseConnectionInfo(updatedSession)
                                    }
                                    call.respond(
                                        DatabaseModeResponse(
                                            current_mode = targetMode.name,
                                            is_supabase_configured = SupabaseManager.isConfigured(provider),
                                            supabase_status = st,
                                            supabase_message = msg,
                                            cloud_provider = provider.id,
                                            cloud_provider_label = provider.label,
                                            public_signup_enabled = provider.publicSignupEnabled
                                        )
                                    )
                                }

                                post("/sync") {
                                    val session = call.resolvedSession()!!
                                    if (session.supabaseToken.isBlank() || session.localUserId.isNullOrBlank()) {
                                        call.respond(
                                            HttpStatusCode.Unauthorized,
                                            ErrorResponse("Cross-database sync requires both an isolated Local SQLite and Supabase session.")
                                        )
                                        return@post
                                    }
                                    val direction = call.request.queryParameters["direction"] ?: "local_to_supabase"
                                    val cloudUserId = session.supabaseUserId ?: session.userId
                                    val localUserId = session.localUserId
                                    try {
                                        val count = withSupabaseSession(session) {
                                            when (direction) {
                                                "supabase_to_local", "cloud_to_local" ->
                                                    repository.syncSupabaseToLocal(cloudUserId, localUserIdOverride = localUserId)
                                                else ->
                                                    repository.syncLocalToSupabase(cloudUserId, localUserIdOverride = localUserId)
                                            }
                                        }
                                        call.respond(
                                            SyncResponse(
                                                success = true,
                                                count = count,
                                                message = "Successfully synced $count logs"
                                            )
                                        )
                                    } catch (e: Exception) {
                                        logDebugError("Web sync failed", e)
                                        call.respond(
                                            HttpStatusCode.InternalServerError,
                                            ErrorResponse("Sync failed. Please try again.")
                                        )
                                    }
                                }

                                post("/change-password") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val params = call.receive<Map<String, String>>()
                                    val current = params["current_password"] ?: ""
                                    val next = params["new_password"] ?: ""
                                    val localUser = logDao.getUserById(session.userId)
                                    if (mode == DatabaseMode.SUPABASE) {
                                        val provider = getSessionProvider(session)
                                        if (!SupabaseManager.isConfigured(provider)) {
                                            call.respond(HttpStatusCode.BadRequest, ErrorResponse("${provider.label} is not configured."))
                                            return@post
                                        }
                                        if (next.length < 6 || next.length > 128) {
                                            call.respond(
                                                HttpStatusCode.BadRequest,
                                                ErrorResponse("New password must be between 6 and 128 characters")
                                            )
                                            return@post
                                        }
                                        val res = withSupabaseSession(session) {
                                            repository.supabaseLogService.changePassword(current, next)
                                        }
                                        if (!res.success) {
                                            call.respond(
                                                HttpStatusCode.BadRequest,
                                                ErrorResponse(res.errorMessage ?: "Invalid current password or session expired.")
                                            )
                                            return@post
                                        }
                                        val rotatedToken = res.newToken?.takeIf { it.isNotBlank() } ?: session.supabaseToken
                                        call.sessions.set(session.copy(supabaseToken = rotatedToken))
                                        if (localUser != null) {
                                            logDao.updateUser(
                                                localUser.copy(
                                                    mustChangePassword = false
                                                )
                                            )
                                        }
                                        call.respond(SuccessResponse(true))
                                        return@post
                                    }

                                    if (next.length < 6) {
                                        call.respond(HttpStatusCode.BadRequest, ErrorResponse("New password must be at least 6 characters"))
                                        return@post
                                    }
                                    if (localUser != null && PasswordUtils.checkPassword(current, localUser.passwordHash)) {
                                        val nextHash = PasswordUtils.hashPassword(next)
                                        logDao.updateUser(localUser.copy(passwordHash = nextHash, mustChangePassword = false))
                                        call.respond(SuccessResponse(true))
                                    } else {
                                        call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid current password"))
                                    }
                                }

                                get("/admin/users") {
                                    val session = call.resolvedSession()!!
                                    if (!isAdminSession(session)) {
                                        call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator privileges required."))
                                        return@get
                                    }
                                    val mode = getCurrentMode(session)
                                    val users = if (mode == DatabaseMode.SUPABASE && SupabaseManager.isConfigured(getSessionProvider(session))) {
                                        emptyList()
                                    } else {
                                        logDao.getAllUsers().first()
                                    }
                                    call.respond(
                                        AdminUsersListResponse(
                                            users = users.map { u ->
                                                UserSummaryResponse(
                                                    id = u.id,
                                                    username = u.username,
                                                    must_change_password = u.mustChangePassword,
                                                    created_at = formatIsoUtc(u.createdAt)
                                                )
                                            }
                                        )
                                    )
                                }

                                post("/admin/users") {
                                    val session = call.resolvedSession()!!
                                    if (!isAdminSession(session)) {
                                        call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator privileges required."))
                                        return@post
                                    }
                                    val mode = getCurrentMode(session)
                                    if (mode == DatabaseMode.SUPABASE) {
                                        call.respond(
                                            HttpStatusCode.Forbidden,
                                            ErrorResponse("User creation is not exposed by the CMS RPC API. Accounts must be created directly in Supabase.")
                                        )
                                        return@post
                                    }
                                    val req = call.receive<AdminCreateUserRequest>()
                                    val cleanUsername = req.username.trim()
                                    if (cleanUsername.isBlank() || req.password.length < 6) {
                                        call.respond(
                                            HttpStatusCode.BadRequest,
                                            ErrorResponse("Username and password (min 6 characters) are required.")
                                        )
                                        return@post
                                    }
                                    if (logDao.getUserByUsername(cleanUsername) != null) {
                                        call.respond(HttpStatusCode.BadRequest, ErrorResponse("Username \"$cleanUsername\" already exists."))
                                        return@post
                                    }
                                    val newUser = User(
                                        id = UUID.randomUUID().toString(),
                                        username = cleanUsername,
                                        passwordHash = PasswordUtils.hashPassword(req.password),
                                        mustChangePassword = req.must_change_password
                                    )
                                    logDao.insertUser(newUser)
                                    seedLocalDefaultsIfEmpty(newUser.id)
                                    call.respond(
                                        HttpStatusCode.Created,
                                        UserSummaryResponse(
                                            id = newUser.id,
                                            username = newUser.username,
                                            must_change_password = newUser.mustChangePassword,
                                            created_at = formatIsoUtc(newUser.createdAt)
                                        )
                                    )
                                }

                                post("/import") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val format = call.request.queryParameters["format"]?.trim()?.lowercase() ?: "json"
                                    val isMultipart = try {
                                        call.request.contentType().match(ContentType.MultiPart.FormData)
                                    } catch (_: Exception) {
                                        false
                                    }

                                    val contents = mutableListOf<String>()
                                    try {
                                        if (isMultipart) {
                                            var totalBytes = 0
                                            val multipart = call.receiveMultipart()
                                            multipart.forEachPart { part ->
                                                try {
                                                    if (part is PartData.FileItem) {
                                                        val remaining = ImportExportUtils.MAX_IMPORT_SIZE_BYTES - totalBytes
                                                        if (remaining <= 0) {
                                                            throw ImportPayloadTooLargeException(ImportExportUtils.MAX_IMPORT_SIZE_BYTES)
                                                        }
                                                        val text = part.streamProvider().use { input ->
                                                            ImportExportUtils.readUtf8WithLimit(input, remaining)
                                                        }
                                                        totalBytes += text.toByteArray(Charsets.UTF_8).size
                                                        contents.add(text)
                                                    }
                                                } finally {
                                                    part.dispose()
                                                }
                                            }
                                        } else {
                                            val rawBody = call.receiveStream().use { input ->
                                                ImportExportUtils.readUtf8WithLimit(input, ImportExportUtils.MAX_IMPORT_SIZE_BYTES)
                                            }
                                            if (rawBody.isNotBlank()) {
                                                contents.add(rawBody)
                                            }
                                        }
                                    } catch (_: ImportPayloadTooLargeException) {
                                        val limitMb = ImportExportUtils.MAX_IMPORT_SIZE_BYTES / (1024 * 1024)
                                        call.respond(
                                            HttpStatusCode.PayloadTooLarge,
                                            ErrorResponse("Import payload exceeds the $limitMb MB limit.")
                                        )
                                        return@post
                                    }

                                    if (contents.isEmpty()) {
                                        call.respond(HttpStatusCode.BadRequest, ErrorResponse("No import data provided"))
                                        return@post
                                    }

                                    var totalImported = 0
                                    var totalSkipped = 0
                                    var totalFailed = 0
                                    var parseError = false
                                    val usedCategories = linkedSetOf<String>()
                                    val usedTags = linkedSetOf<String>()
                                    val previewItems = mutableListOf<ImportPreviewItem>()
                                    val previewRecords = mutableListOf<ImportedPreviewRecord>()
                                    val errors = mutableListOf<String>()

                                    withSessionScope(session, mode) {
                                        for (content in contents) {
                                            try {
                                                val externalLogs = when (format) {
                                                    "json" -> ImportExportUtils.importFromJsonContent(content)
                                                    "csv" -> ImportExportUtils.importFromCsvContent(content)
                                                    else -> null
                                                }

                                                if (externalLogs == null) {
                                                    parseError = true
                                                    errors.add("Invalid ${format.uppercase()} import format")
                                                } else if (externalLogs.isNotEmpty()) {
                                                    val res = repository.importLogsForMode(
                                                        userId = session.userId,
                                                        entries = externalLogs,
                                                        mode = mode,
                                                        fallbackToGeneralCategory = false
                                                    )
                                                    totalImported += res.imported
                                                    totalSkipped += res.skipped
                                                    totalFailed += res.failed
                                                    usedCategories.addAll(res.categories)
                                                    usedTags.addAll(res.tags)
                                                    errors.addAll(res.errors)

                                                    for (p in res.preview) {
                                                        if (previewItems.size < 50) {
                                                            previewItems.add(
                                                                ImportPreviewItem(
                                                                    message = p.message,
                                                                    category_name = p.categoryName,
                                                                    tags = p.tags.map { ImportPreviewTag(it) }
                                                                )
                                                            )
                                                        }
                                                        if (previewRecords.size < 50) {
                                                            previewRecords.add(
                                                                ImportedPreviewRecord(
                                                                    message = p.message,
                                                                    category = p.categoryName,
                                                                    tags = p.tags,
                                                                    status = "imported"
                                                                )
                                                            )
                                                        }
                                                    }
                                                }
                                            } catch (_: ImportPayloadTooLargeException) {
                                                totalFailed++
                                                val limitMb = ImportExportUtils.MAX_IMPORT_SIZE_BYTES / (1024 * 1024)
                                                errors.add("Import payload exceeds the $limitMb MB limit.")
                                            } catch (e: Exception) {
                                                logDebugError("Web import failed", e)
                                                totalFailed++
                                                errors.add("Import error")
                                            }
                                        }
                                    }

                                    if (parseError && totalImported == 0 && totalSkipped == 0 && totalFailed == 0) {
                                        call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid ${format.uppercase()} import format"))
                                    } else {
                                        if (totalImported > 0) {
                                            emitWorkspaceEvent(session.userId, "import.completed")
                                        }
                                        call.respond(
                                            ImportResponse(
                                                imported = totalImported,
                                                skipped = totalSkipped,
                                                failed = totalFailed,
                                                total = totalImported + totalSkipped + totalFailed,
                                                categories = usedCategories.toList(),
                                                tags = usedTags.toList(),
                                                preview = previewItems,
                                                preview_records = previewRecords,
                                                errors = errors.take(20)
                                            )
                                        )
                                    }
                                }

                                // --- Categories ---
                                get("/categories") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    try {
                                        val cats = withSessionScope(session, mode) {
                                            if (mode == DatabaseMode.SUPABASE) {
                                                repository.ensureSupabaseWorkspaceReachable(session.userId)
                                            }
                                            val rawCats = repository.getAllCategoriesForMode(session.userId, mode).first()
                                            val counts = repository.getLogCountsByCategoryForMode(session.userId, mode).first()
                                                .associate { it.categoryId to it.count }
                                            rawCats.map { c ->
                                                CategoryApiResponse(
                                                    id = c.id,
                                                    user_id = c.userId,
                                                    name = c.name,
                                                    color = c.color,
                                                    created_at = formatIsoUtc(c.createdAt),
                                                    log_count = counts[c.id] ?: 0
                                                )
                                            }
                                        }
                                        call.respond(cats)
                                    } catch (e: Exception) {
                                        logDebugError("Web categories load failed", e)
                                        call.respond(
                                            HttpStatusCode.ServiceUnavailable,
                                            ErrorResponse("Cannot reach Supabase server.")
                                        )
                                    }
                                }

                                post("/categories") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    try {
                                        val req = call.receive<CategoryCreateRequest>()
                                        if (req.name.isBlank()) {
                                            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Name is required"))
                                            return@post
                                        }
                                        val cat = Category(
                                            userId = session.userId,
                                            name = req.name.trim(),
                                            color = req.color.ifBlank { "#3b82f6" }
                                        )
                                        val id = withSessionScope(session, mode) {
                                            repository.insertCategoryForMode(cat, mode)
                                        }
                                        emitWorkspaceEvent(session.userId, "category.created")
                                        val saved = cat.copy(id = id)
                                        call.respond(
                                            HttpStatusCode.Created,
                                            CategoryApiResponse(
                                                id = saved.id,
                                                user_id = saved.userId,
                                                name = saved.name,
                                                color = saved.color,
                                                created_at = formatIsoUtc(saved.createdAt),
                                                log_count = 0
                                            )
                                        )
                                    } catch (e: Exception) {
                                        respondMutationError(call, "Failed to create category", e)
                                    }
                                }

                                put("/categories/{id}") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val id = call.parameters["id"] ?: return@put call.respond(HttpStatusCode.BadRequest)
                                    try {
                                        val req = call.receive<CategoryCreateRequest>()
                                        if (req.name.isBlank()) {
                                            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Name is required"))
                                            return@put
                                        }
                                        withSessionScope(session, mode) {
                                            val existing = repository.getCategoryByIdForMode(id, mode, session.userId)
                                            if (existing != null && (mode == DatabaseMode.SUPABASE || existing.userId == session.userId)) {
                                                val updated = existing.copy(
                                                    name = req.name.trim(),
                                                    color = req.color.ifBlank { existing.color }
                                                )
                                                repository.updateCategoryForMode(updated, mode)
                                                val counts = repository.getLogCountsByCategoryForMode(session.userId, mode).first()
                                                    .associate { it.categoryId to it.count }
                                                emitWorkspaceEvent(session.userId, "category.updated")
                                                call.respond(
                                                    CategoryApiResponse(
                                                        id = updated.id,
                                                        user_id = updated.userId,
                                                        name = updated.name,
                                                        color = updated.color,
                                                        created_at = formatIsoUtc(updated.createdAt),
                                                        log_count = counts[updated.id] ?: 0
                                                    )
                                                )
                                            } else {
                                                call.respond(HttpStatusCode.NotFound, ErrorResponse("Category not found"))
                                            }
                                        }
                                    } catch (e: Exception) {
                                        respondMutationError(call, "Failed to update category", e)
                                    }
                                }

                                delete("/categories/{id}") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val id = call.parameters["id"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
                                    val cat = Category(id = id, userId = session.userId, name = "")
                                    try {
                                        withSessionScope(session, mode) {
                                            repository.deleteCategoryForMode(cat, mode)
                                        }
                                        emitWorkspaceEvent(session.userId, "category.deleted")
                                        call.respond(SuccessResponse(true))
                                    } catch (e: Exception) {
                                        respondMutationError(call, "Failed to delete category", e)
                                    }
                                }

                                // --- Tags ---
                                get("/tags") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    try {
                                        val tags = withSessionScope(session, mode) {
                                            if (mode == DatabaseMode.SUPABASE) {
                                                repository.ensureSupabaseWorkspaceReachable(session.userId)
                                            }
                                            val rawTags = repository.getAllTagsForMode(session.userId, mode).first()
                                            val counts = repository.getLogCountsByTagForMode(session.userId, mode).first()
                                                .associate { it.tagId to it.count }
                                            rawTags.map { t ->
                                                TagApiResponse(
                                                    id = t.id,
                                                    name = t.name,
                                                    color = t.color,
                                                    log_count = counts[t.id] ?: 0
                                                )
                                            }
                                        }
                                        call.respond(tags)
                                    } catch (e: Exception) {
                                        logDebugError("Web tags load failed", e)
                                        call.respond(
                                            HttpStatusCode.ServiceUnavailable,
                                            ErrorResponse("Cannot reach Supabase server.")
                                        )
                                    }
                                }

                                post("/tags") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    try {
                                        val req = call.receive<TagCreateRequest>()
                                        if (req.name.isBlank()) {
                                            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Tag name is required"))
                                            return@post
                                        }
                                        withSessionScope(session, mode) {
                                            val existingTags = repository.getAllTagsForMode(session.userId, mode).first()
                                            val duplicate = existingTags.find { it.name.equals(req.name.trim(), ignoreCase = true) }
                                            if (duplicate != null) {
                                                call.respond(HttpStatusCode.BadRequest, ErrorResponse("Tag already exists"))
                                                return@withSessionScope
                                            }
                                            val tag = Tag(
                                                userId = session.userId,
                                                name = req.name.trim(),
                                                color = req.color.ifBlank { "#64748b" }
                                            )
                                            val id = repository.insertTagForMode(tag, mode)
                                            emitWorkspaceEvent(session.userId, "tag.created")
                                            call.respond(
                                                HttpStatusCode.Created,
                                                TagApiResponse(id = id, name = tag.name, color = tag.color, log_count = 0)
                                            )
                                        }
                                    } catch (e: Exception) {
                                        respondMutationError(call, "Failed to create tag", e)
                                    }
                                }

                                put("/tags/{id}") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val id = call.parameters["id"] ?: return@put call.respond(HttpStatusCode.BadRequest)
                                    try {
                                        val req = call.receive<TagCreateRequest>()
                                        if (req.name.isBlank()) {
                                            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Tag name is required"))
                                            return@put
                                        }
                                        withSessionScope(session, mode) {
                                            val existing = repository.getAllTagsForMode(session.userId, mode).first()
                                                .find { it.id == id && (mode == DatabaseMode.SUPABASE || it.userId == session.userId) }
                                            if (existing != null) {
                                                val updated = existing.copy(
                                                    name = req.name.trim(),
                                                    color = req.color.ifBlank { existing.color }
                                                )
                                                repository.updateTagForMode(updated, mode)
                                                val counts = repository.getLogCountsByTagForMode(session.userId, mode).first()
                                                    .associate { it.tagId to it.count }
                                                emitWorkspaceEvent(session.userId, "tag.updated")
                                                call.respond(
                                                    TagApiResponse(
                                                        id = updated.id,
                                                        name = updated.name,
                                                        color = updated.color,
                                                        log_count = counts[updated.id] ?: 0
                                                    )
                                                )
                                            } else {
                                                call.respond(HttpStatusCode.NotFound, ErrorResponse("Tag not found"))
                                            }
                                        }
                                    } catch (e: Exception) {
                                        respondMutationError(call, "Failed to update tag", e)
                                    }
                                }

                                delete("/tags/{id}") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val id = call.parameters["id"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
                                    val tag = Tag(id = id, userId = session.userId, name = "")
                                    try {
                                        withSessionScope(session, mode) {
                                            repository.deleteTagForMode(tag, mode)
                                        }
                                        emitWorkspaceEvent(session.userId, "tag.deleted")
                                        call.respond(SuccessResponse(true))
                                    } catch (e: Exception) {
                                        respondMutationError(call, "Failed to delete tag", e)
                                    }
                                }

                                // --- Logs ---
                                get("/logs") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val q = call.request.queryParameters["q"] ?: ""
                                    val tagId = call.request.queryParameters["tag_id"] ?: ""
                                    val rawCatId = call.request.queryParameters["category_id"] ?: ""
                                    val catId = if (rawCatId.equals("uncategorized", ignoreCase = true)) {
                                        "__uncategorized__"
                                    } else {
                                        rawCatId
                                    }
                                    val pinned = call.request.queryParameters["pinned"] == "true"
                                    val hasFile = call.request.queryParameters["has_file"] == "true"
                                    var start = call.request.queryParameters["start"]?.toLongOrNull() ?: 0L
                                    var end = call.request.queryParameters["end"]?.toLongOrNull() ?: 0L
                                    val dateParam = call.request.queryParameters["date"]?.trim() ?: ""
                                    if (dateParam.isNotEmpty() && start == 0L && end == 0L) {
                                        try {
                                            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                                                timeZone = TimeZone.getDefault()
                                                isLenient = false
                                            }
                                            val parsed = sdf.parse(dateParam)
                                            if (parsed != null) {
                                                val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
                                                    time = parsed
                                                    set(Calendar.HOUR_OF_DAY, 0)
                                                    set(Calendar.MINUTE, 0)
                                                    set(Calendar.SECOND, 0)
                                                    set(Calendar.MILLISECOND, 0)
                                                }
                                                start = cal.timeInMillis
                                                cal.add(Calendar.DAY_OF_MONTH, 1)
                                                end = cal.timeInMillis - 1L
                                            }
                                        } catch (_: Exception) {
                                            // Ignore malformed date query parameter
                                        }
                                    }
                                    val page = call.request.queryParameters["page"]?.toIntOrNull()?.coerceAtLeast(1)
                                    val pageSize = call.request.queryParameters["page_size"]?.toIntOrNull()?.coerceIn(1, 500)
                                    val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 500) ?: 200
                                    val offset = call.request.queryParameters["offset"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0

                                    try {
                                        val allMatching = withSessionScope(session, mode) {
                                            if (mode == DatabaseMode.SUPABASE) {
                                                repository.ensureSupabaseWorkspaceReachable(session.userId)
                                            }
                                            repository.getFilteredLogsForMode(
                                                userId = session.userId,
                                                mode = mode,
                                                search = q,
                                                tagId = tagId,
                                                categoryId = catId,
                                                pinned = pinned,
                                                hasFile = hasFile,
                                                startDate = start,
                                                endDate = end
                                            ).first()
                                        }

                                        val sliced = if (page != null && pageSize != null) {
                                            allMatching.drop((page - 1) * pageSize).take(pageSize)
                                        } else {
                                            allMatching.drop(offset).take(limit)
                                        }
                                        val logList = sliced.map { it.toApiResponse() }
                                        call.respond(LogsListResponse(logs = logList, total = allMatching.size))
                                    } catch (e: Exception) {
                                        logDebugError("Web logs load failed", e)
                                        call.respond(
                                            HttpStatusCode.ServiceUnavailable,
                                            ErrorResponse("Cannot reach Supabase server.")
                                        )
                                    }
                                }

                                sse("/logs/stream") {
                                    val session = call.resolvedSession()!!
                                    logFlow.collect { log ->
                                        if (log.user_id == session.userId) {
                                            send(ServerSentEvent(data = Json.encodeToString(log)))
                                        }
                                    }
                                }

                                post("/logs") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    try {
                                        val req = call.receive<LogCreateRequest>()
                                        if (req.message.isBlank()) {
                                            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Message is required"))
                                            return@post
                                        }
                                        val now = System.currentTimeMillis()
                                        val log = LogEntry(
                                            id = UUID.randomUUID().toString(),
                                            userId = session.userId,
                                            message = req.message,
                                            categoryId = req.category_id?.takeIf { it.isNotBlank() },
                                            pinned = req.pinned,
                                            createdAt = now,
                                            updatedAt = now
                                        )
                                        val apiResponse = withSessionScope(session, mode) {
                                            val resolvedTagIds = resolveTagIds(session.userId, mode, req.tag_ids, req.tags)
                                            val id = repository.insertLogForMode(log, resolvedTagIds, mode)
                                            buildLogApiResponse(log.copy(id = id), session.userId, mode)
                                        }
                                        _logFlow.emit(apiResponse)
                                        emitWorkspaceEvent(session.userId, "log.created")
                                        call.respond(HttpStatusCode.Created, apiResponse)
                                    } catch (e: Exception) {
                                        respondMutationError(call, "Failed to create log", e)
                                    }
                                }

                                post("/logs/bulk") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val req = call.receive<BulkLogRequest>()
                                    val cleanIds = req.ids.map { it.trim() }.filter { it.isNotEmpty() }.toHashSet()
                                    if (cleanIds.isEmpty()) {
                                        call.respond(BulkLogResponse(affected = 0))
                                        return@post
                                    }

                                    try {
                                        val (affected, eventName) = withSessionScope(session, mode) {
                                            if (mode == DatabaseMode.SUPABASE) {
                                                repository.ensureSupabaseWorkspaceReachable(session.userId)
                                            }
                                            val allLogs = repository.getFilteredLogsForMode(session.userId, mode).first()
                                            val targets = allLogs.filter { cleanIds.contains(it.log.id) }
                                            if (targets.isEmpty()) {
                                                return@withSessionScope 0 to null
                                            }
                                            when (req.action.trim().lowercase()) {
                                                "pin" -> repository.bulkSetPinnedForMode(targets, true, mode) to "log.pinned"
                                                "unpin" -> repository.bulkSetPinnedForMode(targets, false, mode) to "log.pinned"
                                                "category" -> repository.bulkSetCategoryForMode(
                                                    targets,
                                                    req.category_id?.takeIf { it.isNotBlank() && !it.equals("uncategorized", ignoreCase = true) },
                                                    mode
                                                ) to "log.updated"
                                                "add_tag" -> {
                                                    val tagIds = resolveTagIds(
                                                        userId = session.userId,
                                                        mode = mode,
                                                        explicitIds = emptyList(),
                                                        tagNames = listOfNotNull(req.tag)
                                                    )
                                                    val tagId = tagIds.firstOrNull()
                                                    if (tagId != null) {
                                                        repository.bulkModifyTagForMode(targets, tagId, true, mode) to "log.updated"
                                                    } else {
                                                        0 to null
                                                    }
                                                }
                                                "delete" -> repository.bulkDeleteLogsForMode(targets, mode, filesDir) to "log.deleted"
                                                else -> 0 to null
                                            }
                                        }
                                        if (affected > 0 && eventName != null) {
                                            emitWorkspaceEvent(session.userId, eventName)
                                        }
                                        call.respond(BulkLogResponse(affected = affected))
                                    } catch (e: Exception) {
                                        logDebugError("Web bulk operation failed", e)
                                        call.respond(
                                            HttpStatusCode.InternalServerError,
                                            ErrorResponse("Bulk operation failed. Please try again.")
                                        )
                                    }
                                }

                                put("/logs/{id}") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val id = call.parameters["id"] ?: return@put call.respond(HttpStatusCode.BadRequest)
                                    try {
                                        val req = call.receive<LogCreateRequest>()
                                        if (req.message.isBlank()) {
                                            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Message is required"))
                                            return@put
                                        }
                                        withSessionScope(session, mode) {
                                            val existing = repository.getLogByIdForMode(id, session.userId, mode)
                                            if (existing != null && (mode == DatabaseMode.SUPABASE || existing.userId == session.userId)) {
                                                val resolvedTagIds = resolveTagIds(session.userId, mode, req.tag_ids, req.tags)
                                                val updated = existing.copy(
                                                    message = req.message,
                                                    categoryId = req.category_id?.takeIf { it.isNotBlank() },
                                                    pinned = req.pinned,
                                                    updatedAt = System.currentTimeMillis()
                                                )
                                                repository.updateLogForMode(updated, resolvedTagIds, mode)
                                                val apiResponse = buildLogApiResponse(updated, session.userId, mode)
                                                _logFlow.emit(apiResponse)
                                                emitWorkspaceEvent(session.userId, "log.updated")
                                                call.respond(apiResponse)
                                            } else {
                                                call.respond(HttpStatusCode.NotFound, ErrorResponse("Log not found"))
                                            }
                                        }
                                    } catch (e: Exception) {
                                        respondMutationError(call, "Failed to update log", e)
                                    }
                                }

                                post("/logs/{id}/pin") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val id = call.parameters["id"] ?: return@post call.respond(HttpStatusCode.BadRequest)
                                    try {
                                        withSessionScope(session, mode) {
                                            val existing = repository.getLogByIdForMode(id, session.userId, mode)
                                            if (existing != null && (mode == DatabaseMode.SUPABASE || existing.userId == session.userId)) {
                                                repository.togglePinForMode(id, session.userId, mode)
                                                val updated = repository.getLogByIdForMode(id, session.userId, mode) ?: existing.copy(pinned = !existing.pinned)
                                                val apiResponse = buildLogApiResponse(updated, session.userId, mode)
                                                emitWorkspaceEvent(session.userId, "log.pinned")
                                                call.respond(LogMutationResponse(success = true, log = apiResponse))
                                            } else {
                                                call.respond(HttpStatusCode.NotFound, ErrorResponse("Log not found"))
                                            }
                                        }
                                    } catch (e: Exception) {
                                        respondMutationError(call, "Failed to toggle pin", e)
                                    }
                                }

                                delete("/logs/{id}") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val id = call.parameters["id"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
                                    try {
                                        withSessionScope(session, mode) {
                                            repository.deleteLogByIdForMode(id, session.userId, mode, filesDir)
                                        }
                                        emitWorkspaceEvent(session.userId, "log.deleted")
                                        call.respond(SuccessResponse(true))
                                    } catch (e: Exception) {
                                        respondMutationError(call, "Failed to delete log", e)
                                    }
                                }

                                post("/logs/{id}/attachments") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    if (mode == DatabaseMode.SUPABASE) {
                                        call.respond(
                                            HttpStatusCode.BadRequest,
                                            ErrorResponse("Attachments are only supported in Local SQLite mode")
                                        )
                                        return@post
                                    }
                                    val logId = call.parameters["id"] ?: return@post call.respond(HttpStatusCode.BadRequest)
                                    val existing = repository.getLogByIdForMode(logId, session.userId, mode)
                                    if (existing == null || existing.userId != session.userId) {
                                        call.respond(HttpStatusCode.NotFound, ErrorResponse("Log not found"))
                                        return@post
                                    }
                                    val uploadedFiles = mutableListOf<SavedAttachment>()
                                    try {
                                        val multipart = call.receiveMultipart()
                                        multipart.forEachPart { part ->
                                            try {
                                                if (part is PartData.FileItem) {
                                                    val saved = part.streamProvider().use { input ->
                                                        FileUtils.saveStreamToInternal(filesDir, part.originalFileName, input)
                                                    }
                                                    uploadedFiles.add(saved)
                                                }
                                            } finally {
                                                part.dispose()
                                            }
                                        }
                                    } catch (_: AttachmentTooLargeException) {
                                        uploadedFiles.forEach { FileUtils.deleteInternalFile(filesDir, it.filePath) }
                                        val limitMb = FileUtils.MAX_ATTACHMENT_SIZE_BYTES / (1024L * 1024L)
                                        call.respond(
                                            HttpStatusCode.PayloadTooLarge,
                                            ErrorResponse("Attachment exceeds the $limitMb MB limit.")
                                        )
                                        return@post
                                    } catch (e: Exception) {
                                        logDebugError("Attachment upload failed", e)
                                        uploadedFiles.forEach { FileUtils.deleteInternalFile(filesDir, it.filePath) }
                                        call.respond(
                                            HttpStatusCode.InternalServerError,
                                            ErrorResponse("Failed to upload attachment.")
                                        )
                                        return@post
                                    }
                                    if (uploadedFiles.isEmpty()) {
                                        call.respond(HttpStatusCode.BadRequest, ErrorResponse("No attachment files provided"))
                                        return@post
                                    }
                                    val now = System.currentTimeMillis()
                                    val newAttachments = uploadedFiles.mapIndexed { idx, saved ->
                                        LogAttachment(
                                            id = UUID.randomUUID().toString(),
                                            logId = existing.id,
                                            userId = existing.userId,
                                            fileName = saved.fileName,
                                            filePath = saved.filePath,
                                            fileSize = saved.fileSize,
                                            createdAt = now + idx
                                        )
                                    }
                                    val updatedLog = repository.addAttachmentsForLogForMode(
                                        logId = existing.id,
                                        userId = session.userId,
                                        newAttachments = newAttachments,
                                        mode = mode
                                    ) ?: existing
                                    val apiResp = buildLogApiResponse(updatedLog, session.userId, mode)
                                    emitWorkspaceEvent(session.userId, "log.updated")
                                    call.respond(LogMutationResponse(success = true, log = apiResp))
                                }

                                delete("/logs/{id}/attachments/{attachmentId}") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val logId = call.parameters["id"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
                                    val attachmentId = call.parameters["attachmentId"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
                                    if (mode == DatabaseMode.SUPABASE) {
                                        call.respond(HttpStatusCode.BadRequest, ErrorResponse("Attachments are only supported in Local SQLite mode"))
                                        return@delete
                                    }
                                    val updatedLog = repository.deleteAttachmentByIdForMode(
                                        logId = logId,
                                        attachmentId = attachmentId,
                                        userId = session.userId,
                                        mode = mode,
                                        filesDir = filesDir
                                    )
                                    if (updatedLog != null) {
                                        val apiResp = buildLogApiResponse(updatedLog, session.userId, mode)
                                        emitWorkspaceEvent(session.userId, "log.updated")
                                        call.respond(LogMutationResponse(success = true, log = apiResp))
                                    } else {
                                        call.respond(HttpStatusCode.NotFound, ErrorResponse("Log not found"))
                                    }
                                }

                                delete("/logs/{id}/attachments") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val logId = call.parameters["id"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
                                    if (mode == DatabaseMode.SUPABASE) {
                                        call.respond(HttpStatusCode.BadRequest, ErrorResponse("Attachments are only supported in Local SQLite mode"))
                                        return@delete
                                    }
                                    val attachmentId = call.request.queryParameters["attachment_id"]?.trim()?.takeIf { it.isNotEmpty() }
                                    val updatedLog = if (attachmentId != null) {
                                        repository.deleteAttachmentByIdForMode(
                                            logId = logId,
                                            attachmentId = attachmentId,
                                            userId = session.userId,
                                            mode = mode,
                                            filesDir = filesDir
                                        )
                                    } else {
                                        repository.deleteAllAttachmentsForLogForMode(
                                            logId = logId,
                                            userId = session.userId,
                                            mode = mode,
                                            filesDir = filesDir
                                        )
                                    }
                                    if (updatedLog != null) {
                                        val apiResp = buildLogApiResponse(updatedLog, session.userId, mode)
                                        emitWorkspaceEvent(session.userId, "log.updated")
                                        call.respond(LogMutationResponse(success = true, log = apiResp))
                                    } else {
                                        call.respond(HttpStatusCode.NotFound, ErrorResponse("Log not found"))
                                    }
                                }

                                get("/export") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val format = call.request.queryParameters["format"] ?: "json"
                                    val q = call.request.queryParameters["q"] ?: ""
                                    val tagId = call.request.queryParameters["tag_id"] ?: ""
                                    val rawCatId = call.request.queryParameters["category_id"] ?: ""
                                    val catId = if (rawCatId.equals("uncategorized", ignoreCase = true)) {
                                        "__uncategorized__"
                                    } else {
                                        rawCatId
                                    }
                                    val pinned = call.request.queryParameters["pinned"] == "true"
                                    val logs = withSessionScope(session, mode) {
                                        repository.getFilteredLogsForMode(
                                            userId = session.userId,
                                            mode = mode,
                                            search = q,
                                            tagId = tagId,
                                            categoryId = catId,
                                            pinned = pinned
                                        ).first()
                                    }

                                    if (format == "csv") {
                                        val csv = StringBuilder("id,category,category_color,tags,tag_colors,pinned,message,attachment,attachment_size,created_at,updated_at\n")
                                        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                                            timeZone = TimeZone.getTimeZone("UTC")
                                        }
                                        logs.forEach {
                                            val idCell = ImportExportUtils.escapeCsvCell(it.log.id)
                                            val catCell = ImportExportUtils.escapeCsvCell(it.categoryName ?: "Uncategorized")
                                            val catColorCell = ImportExportUtils.escapeCsvCell(it.categoryColor ?: "")
                                            val tagCell = ImportExportUtils.escapeCsvCell(it.tags.joinToString("|") { t -> t.name })
                                            val tagColorsCell = ImportExportUtils.escapeCsvCell(
                                                ImportExportUtils.formatTagColorsForCsv(it.tags.map { t -> t.name to t.color })
                                            )
                                            val msgCell = ImportExportUtils.escapeCsvCell(it.log.message)
                                            val attCell = ImportExportUtils.escapeCsvCell(it.log.attachmentName ?: "")
                                            val created = sdf.format(Date(it.log.createdAt))
                                            val updated = sdf.format(Date(it.log.updatedAt))
                                            csv.append("$idCell,$catCell,$catColorCell,$tagCell,$tagColorsCell,${it.log.pinned.toString().uppercase()},$msgCell,$attCell,${it.log.attachmentSize ?: 0},$created,$updated\n")
                                        }
                                        call.response.header(
                                            HttpHeaders.ContentDisposition,
                                            ContentDisposition.Attachment
                                                .withParameter(ContentDisposition.Parameters.FileName, "export_${System.currentTimeMillis()}.csv")
                                                .toString()
                                        )
                                        call.respondText(csv.toString(), ContentType.Text.CSV)
                                    } else {
                                        val externalLogs = logs.map {
                                            with(ImportExportUtils) { it.toExternal() }
                                        }
                                        val usedCategories = logs
                                            .filter { !it.log.categoryId.isNullOrBlank() }
                                            .distinctBy { it.log.categoryId }
                                            .map {
                                                ExportCategoryItem(
                                                    id = it.log.categoryId!!,
                                                    name = it.categoryName ?: "Uncategorized",
                                                    color = it.categoryColor ?: "#3b82f6"
                                                )
                                            }
                                        val usedTags = logs
                                            .flatMap { it.tags }
                                            .distinctBy { it.id.ifBlank { it.name.lowercase() } }
                                            .map {
                                                ExportTagItem(
                                                    id = it.id,
                                                    name = it.name,
                                                    color = it.color.ifBlank { "#64748b" }
                                                )
                                            }
                                        val payload = ExportJsonPayload(
                                            exported_at = formatIsoUtc(System.currentTimeMillis()),
                                            categories = usedCategories,
                                            tags = usedTags,
                                            logs = externalLogs
                                        )
                                        call.response.header(
                                            HttpHeaders.ContentDisposition,
                                            ContentDisposition.Attachment
                                                .withParameter(ContentDisposition.Parameters.FileName, "export_${System.currentTimeMillis()}.json")
                                                .toString()
                                        )
                                        call.respondText(ImportExportUtils.gson.toJson(payload), ContentType.Application.Json)
                                    }
                                }

                                // --- API Tokens & Webhook ---
                                get("/tokens") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    try {
                                        val list = if (mode == DatabaseMode.SUPABASE && SupabaseManager.isConfigured(getSessionProvider(session))) {
                                            withSupabaseSession(session) {
                                                repository.supabaseLogService.listApiTokens().map {
                                                    ApiTokenResponse(
                                                        id = it.id,
                                                        name = it.name,
                                                        token_prefix = it.tokenPrefix,
                                                        created_at = it.createdAt,
                                                        last_used_at = it.lastUsedAt,
                                                        raw_token = it.rawToken
                                                    )
                                                }
                                            }
                                        } else {
                                            logApp.userManager.listLocalApiTokens(session.userId).map {
                                                ApiTokenResponse(
                                                    id = it.id,
                                                    name = it.name,
                                                    token_prefix = it.tokenPrefix,
                                                    created_at = it.createdAt,
                                                    last_used_at = it.lastUsedAt
                                                )
                                            }
                                        }
                                        call.respond(list)
                                    } catch (e: Exception) {
                                        logDebugError("Failed to load API tokens", e)
                                        call.respond(
                                            HttpStatusCode.InternalServerError,
                                            ErrorResponse("Failed to load API tokens")
                                        )
                                    }
                                }

                                post("/tokens") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val req = call.receive<ApiTokenCreateRequest>()
                                    val cleanName = req.name.trim()
                                    if (cleanName.isBlank()) {
                                        call.respond(HttpStatusCode.BadRequest, ErrorResponse("Token name is required"))
                                        return@post
                                    }
                                    try {
                                        val created = if (mode == DatabaseMode.SUPABASE && SupabaseManager.isConfigured(getSessionProvider(session))) {
                                            withSupabaseSession(session) {
                                                val dto = repository.supabaseLogService.createApiToken(cleanName)
                                                dto?.let {
                                                    ApiTokenResponse(
                                                        id = it.id,
                                                        name = it.name,
                                                        token_prefix = it.tokenPrefix,
                                                        created_at = it.createdAt,
                                                        last_used_at = it.lastUsedAt,
                                                        raw_token = it.rawToken
                                                    )
                                                }
                                            }
                                        } else {
                                            val (entry, raw) = logApp.userManager.createLocalApiToken(session.userId, cleanName)
                                            ApiTokenResponse(
                                                id = entry.id,
                                                name = entry.name,
                                                token_prefix = entry.tokenPrefix,
                                                created_at = entry.createdAt,
                                                last_used_at = entry.lastUsedAt,
                                                raw_token = raw
                                            )
                                        }
                                        if (created != null) {
                                            call.respond(HttpStatusCode.Created, created)
                                        } else {
                                            call.respond(HttpStatusCode.InternalServerError, ErrorResponse("Failed to create token"))
                                        }
                                    } catch (e: Exception) {
                                        logDebugError("Failed to create API token", e)
                                        call.respond(HttpStatusCode.InternalServerError, ErrorResponse("Failed to create token"))
                                    }
                                }

                                delete("/tokens/{id}") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    val id = call.parameters["id"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
                                    try {
                                        val ok = if (mode == DatabaseMode.SUPABASE && SupabaseManager.isConfigured(getSessionProvider(session))) {
                                            withSupabaseSession(session) {
                                                repository.supabaseLogService.deleteApiToken(id)
                                            }
                                        } else {
                                            logApp.userManager.deleteLocalApiToken(session.userId, id)
                                        }
                                        call.respond(SuccessResponse(ok))
                                    } catch (e: Exception) {
                                        logDebugError("Failed to delete API token", e)
                                        call.respond(HttpStatusCode.InternalServerError, ErrorResponse("Failed to delete token"))
                                    }
                                }

                                suspend fun handleWebhookOrIngest(call: ApplicationCall) {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    try {
                                        val req = call.receive<WebhookLogRequest>()
                                        if (req.message.isBlank()) {
                                            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Message is required"))
                                            return
                                        }
                                        val apiResponse = withSessionScope(session, mode) {
                                            var resolvedCatId = req.category_id?.takeIf { it.isNotBlank() }
                                            if (resolvedCatId == null && !req.category.isNullOrBlank()) {
                                                val cats = repository.getAllCategoriesForMode(session.userId, mode).first()
                                                val existingCat = cats.find { it.name.equals(req.category.trim(), ignoreCase = true) }
                                                resolvedCatId = existingCat?.id ?: repository.insertCategoryForMode(
                                                    Category(
                                                        userId = session.userId,
                                                        name = req.category.trim(),
                                                        color = "#3b82f6"
                                                    ),
                                                    mode
                                                )
                                            }

                                            val tagIds = req.tag_ids.toMutableSet()
                                            if (req.tags.isNotEmpty()) {
                                                val existingTags = repository.getAllTagsForMode(session.userId, mode).first().toMutableList()
                                                for (rawTag in req.tags) {
                                                    val clean = rawTag.trim().removePrefix("#").trim()
                                                    if (clean.isBlank()) continue
                                                    val found = existingTags.find { it.name.equals(clean, ignoreCase = true) }
                                                    if (found != null) {
                                                        tagIds.add(found.id)
                                                    } else {
                                                        val newTag = Tag(
                                                            userId = session.userId,
                                                            name = clean,
                                                            color = "#64748b"
                                                        )
                                                        val newId = repository.insertTagForMode(newTag, mode)
                                                        existingTags.add(newTag.copy(id = newId))
                                                        tagIds.add(newId)
                                                    }
                                                }
                                            }

                                            val now = System.currentTimeMillis()
                                            val log = LogEntry(
                                                id = UUID.randomUUID().toString(),
                                                userId = session.userId,
                                                message = req.message.trim(),
                                                categoryId = resolvedCatId,
                                                pinned = req.pinned,
                                                createdAt = now,
                                                updatedAt = now
                                            )
                                            val id = repository.insertLogForMode(log, tagIds.toList(), mode)
                                            buildLogApiResponse(log.copy(id = id), session.userId, mode)
                                        }
                                        _logFlow.emit(apiResponse)
                                        emitWorkspaceEvent(session.userId, "log.created")
                                        call.respond(HttpStatusCode.Created, apiResponse)
                                    } catch (e: Exception) {
                                        respondMutationError(call, "Failed to ingest log", e)
                                    }
                                }

                                post("/webhook") { handleWebhookOrIngest(call) }
                                post("/ingest") { handleWebhookOrIngest(call) }

                                post("/logout") {
                                    val session = call.sessions.get<WebSession>()
                                    if (session != null && session.supabaseToken.isNotBlank()) {
                                        withSupabaseSession(session) {
                                            repository.supabaseLogService.logout()
                                        }
                                    }
                                    call.sessions.clear<WebSession>()
                                    call.respond(SuccessResponse(true))
                                }

                                get("/stats") {
                                    val session = call.resolvedSession()!!
                                    val mode = getCurrentMode(session)
                                    try {
                                        val response = withSessionScope(session, mode) {
                                            if (mode == DatabaseMode.SUPABASE) {
                                                repository.ensureSupabaseWorkspaceReachable(session.userId)
                                            }
                                            val total = repository.getTotalLogCountForMode(session.userId, mode).first()
                                            val tags = repository.getLogCountsByTagForMode(session.userId, mode).first()
                                            val cats = repository.getLogCountsByCategoryForMode(session.userId, mode).first()
                                            val days = repository.getLogCountsByDayForMode(session.userId, mode).first()
                                            val allTagsCount = repository.getAllTagsForMode(session.userId, mode).first().size
                                            val allCatsCount = repository.getAllCategoriesForMode(session.userId, mode).first().size
                                            val pinnedCount = repository.getFilteredLogsForMode(
                                                userId = session.userId,
                                                mode = mode,
                                                pinned = true
                                            ).first().size
                                            StatsApiResponse(
                                                total_logs = total,
                                                total_categories = allCatsCount,
                                                total_tags = allTagsCount,
                                                active_days = days.size,
                                                pinned_logs = pinnedCount,
                                                active_tags = tags.count { it.count > 0 },
                                                by_tag = tags.map { TagCountApiResponse(it.tagId, it.tagName, it.tagColor, it.count) },
                                                by_category = cats.map { CategoryCountApiResponse(it.categoryId, it.categoryName, it.categoryColor, it.count) },
                                                by_day = days.map { DayCountApiResponse(it.day, it.count) }
                                            )
                                        }
                                        call.respond(response)
                                    } catch (e: Exception) {
                                        logDebugError("Web stats load failed", e)
                                        call.respond(
                                            HttpStatusCode.ServiceUnavailable,
                                            ErrorResponse("Cannot reach Supabase server.")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                    server?.start(wait = false)
                    isRunning = true
                    _isRunningFlow.value = true
                    activePort = resolvedPort
                    _activePortFlow.value = resolvedPort
                    activeHost = bindHost
                    _activeHostFlow.value = bindHost
                    val displayHost = getDisplayHost(bindHost)
                    updateNotification("Server running at http://$displayHost:$resolvedPort")
                    LogServerTileService.requestTileUpdate(applicationContext)
                } catch (e: Exception) {
                    isRunning = false
                    _isRunningFlow.value = false
                    server = null
                    _serverErrorFlow.value = "Failed to start server on port $resolvedPort: ${e.message ?: "Port unavailable"}"
                    try {
                        if (wifiLock?.isHeld == true) wifiLock?.release()
                    } catch (_: Exception) {
                    }
                    updateNotification("Server error (port $resolvedPort): ${e.message}")
                    LogServerTileService.requestTileUpdate(applicationContext)
                }
            }
        }
    }

    private fun createNotification(text: String): Notification {
        val stopIntent = Intent(this, LogServerService::class.java).apply { action = ACTION_STOP }
        val stopPendingIntent = PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE)
        val mainIntent = Intent(this, MainActivity::class.java)
        val mainPendingIntent = PendingIntent.getActivity(this, 0, mainIntent, PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Logbook Server")
            .setContentText(text)
            .setSmallIcon(com.example.myapplication.R.drawable.ic_notification_logbook)
            .setOngoing(true)
            .setContentIntent(mainPendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPendingIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        val notification = createNotification(text)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Log Server Status", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        isRunning = false
        _isRunningFlow.value = false
        LogServerTileService.requestTileUpdate(applicationContext)
        try {
            server?.stop(500, 1000)
        } catch (_: Exception) {
        }
        server = null
        try {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (_: Exception) {
        }
        serviceJob.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
