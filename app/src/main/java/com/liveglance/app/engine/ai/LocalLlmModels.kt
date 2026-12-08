package com.liveglance.app.engine.ai

enum class LlmBackendPreference(val key: String, val label: String) {
    AUTO("AUTO", "Auto (GPU → CPU)"),
    GPU("GPU", "GPU"),
    CPU("CPU", "CPU");

    companion object {
        fun fromKey(key: String?): LlmBackendPreference =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: AUTO
    }
}

data class LocalLlmModelSpec(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val license: String,
    val fileName: String,
    val downloadUrl: String,
    val expectedSizeBytes: Long,
    val minValidBytes: Long
) {
    val sizeLabel: String
        get() = formatBytes(expectedSizeBytes)
}

object LocalLlmCatalog {
    val GEMMA_4_E2B = LocalLlmModelSpec(
        id = "gemma-4-e2b",
        displayName = "Gemma 4 E2B",
        subtitle = "Google DeepMind · Best English & Arabic accuracy",
        license = "Apache 2.0 · Free & offline",
        fileName = "gemma-4-E2B-it.litertlm",
        downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
        expectedSizeBytes = 2_588_147_712L,
        minValidBytes = 1_800_000_000L
    )

    val QWEN3_0_6B = LocalLlmModelSpec(
        id = "qwen3-0.6b",
        displayName = "Qwen3 0.6B",
        subtitle = "Compact & fast · Multilingual · Lower RAM",
        license = "Apache 2.0 · Free & offline",
        fileName = "Qwen3-0.6B.litertlm",
        downloadUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
        expectedSizeBytes = 613_722_264L,
        minValidBytes = 400_000_000L
    )

    val presets: List<LocalLlmModelSpec> = listOf(GEMMA_4_E2B, QWEN3_0_6B)

    const val CUSTOM_ID_PREFIX = "custom:"

    fun findPreset(id: String): LocalLlmModelSpec? = presets.firstOrNull { it.id == id }
}

data class InstalledLlmModel(
    val id: String,
    val displayName: String,
    val fileName: String,
    val absolutePath: String,
    val sizeBytes: Long,
    val isCustom: Boolean
)

sealed interface LlmDownloadState {
    data object Idle : LlmDownloadState
    data class Downloading(
        val modelId: String,
        val modelName: String,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : LlmDownloadState {
        val progressFraction: Float
            get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }

    data class Importing(val fileName: String) : LlmDownloadState
    data class Error(val message: String) : LlmDownloadState
}

sealed interface LlmEngineStatus {
    data object Unloaded : LlmEngineStatus
    data class Loading(val modelName: String) : LlmEngineStatus
    data class Ready(val modelName: String, val backendName: String) : LlmEngineStatus
    data class Error(val message: String) : LlmEngineStatus
}

data class NotificationClassificationInput(
    val category: String, // "FOOD", "PACKAGE", or "AIRLINE"
    val appName: String,
    val title: String,
    val body: String,
    val channelName: String? = null,
    val channelId: String? = null,
    val hasBigPicture: Boolean = false,
    val hasProgress: Boolean = false,
    val isOngoing: Boolean = false
)

data class LlmClassificationResult(
    val isLiveUpdate: Boolean,
    val stage: String,
    val etaMinutes: Int?,
    val flightNumber: String?,
    val gate: String?,
    val terminal: String?,
    val summary: String,
    val reason: String,
    val latencyMs: Long = 0L,
    val backendUsed: String = "",
    val rawOutput: String = ""
)

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) {
        String.format(java.util.Locale.US, "%.2f GB", gb)
    } else {
        val mb = bytes / (1024.0 * 1024.0)
        String.format(java.util.Locale.US, "%.0f MB", mb)
    }
}
