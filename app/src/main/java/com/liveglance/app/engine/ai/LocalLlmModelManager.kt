package com.liveglance.app.engine.ai

import com.liveglance.app.core.util.GlanceLog
import com.liveglance.app.LiveGlanceApp
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal enum class DownloadOutcome {
    SUCCESS,
    RETRYABLE_ERROR,
    PERMANENT_ERROR
}

@Suppress("TooManyFunctions")
object LocalLlmModelManager {
    private const val HTTP_RANGE_NOT_SATISFIABLE = 416
    private const val PROGRESS_EMIT_INTERVAL_MS = 200L
    private const val MAX_ERROR_MESSAGE_CHARS = 140

    private const val TAG = "LocalLlmModelManager"
    private const val MODELS_DIR_NAME = "llm_models"
    private const val MIN_CUSTOM_MODEL_BYTES = 10_000_000L // 10 MB sanity floor

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        GlanceLog.e(TAG, "Uncaught LocalLlmModelManager coroutine exception", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val _downloadState = MutableStateFlow<LlmDownloadState>(LlmDownloadState.Idle)
    val downloadState: StateFlow<LlmDownloadState> = _downloadState.asStateFlow()

    private val _installedModels = MutableStateFlow<List<InstalledLlmModel>>(emptyList())
    val installedModels: StateFlow<List<InstalledLlmModel>> = _installedModels.asStateFlow()

    @Volatile
    private var activeDownloadJob: Job? = null

    @Volatile
    private var activeCall: Call? = null

    private val isDownloadRunning = AtomicBoolean(false)

    fun modelsDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, MODELS_DIR_NAME).apply { mkdirs() }

    internal fun legacyModelsDir(context: Context): File =
        File(context.applicationContext.filesDir, MODELS_DIR_NAME)

    internal fun migrateLegacyModelsIfNeeded(context: Context) {
        val legacyDir = legacyModelsDir(context)
        if (!legacyDir.exists() || !legacyDir.isDirectory) return
        val destDir = modelsDir(context)
        legacyDir.listFiles { f -> f.isFile && f.name.endsWith(".litertlm", ignoreCase = true) }
            .orEmpty()
            .forEach { legacyFile ->
                val target = File(destDir, legacyFile.name)
                if (!target.exists()) {
                    if (!legacyFile.renameTo(target)) {
                        runCatching {
                            legacyFile.copyTo(target, overwrite = true)
                            legacyFile.delete()
                        }.onFailure {
                            GlanceLog.w(TAG, "Failed migrating legacy model ${legacyFile.name}: ${it.message}")
                        }
                    }
                } else {
                    runCatching { legacyFile.delete() }
                }
            }
        if (legacyDir.listFiles().isNullOrEmpty()) {
            runCatching { legacyDir.delete() }
        }
    }

