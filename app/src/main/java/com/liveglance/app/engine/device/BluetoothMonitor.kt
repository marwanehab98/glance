package com.liveglance.app.engine.device

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

object BluetoothMonitor {
    private const val ACTION_BATTERY_LEVEL_CHANGED =
        "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
    private const val EXTRA_BATTERY_LEVEL =
        "android.bluetooth.device.extra.BATTERY_LEVEL"
    private const val LOW_BATTERY_THRESHOLD = 20
    private const val CONNECT_POPUP_DURATION_MS = 45_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectionGeneration = AtomicLong(0L)
    @Volatile private var batteryReceiver: BroadcastReceiver? = null
    @Volatile private var pendingConnectJob: Job? = null
    @Volatile private var autoDismissJob: Job? = null

    fun registerBatteryReceiver(context: Context) {
        if (batteryReceiver != null) return
        val appContext = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action != ACTION_BATTERY_LEVEL_CHANGED) return
                val device = intent.getParcelableExtra(
                    BluetoothDevice.EXTRA_DEVICE,
                    BluetoothDevice::class.java
                ) ?: return
                val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                if (level in 0..100) {
                    handleBatteryUpdate(ctx, device, level, justConnected = false)
                }
            }
        }
        batteryReceiver = receiver
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            IntentFilter(ACTION_BATTERY_LEVEL_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    fun unregisterBatteryReceiver(context: Context) {
        val r = batteryReceiver ?: return
        batteryReceiver = null
        runCatching { context.applicationContext.unregisterReceiver(r) }
    }

    @SuppressLint("MissingPermission")
    fun handleConnectionEvent(context: Context, device: BluetoothDevice, connected: Boolean) {
        val appContext = context.applicationContext
        if (ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) return

        val deviceName = device.name?.takeIf { it.isNotBlank() } ?: "Bluetooth device"
        if (!connected) {
            connectionGeneration.incrementAndGet()
            pendingConnectJob?.cancel()
            autoDismissJob?.cancel()
            LiveUpdatePublisher(appContext).cancelModule(FeatureModule.CONNECTED_DEVICES)
            return
        }

        val battery = readBatteryViaReflectionSafe(device)
        handleBatteryUpdate(appContext, device, battery, justConnected = true, overrideName = deviceName)
    }

    @SuppressLint("MissingPermission")
    fun handleBatteryUpdate(
        context: Context,
        device: BluetoothDevice,
        batteryPercent: Int?,
        justConnected: Boolean,
        overrideName: String? = null
    ) {
        val appContext = context.applicationContext
        val expectedGen = connectionGeneration.incrementAndGet()
        pendingConnectJob?.cancel()
        pendingConnectJob = scope.launch {
            val settings = PreferencesStore(appContext).fastCurrentSettings()
            if (!settings.isEnabled(FeatureModule.CONNECTED_DEVICES)) return@launch
            if (connectionGeneration.get() != expectedGen) return@launch

            val name = overrideName ?: if (ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                device.name?.takeIf { it.isNotBlank() } ?: "Bluetooth device"
            } else {
                "Bluetooth device"
            }

            val isLow = batteryPercent != null && batteryPercent in 1..LOW_BATTERY_THRESHOLD
            if (!justConnected && !isLow) return@launch
            if (connectionGeneration.get() != expectedGen) return@launch

            val posted = publishDeviceCard(
                context = appContext,
                deviceName = name,
                batteryPercent = batteryPercent,
                subMetrics = emptyList(),
                isLowBattery = isLow,
                autoDismissAfterMs = if (isLow) null else CONNECT_POPUP_DURATION_MS
            )
            if (posted && connectionGeneration.get() != expectedGen) {
                LiveUpdatePublisher(appContext).cancelModule(FeatureModule.CONNECTED_DEVICES)
            }
        }
    }

    suspend fun publishCompanionBatteryDetails(
        context: Context,
        deviceName: String,
        leftPct: Int?,
        rightPct: Int?,
        casePct: Int?,
        contentIntent: PendingIntent? = null
    ): Boolean {
        val minBud = listOfNotNull(leftPct, rightPct).minOrNull()
        val isLow = minBud != null && minBud <= LOW_BATTERY_THRESHOLD
        val metrics = buildList {
            leftPct?.let { add(LiveMetricItem("Left", LiveMetricValue.IntVal(it, "%"))) }
            rightPct?.let { add(LiveMetricItem("Right", LiveMetricValue.IntVal(it, "%"))) }
            casePct?.let { add(LiveMetricItem("Case", LiveMetricValue.IntVal(it, "%"))) }
        }
        return publishDeviceCard(
            context = context,
            deviceName = deviceName,
            batteryPercent = minBud ?: casePct,
            subMetrics = metrics,
            isLowBattery = isLow,
            autoDismissAfterMs = if (isLow) null else CONNECT_POPUP_DURATION_MS,
            customContentIntent = contentIntent
        )
    }

    private suspend fun publishDeviceCard(
        context: Context,
        deviceName: String,
        batteryPercent: Int?,
        subMetrics: List<LiveMetricItem>,
        isLowBattery: Boolean,
        autoDismissAfterMs: Long?,
        customContentIntent: PendingIntent? = null
    ): Boolean {
        val btSettingsPi = customContentIntent ?: PendingIntent.getActivity(
            context,
            2101,
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val chip = when {
            batteryPercent != null -> "$batteryPercent%"
            else -> "BT"
        }

        val title = if (isLowBattery) "$deviceName · Low battery" else "$deviceName connected"
        val template = when {
            subMetrics.isNotEmpty() -> LiveUpdateTemplate.Metric(metrics = subMetrics.take(3), criticalIndex = 0)
            batteryPercent != null -> LiveUpdateTemplate.Metric(
                metrics = listOf(
                    LiveMetricItem("Battery", LiveMetricValue.IntVal(batteryPercent, "%")),
                    LiveMetricItem("Status", LiveMetricValue.TextVal(if (isLowBattery) "Low" else "Connected"))
                ),
                criticalIndex = 0
            )
            else -> LiveUpdateTemplate.Standard("Connected via Bluetooth")
        }

        val publisher = LiveUpdatePublisher(context)
        val result = publisher.publish(
            LiveUpdateRequest(
                module = FeatureModule.CONNECTED_DEVICES,
                dedupKey = if (isLowBattery) "bt_low_$deviceName" else "bt_conn_$deviceName",
                title = title,
                shortChipText = chip,
                template = template,
                contentIntent = btSettingsPi,
                dismissCooldownMs = if (isLowBattery) 60 * 60 * 1000L else 0L
            ),
            bypassDismissCheck = !isLowBattery
        )

        autoDismissJob?.cancel()
        if (autoDismissAfterMs != null && result.posted) {
            autoDismissJob = scope.launch {
                delay(autoDismissAfterMs)
                publisher.cancelModule(FeatureModule.CONNECTED_DEVICES)
            }
        }
        return result.posted
    }

    private fun readBatteryViaReflectionSafe(device: BluetoothDevice): Int? {
        // Android 17 blocks internal field modification but public/public-like getBatteryLevel may fail;
        // gracefully return null if unavailable and rely on ACTION_BATTERY_LEVEL_CHANGED broadcast.
        return runCatching {
            val method = device.javaClass.getMethod("getBatteryLevel")
            val value = method.invoke(device) as? Int ?: -1
            if (value in 0..100) value else null
        }.getOrNull()
    }
}
