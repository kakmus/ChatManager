package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.BalasAiApplication
import com.example.MainActivity
import com.example.R
import com.example.model.ReplyMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Optional resilience helper that keeps the auto-reply delay queue accurate when
 * the screen is off. Strictly decoupled from NotificationListenerService: if the
 * OS defers or denies foreground-service startup in background (Android 12–16+),
 * it logs a diagnostic event and NEVER crashes the shared process or drops events.
 */
class AutoReplyForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "BalasAI::ReplyQueueWakeLock"
        )?.apply {
            setReferenceCounted(false)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as? BalasAiApplication)?.container

        if (intent?.action == ACTION_DISABLE_AUTO_REPLY) {
            container?.diagnosticsTracker?.record(
                DiagnosticStage.FGS,
                "Dimatikan dari tombol notifikasi FGS"
            )
            container?.preferencesRepository?.setEnabled(false)
            container?.replyQueueScheduler?.cancelAll()
            stopSelfSafely()
            return START_NOT_STICKY
        }

        if (container != null && !container.preferencesRepository.settings.value.isEnabled) {
            stopSelfSafely()
            return START_NOT_STICKY
        }

        val initialMode = container?.preferencesRepository?.settings?.value?.replyMode ?: ReplyMode.OTOMATIS
        val started = startForegroundCompat(
            buildNotification(queueSize = 0, nextRemainingSec = null, replyMode = initialMode)
        )
        if (!started) {
            container?.diagnosticsTracker?.record(
                DiagnosticStage.FGS,
                "OS membatasi startForeground; listener notifikasi tetap aktif"
            )
            _isRunning.value = false
            stopSelf()
            return START_NOT_STICKY
        }

        _isRunning.value = true
        container?.diagnosticsTracker?.record(
            DiagnosticStage.FGS,
            "Foreground Service aktif (specialUse)"
        )
        observeQueue()
        return START_STICKY
    }

    private fun observeQueue() {
        if (monitorJob != null) return
        val container = (application as? BalasAiApplication)?.container ?: return

        monitorJob = serviceScope.launch {
            val modeFlow = container.preferencesRepository.settings
                .map { it.replyMode to it.activeModeDisplayLabel }
                .distinctUntilChanged()
            combine(container.replyQueueScheduler.activeQueue, modeFlow) { queue, (mode, modeLabel) ->
                Triple(queue, mode, modeLabel)
            }.collectLatest { (queue, mode, modeLabel) ->
                if (mode == ReplyMode.MANUAL || queue.isEmpty()) {
                    releaseWakeLock()
                    updateNotification(queueSize = 0, nextRemainingSec = null, replyMode = mode, modeLabel = modeLabel)
                } else {
                    acquireBoundedWakeLock()
                    while (true) {
                        val now = System.currentTimeMillis()
                        val soonest = queue.minByOrNull { it.scheduledAtMs }
                        val remain = soonest?.remainingSeconds(now)
                        updateNotification(queueSize = queue.size, nextRemainingSec = remain, replyMode = mode, modeLabel = modeLabel)
                        if (remain == null || remain <= 0) break
                        delay(1000L)
                    }
                }
            }
        }
    }

    private fun startForegroundCompat(notification: Notification): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            // Covers ForegroundServiceStartNotAllowedException on API 31+
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun updateNotification(
        queueSize: Int,
        nextRemainingSec: Int?,
        replyMode: ReplyMode,
        modeLabel: String = replyMode.label
    ) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            manager.notify(NOTIFICATION_ID, buildNotification(queueSize, nextRemainingSec, replyMode, modeLabel))
        }
    }

    private fun buildNotification(
        queueSize: Int,
        nextRemainingSec: Int?,
        replyMode: ReplyMode,
        modeLabel: String = replyMode.label
    ): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disableIntent = Intent(this, AutoReplyForegroundService::class.java).apply {
            action = ACTION_DISABLE_AUTO_REPLY
        }
        val disablePendingIntent = PendingIntent.getService(
            this,
            1,
            disableIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val isManual = replyMode == ReplyMode.MANUAL
        val title = if (isManual) "BalasAI · MODE MANUAL" else "BalasAI · $modeLabel"
        val contentText = when {
            isManual -> "Bot tidak membalas otomatis · pesan masuk ke Chat Penting"
            queueSize > 0 && nextRemainingSec != null ->
                "Menunggu $nextRemainingSec dtk · $queueSize balasan dalam antrean"
            else -> "Memantau pesan masuk WhatsApp di latar belakang"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_balasai)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "Nonaktifkan", disablePendingIntent)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Layanan Auto-Responder BalasAI",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Menjaga antrean dan delay balasan otomatis tetap stabil di latar belakang."
                setShowBadge(false)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            runCatching { manager?.createNotificationChannel(channel) }
        }
    }

    private fun acquireBoundedWakeLock() {
        runCatching {
            val wl = wakeLock ?: return
            if (!wl.isHeld) {
                wl.acquire(MAX_WAKE_LOCK_MS)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            val wl = wakeLock ?: return
            if (wl.isHeld) {
                wl.release()
            }
        }
    }

    private fun stopSelfSafely() {
        releaseWakeLock()
        _isRunning.value = false
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        releaseWakeLock()
        monitorJob?.cancel()
        monitorJob = null
        serviceScope.cancel()
        _isRunning.value = false
        (application as? BalasAiApplication)?.container?.diagnosticsTracker?.record(
            DiagnosticStage.FGS,
            "Foreground Service berhenti (listener tetap independen)"
        )
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "balasai_foreground_channel"
        const val NOTIFICATION_ID = 4102
        const val ACTION_START = "com.example.action.START_FGS"
        const val ACTION_DISABLE_AUTO_REPLY = "com.example.action.DISABLE_AUTO_REPLY"
        private const val MAX_WAKE_LOCK_MS = 6 * 60_000L

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun startSafely(
            context: Context,
            diagnostics: ListenerDiagnosticsTracker? = null
        ): Boolean {
            if (_isRunning.value) return true
            val intent = Intent(context, AutoReplyForegroundService::class.java).apply {
                action = ACTION_START
            }
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Exception) {
                diagnostics?.record(
                    DiagnosticStage.FGS,
                    "Ditunda OS (${e.javaClass.simpleName}); listener tetap berjalan"
                )
                false
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, AutoReplyForegroundService::class.java))
            }
            _isRunning.value = false
        }
    }
}
