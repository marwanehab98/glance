package com.liveglance.app.engine.device

import com.liveglance.app.core.util.GlanceLog
import com.liveglance.app.LiveGlanceApp
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.HandlerThread
import androidx.compose.runtime.Immutable
import com.liveglance.app.FlashlightSliderActivity
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdateAction
import com.liveglance.app.core.liveupdate.LiveUpdateActionReceiver
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

@Immutable
data class TorchState(
    val isOn: Boolean = false,
    val currentLevel: Int = 1,
    val maxLevel: Int = 1,
    val defaultLevel: Int = 1,
    val startedAtMs: Long = 0L
) {
    val supportsStrength: Boolean get() = maxLevel > 1
    val percent: Int get() = levelToPercent(currentLevel, maxLevel)

    companion object {
        fun levelToPercent(level: Int, maxLevel: Int): Int {
            if (maxLevel <= 1) return 100
            return ((level.coerceIn(1, maxLevel).toFloat() / maxLevel.toFloat()) * 100f)
                .roundToInt()
                .coerceIn(1, 100)
        }

        fun percentToLevel(percent: Int, maxLevel: Int): Int {
            if (maxLevel <= 1) return 1
            return ((percent.coerceIn(1, 100) / 100f) * maxLevel.toFloat())
                .roundToInt()
                .coerceIn(1, maxLevel)
        }

        fun stepLevel(currentLevel: Int, maxLevel: Int, direction: Int): Int {
            if (maxLevel <= 1) return 1
            val delta = (maxLevel * 0.20f).roundToInt().coerceAtLeast(1)
            return (currentLevel + direction * delta).coerceIn(1, maxLevel)
        }
    }
}

