package com.meow.straynet.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.meow.straynet.MainActivity
import com.meow.straynet.R
import com.meow.straynet.StrayNetApplication
import com.meow.straynet.data.repository.NotificationMode
import com.meow.straynet.mesh.IncomingAlertEvent
import com.meow.straynet.mesh.IncomingAlertKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * The always-on "Tarcza StrayNet" (spec section 7.1): keeps the mesh controller alive, and
 * shows live counters (nearby nodes, relayed packets, blocked fake packets) in a persistent
 * low-priority notification.
 */
class ShieldForegroundService : Service() {

    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(serviceJob)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as StrayNetApplication
        app.meshController.start()

        startForeground(NOTIFICATION_ID, buildNotification(app, nearby = 0, relayed = 0, blocked = 0))

        app.meshController.stats.onEach { stats ->
            val notification = buildNotification(app, stats.nearbyNodeCount, stats.relayedPacketCount, stats.blockedFakePacketCount)
            getSystemService(NotificationManager_::class.java).notify(NOTIFICATION_ID, notification)
        }.launchIn(serviceScope)

        app.meshController.incomingAlerts.onEach { event -> handleIncomingAlert(app, event) }.launchIn(serviceScope)
    }

    /** Applies the user's NotificationMode (spec section 7.1) before posting a critical-channel notification. */
    private suspend fun handleIncomingAlert(app: StrayNetApplication, event: IncomingAlertEvent) {
        val mode = app.settingsRepository.notificationMode.first()
        // BUGFIX (spec 7.1: "CRIT_SOS przebija wyciszenie" — a critical SOS breaks through
        // muting): SILENT used to block literally everything including a family member's SOS or
        // a verified official alert, which defeats the entire point of that safety guarantee.
        val shouldNotify = when (mode) {
            NotificationMode.ALL -> true
            NotificationMode.FAMILY_AND_OFFICIAL -> event.kind != IncomingAlertKind.POINT_OR_HAZARD
            NotificationMode.SILENT -> event.kind == IncomingAlertKind.FAMILY_CRITICAL || event.kind == IncomingAlertKind.OFFICIAL
        }
        if (!shouldNotify) return

        val notification = NotificationCompat.Builder(this, StrayNetApplication.CRITICAL_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(event.title)
            .setContentText(event.body)
            .setPriority(if (event.kind == IncomingAlertKind.FAMILY_CRITICAL || event.kind == IncomingAlertKind.OFFICIAL) {
                NotificationCompat.PRIORITY_HIGH
            } else {
                NotificationCompat.PRIORITY_DEFAULT
            })
            .setAutoCancel(true)
            .setContentIntent(
                android.app.PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java),
                    android.app.PendingIntent.FLAG_IMMUTABLE,
                )
            )
            .build()
        getSystemService(NotificationManager_::class.java).notify(nextAlertNotificationId(), notification)
    }

    private fun nextAlertNotificationId(): Int = ALERT_NOTIFICATION_ID_BASE + (alertNotificationCounter.getAndIncrement() % 100)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        // BUGFIX ("nie da się wyłączyć działania aplikacji w tle"): cancelling serviceScope alone
        // used to leave MeshController's BLE scan/advertise loops running forever in the
        // Application-wide scope — this is what actually stops the mesh engine too.
        (application as StrayNetApplication).meshController.stop()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(app: StrayNetApplication, nearby: Int, relayed: Int, blocked: Int) =
        NotificationCompat.Builder(this, StrayNetApplication.SHIELD_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Tarcza StrayNet: Aktywna")
            .setContentText("Węzły: $nearby · Przekazane: $relayed · Zablokowane: $blocked")
            .setOngoing(true)
            .setContentIntent(
                android.app.PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java),
                    android.app.PendingIntent.FLAG_IMMUTABLE,
                )
            )
            .build()

    private val alertNotificationCounter = java.util.concurrent.atomic.AtomicInteger(0)

    companion object {
        private const val NOTIFICATION_ID = 1001
        private const val ALERT_NOTIFICATION_ID_BASE = 2000

        fun start(context: Context) {
            val intent = Intent(context, ShieldForegroundService::class.java)
            context.startForegroundService(intent)
        }

        /** The actual "turn the Shield off" action (spec section 7.1's missing counterpart to
         * [start]) — stops the foreground service, which in turn calls [MeshController.stop] from
         * [onDestroy]. */
        fun stop(context: Context) {
            context.stopService(Intent(context, ShieldForegroundService::class.java))
        }
    }
}

private typealias NotificationManager_ = android.app.NotificationManager
