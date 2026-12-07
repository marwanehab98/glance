package com.liveglance.app.engine.device

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.liveglance.app.R
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.liveupdate.SystemStatusHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Standalone monitor for #24 Flashlight & #21 Bluetooth battery broadcasts
 * when NotificationListenerService is NOT granted (ensures AAPM independence).
 * When NotificationListenerService IS active, the listener itself hosts these
 * callbacks so no separate foreground service notification is required.
 */
class DeviceMonitorService : Service() {

    override fun onCreate() {
        super.onCreate()
        FlashlightController.register(this)
        BluetoothMonitor.registerBatteryReceiver(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureMonitorChannel()
        val notif = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_glance)
            .setContentTitle("Glance device monitor")
            .setContentText("Watching flashlight & Bluetooth battery events")
            .setOngoing(true)
            .build()

        runCatching {
            startForeground(
                NOTIFICATION_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        }.onFailure {
            stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (!SystemStatusHelper.isNotificationListenerEnabled(this)) {
            FlashlightController.unregister(this)
            BluetoothMonitor.unregisterBatteryReceiver(this)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureMonitorChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Device Monitor Service",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            setShowBadge(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(ch)
    }

    companion object {
        private const val CHANNEL_ID = "liveglance_device_monitor"
        private const val NOTIFICATION_ID = 1990
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun syncState(context: Context) {
            val appContext = context.applicationContext
            scope.launch {
                val settings = PreferencesStore(appContext).currentSettings()
                val needsDeviceWatch = settings.isEnabled(FeatureModule.FLASHLIGHT) ||
                    settings.isEnabled(FeatureModule.CONNECTED_DEVICES)
                val listenerActive = SystemStatusHelper.isNotificationListenerEnabled(appContext)

                if (needsDeviceWatch) {
                    // Always register in-process callbacks while app process is alive
                    FlashlightController.register(appContext)
                    BluetoothMonitor.registerBatteryReceiver(appContext)
                }

                // Only run standalone FGS if listener isn't active AND Bluetooth permission allows connectedDevice FGS
                val canStartFgs = needsDeviceWatch &&
                    !listenerActive &&
                    SystemStatusHelper.checkReadiness(appContext).bluetoothConnectGranted

                val intent = Intent(appContext, DeviceMonitorService::class.java)
                if (canStartFgs) {
                    runCatching { appContext.startForegroundService(intent) }
                } else {
                    runCatching { appContext.stopService(intent) }
                }
            }
        }
    }
}