@Suppress("TooManyFunctions")
object FlashlightController {
    private const val TORCH_SETTLE_DELAY_MS = 180L
    private const val TAG = "FlashlightController"
    private data class CameraTorchSpec(val maxLevel: Int, val defaultLevel: Int)
    private data class StrengthCommand(val appContext: Context, val level: Int, val immediate: Boolean)

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        GlanceLog.e(TAG, "Uncaught FlashlightController coroutine exception", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val stateGeneration = AtomicLong(0L)
    private val specCache = ConcurrentHashMap<String, CameraTorchSpec>()
    private val strengthCommands = Channel<StrengthCommand>(Channel.CONFLATED)

    @Volatile private var callback: CameraManager.TorchCallback? = null
    @Volatile private var callbackThread: HandlerThread? = null
    @Volatile private var cachedRearFlashCameraId: String? = null
    @Volatile private var activeCameraId: String? = null
    @Volatile private var torchStartedAtMs: Long = 0L
    @Volatile private var lastKnownLevel: Int = 0
    @Volatile private var pendingPublishJob: Job? = null

    private val _torchState = MutableStateFlow(TorchState())
    val torchState: StateFlow<TorchState> = _torchState.asStateFlow()

    init {
        scope.launch {
            for (cmd in strengthCommands) {
                setStrengthLevel(cmd.appContext, cmd.level, publishImmediately = cmd.immediate)
            }
        }
    }

    @Synchronized
    fun register(context: Context) {
        if (callback != null) return
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(CameraManager::class.java) ?: return

        scope.launch { refreshState(appContext) }

        val thread = HandlerThread("Glance-TorchCallback").apply { start() }
        callbackThread = thread
        val bgHandler = Handler(thread.looper)

        val cb = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                super.onTorchModeChanged(cameraId, enabled)
                if (enabled) {
                    if (activeCameraId != cameraId || torchStartedAtMs == 0L) {
                        torchStartedAtMs = System.currentTimeMillis()
                    }
                    activeCameraId = cameraId
                    val gen = stateGeneration.incrementAndGet()
                    val state = readTorchState(cm, cameraId, isOn = true)
                    _torchState.value = state
                    schedulePublish(appContext, cameraId, torchStartedAtMs, gen, immediate = true)
                } else {
                    if (activeCameraId == null || activeCameraId == cameraId) {
                        stateGeneration.incrementAndGet()
                        activeCameraId = null
                        torchStartedAtMs = 0L
                        pendingPublishJob?.cancel()
                        val state = readTorchState(cm, cameraId, isOn = false)
                        _torchState.value = state
                        LiveGlanceApp.container(appContext).publisher.cancelModuleAsync(FeatureModule.FLASHLIGHT)
                    }
                }
            }

            override fun onTorchStrengthLevelChanged(cameraId: String, newStrengthLevel: Int) {
                super.onTorchStrengthLevelChanged(cameraId, newStrengthLevel)
                // Only update while this camera's torch is confirmed ON; hardware resets torch
                // strength back to default when turning OFF and must never resurrect a closed card.
                if (activeCameraId != cameraId) return
                lastKnownLevel = newStrengthLevel
                val started = torchStartedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis().also {
                    torchStartedAtMs = it
                }
                val gen = stateGeneration.incrementAndGet()
                val prev = _torchState.value
                val maxLevel = readMaxLevel(cm, cameraId).coerceAtLeast(prev.maxLevel)
                _torchState.value = prev.copy(
                    isOn = true,
                    currentLevel = newStrengthLevel.coerceIn(1, maxLevel),
                    maxLevel = maxLevel,
                    startedAtMs = started
                )
                schedulePublish(appContext, cameraId, started, gen, immediate = false)
            }
        }
        callback = cb
        runCatching { cm.registerTorchCallback(cb, bgHandler) }
    }

    @Synchronized
    fun unregister(context: Context) {
        val cb = callback ?: return
        callback = null
        stateGeneration.incrementAndGet()
        pendingPublishJob?.cancel()
        val cm = context.applicationContext.getSystemService(CameraManager::class.java)
        if (cm != null) {
            runCatching { cm.unregisterTorchCallback(cb) }
        }
        callbackThread?.quitSafely()
        callbackThread = null
    }

    fun dispatchRefreshState(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            register(appContext)
            refreshState(appContext)
        }
    }

    fun dispatchTurnOn(context: Context, level: Int? = null) {
        val appContext = context.applicationContext
        scope.launch { turnOn(appContext, level) }
    }

    fun dispatchTurnOff(context: Context) {
        val appContext = context.applicationContext
        scope.launch { turnOff(appContext) }
    }

    fun dispatchSetStrengthLevel(context: Context, level: Int, publishImmediately: Boolean = false) {
        val appContext = context.applicationContext
        val prev = _torchState.value
        val clamped = level.coerceIn(1, prev.maxLevel.coerceAtLeast(1))
        _torchState.value = prev.copy(isOn = true, currentLevel = clamped)
        strengthCommands.trySend(StrengthCommand(appContext, clamped, publishImmediately))
    }

    fun refreshState(context: Context): TorchState {
        val cm = context.applicationContext.getSystemService(CameraManager::class.java) ?: return _torchState.value
        val camId = activeCameraId ?: findRearFlashCameraId(cm) ?: return _torchState.value
        val isOn = activeCameraId != null || _torchState.value.isOn
        val state = readTorchState(cm, camId, isOn = isOn)
        _torchState.value = state
        return state
    }

    fun turnOn(context: Context, level: Int? = null): Boolean {
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(CameraManager::class.java) ?: return false
        val camId = activeCameraId ?: findRearFlashCameraId(cm) ?: return false
        return runCatching {
            val maxLevel = readMaxLevel(cm, camId)
            val defaultLevel = readDefaultLevel(cm, camId, maxLevel)
            if (maxLevel > 1) {
                val target = (level ?: lastKnownLevel.takeIf { it in 1..maxLevel } ?: defaultLevel)
                    .coerceIn(1, maxLevel)
                cm.turnOnTorchWithStrengthLevel(camId, target)
                lastKnownLevel = target
            } else {
                cm.setTorchMode(camId, true)
            }
            activeCameraId = camId
            if (torchStartedAtMs == 0L) torchStartedAtMs = System.currentTimeMillis()
            val gen = stateGeneration.incrementAndGet()
            val state = readTorchState(cm, camId, isOn = true)
            _torchState.value = state
            schedulePublish(appContext, camId, torchStartedAtMs, gen, immediate = true)
            true
        }.getOrDefault(false)
    }

    fun turnOff(context: Context): Boolean {
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(CameraManager::class.java) ?: return false
        val camId = activeCameraId ?: findRearFlashCameraId(cm) ?: return false
        return runCatching {
            stateGeneration.incrementAndGet()
            activeCameraId = null
            torchStartedAtMs = 0L
            pendingPublishJob?.cancel()
            cm.setTorchMode(camId, false)
            _torchState.value = readTorchState(cm, camId, isOn = false)
            LiveGlanceApp.container(appContext).publisher.cancelModuleAsync(FeatureModule.FLASHLIGHT)
            true
        }.getOrDefault(false)
    }

    fun setStrengthLevel(
        context: Context,
        level: Int,
        publishImmediately: Boolean = false
    ): Boolean {
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(CameraManager::class.java) ?: return false
        val camId = activeCameraId ?: findRearFlashCameraId(cm) ?: return false
        return runCatching {
            val maxLevel = readMaxLevel(cm, camId)
            if (maxLevel <= 1) return turnOn(appContext)
            val clamped = level.coerceIn(1, maxLevel)
            cm.turnOnTorchWithStrengthLevel(camId, clamped)
            activeCameraId = camId
            lastKnownLevel = clamped
            if (torchStartedAtMs == 0L) torchStartedAtMs = System.currentTimeMillis()
            val gen = stateGeneration.incrementAndGet()
            _torchState.value = _torchState.value.copy(
                isOn = true,
                currentLevel = clamped,
                maxLevel = maxLevel,
                defaultLevel = readDefaultLevel(cm, camId, maxLevel),
                startedAtMs = torchStartedAtMs
            )
            schedulePublish(appContext, camId, torchStartedAtMs, gen, immediate = publishImmediately)
            true
        }.getOrDefault(false)
    }

    fun setStrengthPercent(
        context: Context,
        percent: Int,
        publishImmediately: Boolean = true
    ): Boolean {
        val cm = context.applicationContext.getSystemService(CameraManager::class.java) ?: return false
        val camId = activeCameraId ?: findRearFlashCameraId(cm) ?: return false
        val maxLevel = readMaxLevel(cm, camId)
        return setStrengthLevel(
            context = context,
            level = TorchState.percentToLevel(percent, maxLevel),
            publishImmediately = publishImmediately
        )
    }

    fun stepStrength(context: Context, direction: Int): Boolean {
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(CameraManager::class.java) ?: return false
        val camId = activeCameraId ?: findRearFlashCameraId(cm) ?: return false
        return runCatching {
            val maxLevel = readMaxLevel(cm, camId)
            if (maxLevel <= 1) return false
            val current = runCatching { cm.getTorchStrengthLevel(camId) }
                .getOrDefault(_torchState.value.currentLevel)
                .coerceIn(1, maxLevel)
            val next = TorchState.stepLevel(current, maxLevel, direction)
            setStrengthLevel(appContext, next, publishImmediately = true)
        }.getOrDefault(false)
    }

    fun toggleStrength(context: Context): Boolean {
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(CameraManager::class.java) ?: return false
        val camId = activeCameraId ?: findRearFlashCameraId(cm) ?: return false
        return runCatching {
            val maxLevel = readMaxLevel(cm, camId)
            if (maxLevel <= 1) return false
            val current = cm.getTorchStrengthLevel(camId)
            val nextLevel = if (current > maxLevel / 2) {
                (maxLevel / 4).coerceAtLeast(1)
            } else {
                maxLevel
            }
            setStrengthLevel(appContext, nextLevel, publishImmediately = true)
        }.getOrDefault(false)
    }

    fun supportsStrengthControl(context: Context, cameraId: String? = activeCameraId): Pair<Boolean, String> {
        val cm = context.getSystemService(CameraManager::class.java) ?: return false to ""
        val id = cameraId ?: findRearFlashCameraId(cm) ?: return false to ""
        return runCatching {
            val maxLevel = readMaxLevel(cm, id)
            if (maxLevel <= 1) return false to ""
            val current = cm.getTorchStrengthLevel(id)
            true to "${TorchState.levelToPercent(current, maxLevel)}%"
        }.getOrDefault(false to "")
    }

    private fun schedulePublish(
        appContext: Context,
        cameraId: String?,
        startedAtMs: Long,
        expectedGen: Long,
        immediate: Boolean
    ) {
        pendingPublishJob?.cancel()
        pendingPublishJob = scope.launch {
            if (!immediate) {
                delay(TORCH_SETTLE_DELAY_MS)
            }
            if (stateGeneration.get() != expectedGen || activeCameraId == null) return@launch
            val settings = LiveGlanceApp.container(appContext).preferencesStore.fastCurrentSettings()
            if (!settings.isEnabled(FeatureModule.FLASHLIGHT)) return@launch
            if (stateGeneration.get() != expectedGen || activeCameraId == null) return@launch
            publishTorchLiveUpdate(appContext, cameraId, startedAtMs, expectedGen)
        }
    }

    @Suppress("LongMethod")
    suspend fun publishTorchLiveUpdate(
        context: Context,
        cameraId: String?,
        startedAtMs: Long,
        expectedGen: Long = stateGeneration.get()
    ) {
        if (stateGeneration.get() != expectedGen || activeCameraId == null) return
        val publisher = LiveGlanceApp.container(context).publisher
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
            val dimPi = PendingIntent.getBroadcast(
                context,
                2403,
                Intent(context, LiveUpdateActionReceiver::class.java).apply {
                    action = LiveUpdateActionReceiver.ACTION_TORCH_DIM
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val brightenPi = PendingIntent.getBroadcast(
                context,
                2404,
                Intent(context, LiveUpdateActionReceiver::class.java).apply {
                    action = LiveUpdateActionReceiver.ACTION_TORCH_BRIGHTEN
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            actions += LiveUpdateAction("−", dimPi)
            actions += LiveUpdateAction("+", brightenPi)
        }

        val sliderPi = PendingIntent.getActivity(
            context,
            2405,
            Intent(context, FlashlightSliderActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val metrics = buildList {
            add(LiveMetricItem("Duration", LiveMetricValue.StopwatchVal(startedAtMs, chronometer = true)))
            if (hasStrength) {
                add(LiveMetricItem("Brightness", LiveMetricValue.TextVal(strengthPct)))
            }
        }

        if (stateGeneration.get() != expectedGen || activeCameraId == null) return
        val res = publisher.publish(
            LiveUpdateRequest(
                module = FeatureModule.FLASHLIGHT,
                dedupKey = "flashlight_active",
                title = "Flashlight",
                whenEpochMs = startedAtMs,
                usesChronometer = true,
                chronometerCountDown = false,
                template = LiveUpdateTemplate.Metric(metrics = metrics, criticalIndex = 0),
                actions = actions,
                contentIntent = sliderPi,
                includeDefaultDismissAction = false
            ),
            bypassDismissCheck = true
        )
        // Double-check after notify() in case torch turned off mid-IPC
        if (res.posted && (stateGeneration.get() != expectedGen || activeCameraId == null)) {
            publisher.cancelModule(FeatureModule.FLASHLIGHT)
        }
    }

    private fun readTorchState(cm: CameraManager, camId: String, isOn: Boolean): TorchState {
        val maxLevel = readMaxLevel(cm, camId)
        val defaultLevel = readDefaultLevel(cm, camId, maxLevel)
        val level = if (maxLevel > 1) {
            runCatching {
                if (isOn) cm.getTorchStrengthLevel(camId)
                else lastKnownLevel.takeIf { it in 1..maxLevel } ?: defaultLevel
            }.getOrDefault(defaultLevel).coerceIn(1, maxLevel)
        } else {
            1
        }
        if (isOn && maxLevel > 1) lastKnownLevel = level
        return TorchState(
            isOn = isOn,
            currentLevel = level,
            maxLevel = maxLevel,
            defaultLevel = defaultLevel,
            startedAtMs = if (isOn) torchStartedAtMs else 0L
        )
    }

    private fun readCameraSpec(cm: CameraManager, camId: String): CameraTorchSpec {
        specCache[camId]?.let { return it }
        val spec = runCatching {
            val chars = cm.getCameraCharacteristics(camId)
            val max = (chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1).coerceAtLeast(1)
            val def = (chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_DEFAULT_LEVEL) ?: max).coerceIn(1, max)
            CameraTorchSpec(maxLevel = max, defaultLevel = def)
        }.getOrDefault(CameraTorchSpec(1, 1))
        specCache[camId] = spec
        return spec
    }

    private fun readMaxLevel(cm: CameraManager, camId: String): Int =
        readCameraSpec(cm, camId).maxLevel

    private fun readDefaultLevel(cm: CameraManager, camId: String, maxLevel: Int): Int =
        readCameraSpec(cm, camId).defaultLevel.coerceIn(1, maxLevel)

    private fun findRearFlashCameraId(cm: CameraManager): String? {
        cachedRearFlashCameraId?.let { return it }
        return runCatching {
            cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()?.also { cachedRearFlashCameraId = it }
    }
}
