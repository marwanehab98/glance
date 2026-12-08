package com.liveglance.app.engine.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.liveglance.app.core.data.PreferencesStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

object LocalLlmModelManager {

    private const val MODELS_DIR_NAME = "llm_models"
    private const val MIN_CUSTOM_MODEL_BYTES = 10_000_000L // 10 MB sanity floor

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

    fun modelsDir(context: Context): File =
        File(context.applicationContext.filesDir, MODELS_DIR_NAME).apply { mkdirs() }

    fun refreshInstalled(context: Context): List<InstalledLlmModel> {
        val dir = modelsDir(context)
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
        }.sortedBy { it.displayName.lowercase() }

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
        if (activeDownloadJob?.isActive == true) return

        activeDownloadJob = scope.launch {
            val dir = modelsDir(appContext)
            val targetFile = File(dir, spec.fileName)
            val partFile = File(dir, "${spec.fileName}.part")

            try {
                _downloadState.value = LlmDownloadState.Downloading(
                    modelId = spec.id,
                    modelName = spec.displayName,
                    bytesDownloaded = 0L,
                    totalBytes = spec.expectedSizeBytes
                )

                val request = Request.Builder()
                    .url(spec.downloadUrl)
                    .header("User-Agent", "Glance-Android/1.6.0")
                    .build()

                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("Download failed (HTTP ${response.code})")
                    }
                    val body = response.body
                    val serverLength = body.contentLength().takeIf { it > 0L } ?: spec.expectedSizeBytes
                    var downloaded = 0L
                    var lastEmitMs = 0L

                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                if (!isActive) throw CancellationException("Download cancelled")
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmitMs >= 200L) {
                                    lastEmitMs = now
                                    _downloadState.value = LlmDownloadState.Downloading(
                                        modelId = spec.id,
                                        modelName = spec.displayName,
                                        bytesDownloaded = downloaded,
                                        totalBytes = serverLength
                                    )
                                }
                            }
                            output.flush()
                        }
                    }

                    if (downloaded < spec.minValidBytes || (body.contentLength() > 0L && downloaded != body.contentLength())) {
                        partFile.delete()
                        throw IllegalStateException(
                            "Incomplete download (${formatBytes(downloaded)} of ${formatBytes(serverLength)})"
                        )
                    }
                }

                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }

                refreshInstalled(appContext)
                PreferencesStore(appContext).setSelectedLlmModelId(spec.id)
                _downloadState.value = LlmDownloadState.Idle
            } catch (ce: CancellationException) {
                partFile.delete()
                _downloadState.value = LlmDownloadState.Idle
                throw ce
            } catch (e: Exception) {
                partFile.delete()
                _downloadState.value = LlmDownloadState.Error(
                    e.message?.take(140) ?: "Failed to download ${spec.displayName}"
                )
            }
        }
    }

    fun cancelDownload() {
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        _downloadState.value = LlmDownloadState.Idle
    }

    fun clearDownloadError() {
        if (_downloadState.value is LlmDownloadState.Error) {
            _downloadState.value = LlmDownloadState.Idle
        }
    }

    fun importLocalModel(context: Context, uri: Uri, onComplete: (Result<InstalledLlmModel>) -> Unit = {}) {
        val appContext = context.applicationContext
        if (activeDownloadJob?.isActive == true) {
            onComplete(Result.failure(IllegalStateException("A download is already in progress")))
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

                PreferencesStore(appContext).setSelectedLlmModelId(matched.id)
                _downloadState.value = LlmDownloadState.Idle
                onComplete(Result.success(matched))
            } catch (ce: CancellationException) {
                partFile.delete()
                _downloadState.value = LlmDownloadState.Idle
                throw ce
            } catch (e: Exception) {
                partFile.delete()
                val msg = e.message?.take(140) ?: "Failed to import model"
                _downloadState.value = LlmDownloadState.Error(msg)
                onComplete(Result.failure(e))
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
        val prefs = PreferencesStore(appContext)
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
