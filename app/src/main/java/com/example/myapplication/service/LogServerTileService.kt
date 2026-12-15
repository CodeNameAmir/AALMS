package com.example.myapplication.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.example.myapplication.MainActivity
import com.example.myapplication.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class LogServerTileService : TileService() {

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listeningJob: Job? = null
    private var isStartingTransition: Boolean = false

    companion object {
        const val EXTRA_START_SERVER_FROM_TILE = "com.example.myapplication.EXTRA_START_SERVER_FROM_TILE"

        fun requestTileUpdate(context: Context) {
            try {
                val appContext = context.applicationContext
                requestListeningState(
                    appContext,
                    ComponentName(appContext, LogServerTileService::class.java)
                )
            } catch (_: Exception) {
                // Tile may not be added or system UI may be unavailable
            }
        }
    }

    override fun onTileAdded() {
        super.onTileAdded()
        updateTile(
            isRunning = LogServerService.isRunning,
            activePort = LogServerService.activePort,
            errorMessage = LogServerService.serverErrorFlow.value
        )
        requestTileUpdate(this)
    }

    override fun onStartListening() {
        super.onStartListening()
        listeningJob?.cancel()
        listeningJob = tileScope.launch {
            combine(
                LogServerService.isRunningFlow,
                LogServerService.activePortFlow,
                LogServerService.serverErrorFlow
            ) { running, port, error ->
                Triple(running, port, error)
            }.collect { (running, port, error) ->
                if (running || !error.isNullOrBlank()) {
                    isStartingTransition = false
                }
                updateTile(
                    isRunning = running,
                    activePort = port,
                    errorMessage = error,
                    isStarting = isStartingTransition && !running
                )
            }
        }
    }

    override fun onStopListening() {
        listeningJob?.cancel()
        listeningJob = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked && isSecure && !LogServerService.isRunning) {
            unlockAndRun {
                toggleServer()
            }
        } else {
            toggleServer()
        }
    }

    private fun toggleServer() {
        if (LogServerService.isRunning) {
            isStartingTransition = false
            updateTile(
                isRunning = false,
                activePort = LogServerService.activePort,
                errorMessage = null,
                isStarting = false
            )
            stopService(Intent(this, LogServerService::class.java))
            requestTileUpdate(this)
            return
        }

        LogServerService.clearServerError()
        isStartingTransition = true
        updateTile(
            isRunning = false,
            activePort = LogServerService.activePort,
            errorMessage = null,
            isStarting = true
        )

        val startIntent = Intent(this, LogServerService::class.java).apply {
            action = LogServerService.ACTION_START
        }

        try {
            ContextCompat.startForegroundService(this, startIntent)
        } catch (e: Exception) {
            isStartingTransition = false
            val fgsBlocked = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException) || e is IllegalStateException || e is SecurityException
            updateTile(
                isRunning = false,
                activePort = LogServerService.activePort,
                errorMessage = if (fgsBlocked) "Open app to start" else e.message,
                isStarting = false
            )
            if (fgsBlocked) {
                launchActivityToStartServer()
            }
        }
    }

    private fun launchActivityToStartServer() {
        val activityIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_START_SERVER_FROM_TILE, true)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    102,
                    activityIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(activityIntent)
            }
        } catch (_: Exception) {
            // Ignore if collapsing/launching activity fails
        }
    }

    private fun updateTile(
        isRunning: Boolean,
        activePort: Int,
        errorMessage: String?,
        isStarting: Boolean = false
    ) {
        val tile = qsTile ?: return
        tile.icon = Icon.createWithResource(this, R.drawable.ic_notification_logbook)
        tile.label = getString(R.string.qs_tile_server_label)
        tile.state = if (isRunning || isStarting) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                isStarting -> getString(R.string.qs_tile_subtitle_starting)
                isRunning -> {
                    val ip = LogServerService.getLocalIpAddress()
                    if (!ip.isNullOrBlank()) "$ip:$activePort" else "Port $activePort"
                }
                !errorMessage.isNullOrBlank() -> getString(R.string.qs_tile_subtitle_error)
                else -> getString(R.string.qs_tile_subtitle_stopped)
            }
        }

        tile.contentDescription = when {
            isStarting -> "${getString(R.string.qs_tile_server_label)}, ${getString(R.string.qs_tile_subtitle_starting)}"
            isRunning -> "${getString(R.string.qs_tile_server_label)}, running on port $activePort"
            else -> "${getString(R.string.qs_tile_server_label)}, ${getString(R.string.qs_tile_subtitle_stopped)}"
        }

        tile.updateTile()
    }

    override fun onDestroy() {
        listeningJob?.cancel()
        tileScope.cancel()
        super.onDestroy()
    }
}