    fun refreshInstalled(context: Context): List<InstalledLlmModel> {
        migrateLegacyModelsIfNeeded(context)
        val dir = modelsDir(context)
        val catalogPartNames = LocalLlmCatalog.presets.map { "${it.fileName}.part" }.toSet()
        if (!isDownloadRunning.get() && activeDownloadJob?.isActive != true) {
            dir.listFiles { f -> f.isFile && f.name.endsWith(".part", ignoreCase = true) }
                ?.forEach { part ->
                    val finalFile = File(dir, part.name.removeSuffix(".part"))
                    val isResumableCatalogPart = part.name in catalogPartNames && !finalFile.exists()
                    if (!isResumableCatalogPart) {
                        runCatching { part.delete() }
                    }
                }
        }
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".litertlm", ignoreCase = true) }
            .orEmpty()

        val presetByFileName = LocalLlmCatalog.presets.associateBy { it.fileName }
        val result = files.mapNotNull { file ->
            val preset = presetByFileName[file.name]
            if (preset != null) {
                if (file.length() < preset.minValidBytes) return@mapNotNull null
                InstalledLlmModel(
                    id = preset.id,
                    displayName = preset.displayName,
                    fileName = file.name,
                    absolutePath = file.absolutePath,
                    sizeBytes = file.length(),
                    isCustom = false
                )
            } else {
                if (file.length() < MIN_CUSTOM_MODEL_BYTES) return@mapNotNull null
                InstalledLlmModel(
                    id = "${LocalLlmCatalog.CUSTOM_ID_PREFIX}${file.name}",
                    displayName = file.name.removeSuffix(".litertlm"),
                    fileName = file.name,
                    absolutePath = file.absolutePath,
                    sizeBytes = file.length(),
                    isCustom = true
                )
            }
        }.sortedBy { it.displayName.lowercase(Locale.ROOT) }

        _installedModels.value = result
        return result
    }

    fun resolveActiveModel(context: Context, selectedModelId: String): InstalledLlmModel? {
        if (selectedModelId.isBlank()) return null
        val installed = _installedModels.value.ifEmpty { refreshInstalled(context) }
        return installed.firstOrNull { it.id == selectedModelId && File(it.absolutePath).exists() }
            ?: refreshInstalled(context).firstOrNull { it.id == selectedModelId }
    }

    fun startDownload(context: Context, spec: LocalLlmModelSpec) {
        val appContext = context.applicationContext
        if (isDownloadRunning.get() || activeDownloadJob?.isActive == true) return

        val wm = runCatching { WorkManager.getInstance(appContext) }.getOrNull()
        if (wm != null) {
            val req = OneTimeWorkRequestBuilder<LlmModelDownloadWorker>()
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .setInputData(
                    Data.Builder().putString(LlmModelDownloadWorker.KEY_MODEL_ID, spec.id).build()
                )
                .build()
            wm.enqueueUniqueWork(LlmModelDownloadWorker.WORK_NAME, ExistingWorkPolicy.REPLACE, req)
        } else {
            activeDownloadJob = scope.launch {
                downloadModelSuspending(appContext, spec)
            }
        }
    }

    internal suspend fun downloadModelSuspending(
        context: Context,
        spec: LocalLlmModelSpec,
        client: OkHttpClient = downloadClient
    ): Boolean = downloadModelWithOutcome(context, spec, client) == DownloadOutcome.SUCCESS

    @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth", "ReturnCount", "TooGenericExceptionCaught")
    internal suspend fun downloadModelWithOutcome(
        context: Context,
        spec: LocalLlmModelSpec,
        client: OkHttpClient = downloadClient,
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null
    ): DownloadOutcome {
        val appContext = context.applicationContext
        if (!isDownloadRunning.compareAndSet(false, true)) return DownloadOutcome.RETRYABLE_ERROR

        val dir = modelsDir(appContext)
        val targetFile = File(dir, spec.fileName)
        val partFile = File(dir, "${spec.fileName}.part")

        try {
            val existingBytes = if (partFile.exists() && partFile.length() > 0L) partFile.length() else 0L
            _downloadState.value = LlmDownloadState.Downloading(
                modelId = spec.id,
                modelName = spec.displayName,
                bytesDownloaded = existingBytes,
                totalBytes = spec.expectedSizeBytes
            )

            val reqBuilder = Request.Builder()
                .url(spec.downloadUrl)
                .header("User-Agent", "Glance-Android/1.6.2")
            if (existingBytes > 0L) {
                reqBuilder.header("Range", "bytes=$existingBytes-")
            }

            val call = client.newCall(reqBuilder.build())
            activeCall = call
            val jobHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    call.cancel()
                }
            }
            try {
                call.execute().use { response ->
                    if (response.code == HTTP_RANGE_NOT_SATISFIABLE) {
                        partFile.delete()
                        _downloadState.value = LlmDownloadState.Error("Resume range expired; retrying download")
                        return DownloadOutcome.RETRYABLE_ERROR
                    }
                    val resumed = response.code == 206 && existingBytes > 0L
                    if (!response.isSuccessful && !resumed) {
                        val transientHttp = response.code == 408 || response.code == 429 || response.code >= 500
                        if (!transientHttp) {
                            partFile.delete()
                        }
                        _downloadState.value = LlmDownloadState.Error("Download failed (HTTP ${response.code})")
                        return if (transientHttp) DownloadOutcome.RETRYABLE_ERROR else DownloadOutcome.PERMANENT_ERROR
                    }
                    val body = response.body
                    val contentLen = body.contentLength()
                    val startOffset = if (resumed) existingBytes else 0L
                    val expectedTotal = when {
                        contentLen > 0L -> startOffset + contentLen
                        else -> spec.expectedSizeBytes
                    }
                    var downloaded = startOffset
                    var lastEmitMs = 0L

                    body.byteStream().use { input ->
                        FileOutputStream(partFile, resumed).use { output ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                if (!currentCoroutineContext().isActive) throw CancellationException("Download cancelled")
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS) {
                                    lastEmitMs = now
                                    _downloadState.value = LlmDownloadState.Downloading(
                                        modelId = spec.id,
                                        modelName = spec.displayName,
                                        bytesDownloaded = downloaded,
                                        totalBytes = expectedTotal
                                    )
                                    onProgress?.invoke(downloaded, expectedTotal)
                                }
                            }
                            output.flush()
                        }
                    }

                    if (downloaded < spec.minValidBytes || (contentLen > 0L && downloaded != expectedTotal)) {
                        // Preserve .part so WorkManager retry can resume via HTTP Range
                        _downloadState.value = LlmDownloadState.Error(
                            "Incomplete download (${formatBytes(downloaded)} of ${formatBytes(expectedTotal)})"
                        )
                        return DownloadOutcome.RETRYABLE_ERROR
                    }
                }
            } finally {
                jobHandle?.dispose()
                if (activeCall === call) activeCall = null
            }

            // Verify SHA-256 digest when pinned on the model spec
            val expectedHash = spec.expectedSha256?.trim()?.lowercase(Locale.ROOT)
            if (!expectedHash.isNullOrEmpty()) {
                val actualHash = computeSha256Hex(partFile)
                if (actualHash != expectedHash) {
                    partFile.delete()
                    _downloadState.value = LlmDownloadState.Error("Model integrity check failed (SHA-256 mismatch)")
                    return DownloadOutcome.PERMANENT_ERROR
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            refreshInstalled(appContext)
            LiveGlanceApp.container(appContext).preferencesStore.setSelectedLlmModelId(spec.id)
            _downloadState.value = LlmDownloadState.Idle
            return DownloadOutcome.SUCCESS
        } catch (ce: CancellationException) {
            _downloadState.value = LlmDownloadState.Idle
            throw ce
        } catch (e: IOException) {
            // Preserve .part on transient network/disk errors so HTTP Range resume can continue
            _downloadState.value = LlmDownloadState.Error(
                e.message?.take(MAX_ERROR_MESSAGE_CHARS) ?: "Network error downloading ${spec.displayName}"
            )
            return DownloadOutcome.RETRYABLE_ERROR
        } catch (e: Exception) {
            partFile.delete()
            _downloadState.value = LlmDownloadState.Error(
                e.message?.take(MAX_ERROR_MESSAGE_CHARS) ?: "Failed to download ${spec.displayName}"
            )
            return DownloadOutcome.PERMANENT_ERROR
        } finally {
            isDownloadRunning.set(false)
        }
    }

    internal fun computeSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(128 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    internal fun onWorkerCancelled() {
        activeCall?.cancel()
        activeCall = null
        isDownloadRunning.set(false)
        _downloadState.value = LlmDownloadState.Idle
    }

    fun cancelDownload(context: Context? = null) {
        context?.let {
            runCatching { WorkManager.getInstance(it.applicationContext).cancelUniqueWork(LlmModelDownloadWorker.WORK_NAME) }
        }
        activeCall?.cancel()
        activeCall = null
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        isDownloadRunning.set(false)
        context?.let {
            val dir = modelsDir(it.applicationContext)
            LocalLlmCatalog.presets.forEach { preset ->
                runCatching { File(dir, "${preset.fileName}.part").delete() }
            }
        }
        _downloadState.value = LlmDownloadState.Idle
    }

    fun clearDownloadError() {
        if (_downloadState.value is LlmDownloadState.Error) {
            _downloadState.value = LlmDownloadState.Idle
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod", "ThrowsCount", "TooGenericExceptionCaught")
    fun importLocalModel(context: Context, uri: Uri, onComplete: (Result<InstalledLlmModel>) -> Unit = {}) {
        val appContext = context.applicationContext
        if (activeDownloadJob?.isActive == true || !isDownloadRunning.compareAndSet(false, true)) {
            onComplete(Result.failure(IllegalStateException("A download or import is already in progress")))
            return
        }

        activeDownloadJob = scope.launch {
            val rawName = queryDisplayName(appContext, uri) ?: "imported_model.litertlm"
            val sanitizedName = rawName
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .let { if (it.endsWith(".litertlm", ignoreCase = true)) it else "$it.litertlm" }

            val dir = modelsDir(appContext)
            val targetFile = File(dir, sanitizedName)
            val partFile = File(dir, "$sanitizedName.part")

            try {
                _downloadState.value = LlmDownloadState.Importing(sanitizedName)
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Could not open selected file")

                var copied = 0L
                input.use { stream ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            if (!isActive) throw CancellationException("Import cancelled")
                            val read = stream.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            copied += read
                        }
                        output.flush()
                    }
                }

                if (copied < MIN_CUSTOM_MODEL_BYTES) {
                    partFile.delete()
                    throw IllegalStateException("Selected file is too small to be a valid .litertlm model")
                }

                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }

                val installed = refreshInstalled(appContext)
                val matched = installed.firstOrNull { it.fileName == sanitizedName }
                    ?: throw IllegalStateException("Imported model could not be indexed")

                LiveGlanceApp.container(appContext).preferencesStore.setSelectedLlmModelId(matched.id)
                _downloadState.value = LlmDownloadState.Idle
                onComplete(Result.success(matched))
            } catch (ce: CancellationException) {
                partFile.delete()
                _downloadState.value = LlmDownloadState.Idle
                throw ce
            } catch (e: Exception) {
                partFile.delete()
                val msg = e.message?.take(MAX_ERROR_MESSAGE_CHARS) ?: "Failed to import model"
                _downloadState.value = LlmDownloadState.Error(msg)
                onComplete(Result.failure(e))
            } finally {
                isDownloadRunning.set(false)
            }
        }
    }

    suspend fun deleteModel(context: Context, modelId: String) {
        val appContext = context.applicationContext
        val installed = refreshInstalled(appContext)
        val target = installed.firstOrNull { it.id == modelId } ?: return

        LocalLlmNotificationClassifier.unloadIfModel(target.absolutePath)
        File(target.absolutePath).delete()

        val remaining = refreshInstalled(appContext)
        val prefs = LiveGlanceApp.container(appContext).preferencesStore
        if (prefs.fastCurrentSettings().selectedLlmModelId == modelId) {
            prefs.setSelectedLlmModelId(remaining.firstOrNull()?.id.orEmpty())
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
