package com.liveglance.app.engine.device

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.liveglance.app.LiveGlanceApp
import com.liveglance.app.R
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.liveupdate.SystemStatusHelper
import com.liveglance.app.core.util.GlanceLog
import com.liveglance.app.core.util.logOnFailure
import kotlinx.coroutines.CoroutineExceptionHandler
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
            GlanceLog.w(TAG, "startForeground failed; stopping DeviceMonitorService", it)
            stopSelf()
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        GlanceLog.w(TAG, "DeviceMonitorService FGS timeout reached (type=$fgsType); stopping cleanly")
        stopSelf(startId)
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
        private const val TAG = "DeviceMonitorService"
        private const val CHANNEL_ID = "liveglance_device_monitor"
        private const val NOTIFICATION_ID = 1990
        private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
            GlanceLog.e(TAG, "Uncaught DeviceMonitorService coroutine exception", throwable)
        }
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

        fun syncState(context: Context, allowForegroundStart: Boolean = false) {
            val appContext = context.applicationContext
            scope.launch {
                val settings = LiveGlanceApp.container(appContext).preferencesStore.currentSettings()
                val needsDeviceWatch = settings.isEnabled(FeatureModule.FLASHLIGHT) ||
                    settings.isEnabled(FeatureModule.CONNECTED_DEVICES)
                val listenerActive = SystemStatusHelper.isNotificationListenerEnabled(appContext)

                if (needsDeviceWatch) {
                    // Always register in-process callbacks while app process is alive
                    FlashlightController.register(appContext)
                    BluetoothMonitor.registerBatteryReceiver(appContext)
                } else if (!listenerActive) {
                    FlashlightController.unregister(appContext)
                    BluetoothMonitor.unregisterBatteryReceiver(appContext)
                }

                // Only start standalone connectedDevice FGS from foreground user interaction
                val canStartFgs = needsDeviceWatch &&
                    !listenerActive &&
                    allowForegroundStart &&
                    SystemStatusHelper.checkReadiness(appContext).bluetoothConnectGranted

                val intent = Intent(appContext, DeviceMonitorService::class.java)
                if (canStartFgs) {
                    runCatching { appContext.startForegroundService(intent) }
                        .logOnFailure(TAG, "Could not start DeviceMonitorService FGS")
                } else if (!needsDeviceWatch || listenerActive) {
                    runCatching { appContext.stopService(intent) }
                        .logOnFailure(TAG, "Could not stop DeviceMonitorService")
                }
            }
        }
    }
}
