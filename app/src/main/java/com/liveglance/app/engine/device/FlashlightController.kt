package com.liveglance.app.engine.device

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdateAction
import com.liveglance.app.core.liveupdate.LiveUpdateActionReceiver
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object FlashlightController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var callback: CameraManager.TorchCallback? = null
    @Volatile private var activeCameraId: String? = null
    @Volatile private var torchStartedAtMs: Long = 0L

    fun register(context: Context) {
        if (callback != null) return
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(CameraManager::class.java) ?: return

        val cb = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                super.onTorchModeChanged(cameraId, enabled)
                if (enabled) {
                    if (activeCameraId != cameraId || torchStartedAtMs == 0L) {
                        torchStartedAtMs = System.currentTimeMillis()
                    }
                    activeCameraId = cameraId
                    scope.launch {
                        val settings = PreferencesStore(appContext).currentSettings()
                        if (settings.isEnabled(FeatureModule.FLASHLIGHT)) {
                            publishTorchLiveUpdate(appContext, cameraId, torchStartedAtMs)
                        }
                    }
                } else {
                    if (activeCameraId == null || activeCameraId == cameraId) {
                        activeCameraId = null
                        torchStartedAtMs = 0L
                        LiveUpdatePublisher(appContext).cancelModule(FeatureModule.FLASHLIGHT)
                    }
                }
            }
        }
        callback = cb
        runCatching { cm.registerTorchCallback(cb, Handler(Looper.getMainLooper())) }
    }

    fun unregister(context: Context) {
        val cb = callback ?: return
        callback = null
        val cm = context.applicationContext.getSystemService(CameraManager::class.java) ?: return
        runCatching { cm.unregisterTorchCallback(cb) }
    }

    fun turnOff(context: Context): Boolean {
        val cm = context.applicationContext.getSystemService(CameraManager::class.java) ?: return false
        val camId = activeCameraId ?: findRearFlashCameraId(cm) ?: return false
        return runCatching {
            cm.setTorchMode(camId, false)
            activeCameraId = null
            torchStartedAtMs = 0L
            LiveUpdatePublisher(context.applicationContext).cancelModule(FeatureModule.FLASHLIGHT)
            true
        }.getOrDefault(false)
    }

    fun toggleStrength(context: Context): Boolean {
        val cm = context.applicationContext.getSystemService(CameraManager::class.java) ?: return false
        val camId = activeCameraId ?: findRearFlashCameraId(cm) ?: return false
        return runCatching {
            val chars = cm.getCameraCharacteristics(camId)
            val maxLevel = chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
            if (maxLevel <= 1) return false
            val current = cm.getTorchStrengthLevel(camId)
            val nextLevel = if (current > maxLevel / 2) {
                (maxLevel / 4).coerceAtLeast(1)
            } else {
                maxLevel
            }
            cm.turnOnTorchWithStrengthLevel(camId, nextLevel)
            scope.launch {
                publishTorchLiveUpdate(context.applicationContext, camId, torchStartedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis())
            }
            true
        }.getOrDefault(false)
    }

    fun supportsStrengthControl(context: Context, cameraId: String? = activeCameraId): Pair<Boolean, String> {
        val cm = context.getSystemService(CameraManager::class.java) ?: return false to ""
        val id = cameraId ?: findRearFlashCameraId(cm) ?: return false to ""
        return runCatching {
            val chars = cm.getCameraCharacteristics(id)
            val maxLevel = chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
            if (maxLevel <= 1) return false to ""
            val current = cm.getTorchStrengthLevel(id)
            val pct = ((current.toFloat() / maxLevel.toFloat()) * 100f).toInt().coerceIn(1, 100)
            true to "$pct%"
        }.getOrDefault(false to "")
    }

    suspend fun publishTorchLiveUpdate(context: Context, cameraId: String?, startedAtMs: Long) {
        val publisher = LiveUpdatePublisher(context)
        val (hasStrength, strengthPct) = supportsStrengthControl(context, cameraId)

        val turnOffPi = PendingIntent.getBroadcast(
            context,
            2401,
            Intent(context, LiveUpdateActionReceiver::class.java).apply {
                action = LiveUpdateActionReceiver.ACTION_TORCH_OFF
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val actions = mutableListOf(LiveUpdateAction("Turn off", turnOffPi))
        if (hasStrength) {
            val togglePi = PendingIntent.getBroadcast(
                context,
                2402,
                Intent(context, LiveUpdateActionReceiver::class.java).apply {
                    action = LiveUpdateActionReceiver.ACTION_TORCH_TOGGLE_STRENGTH
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            actions += LiveUpdateAction("Dim / Bright", togglePi)
        }

        val metrics = buildList {
            add(LiveMetricItem("Duration", LiveMetricValue.StopwatchVal(startedAtMs, chronometer = true)))
            if (hasStrength) {
                add(LiveMetricItem("Brightness", LiveMetricValue.TextVal(strengthPct)))
            }
        }

        publisher.publish(
            LiveUpdateRequest(
                module = FeatureModule.FLASHLIGHT,
                dedupKey = "flashlight_active",
                title = "Flashlight",
                whenEpochMs = startedAtMs,
                usesChronometer = true,
                chronometerCountDown = false,
                template = LiveUpdateTemplate.Metric(metrics = metrics, criticalIndex = 0),
                actions = actions,
                includeDefaultDismissAction = false
            ),
            bypassDismissCheck = true
        )
    }

    private fun findRearFlashCameraId(cm: CameraManager): String? = runCatching {
        cm.cameraIdList.firstOrNull { id ->
            val chars = cm.getCameraCharacteristics(id)
            val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
        } ?: cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }.getOrNull()
}
