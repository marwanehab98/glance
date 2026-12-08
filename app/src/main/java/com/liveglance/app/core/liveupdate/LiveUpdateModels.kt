package com.liveglance.app.core.liveupdate

import android.app.PendingIntent
import android.graphics.Bitmap
import com.liveglance.app.core.data.FeatureModule

sealed class LiveMetricValue {
    data class IntVal(val value: Int, val unit: String? = null) : LiveMetricValue()
    data class FloatVal(
        val value: Float,
        val unit: String? = null,
        val minFractionDigits: Int = 1,
        val maxFractionDigits: Int = 1
    ) : LiveMetricValue()
    data class TextVal(val value: String, val unit: String? = null) : LiveMetricValue()
    data class CountdownVal(val targetEpochMs: Long, val chronometer: Boolean = false) : LiveMetricValue()
    data class StopwatchVal(val startEpochMs: Long, val chronometer: Boolean = true) : LiveMetricValue()
}

data class LiveMetricItem(
    val label: String,
    val value: LiveMetricValue
)

data class ProgressSegmentSpec(
    val length: Int,
    val colorArgb: Int
)

data class ProgressPointSpec(
    val position: Int,
    val colorArgb: Int
)

sealed class LiveUpdateTemplate {
    data class Standard(val body: String) : LiveUpdateTemplate()
    data class BigText(val summary: String, val expandedText: String) : LiveUpdateTemplate()
    data class Progress(
        val body: String,
        val progress: Int,
        val segments: List<ProgressSegmentSpec>,
        val points: List<ProgressPointSpec> = emptyList(),
        val indeterminate: Boolean = false,
        val startIconBitmap: Bitmap? = null,
        val endIconBitmap: Bitmap? = null,
        val trackerIconRes: Int? = null
    ) : LiveUpdateTemplate()
    data class Metric(
        val metrics: List<LiveMetricItem>,
        val criticalIndex: Int = 0
    ) : LiveUpdateTemplate()
}

data class LiveUpdateAction(
    val label: String,
    val pendingIntent: PendingIntent
)

data class LiveUpdateRequest(
    val module: FeatureModule,
    val notificationId: Int = module.baseNotificationId,
    val dedupKey: String = "${module.key}_default",
    val title: String,
    val subText: String? = null,
    val shortChipText: String? = null,
    val whenEpochMs: Long? = null,
    val usesChronometer: Boolean = false,
    val chronometerCountDown: Boolean = false,
    val template: LiveUpdateTemplate,
    val actions: List<LiveUpdateAction> = emptyList(),
    val contentIntent: PendingIntent? = null,
    val largeIcon: Bitmap? = null,
    val smallIconRes: Int? = null,
    val sourceApp: String = "Glance",
    val includeDefaultDismissAction: Boolean = true,
    val dismissCooldownMs: Long = 2 * 60 * 60 * 1000L // 2h default
)

object LiveUpdateValidator {
    const val MAX_CHIP_CHARS = 7
    const val MAX_METRIC_LABEL_CHARS = 10
    const val MAX_METRICS = 3
    const val MAX_ACTIONS = 3

    /** Even two-segment split for dual-color ProgressStyle bars (segment lengths & midpoint). */
    const val PROGRESS_HALF = 50

    fun sanitizeChipText(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        return if (trimmed.length <= MAX_CHIP_CHARS) trimmed else trimmed.take(MAX_CHIP_CHARS)
    }

    fun sanitizeMetricLabel(raw: String): String {
        val trimmed = raw.trim().ifEmpty { "Status" }
        return if (trimmed.length <= MAX_METRIC_LABEL_CHARS) trimmed else trimmed.take(MAX_METRIC_LABEL_CHARS)
    }

    fun validate(request: LiveUpdateRequest): List<String> {
        val issues = mutableListOf<String>()
        if (request.title.isBlank()) issues += "contentTitle must not be blank"
        if (request.actions.size > MAX_ACTIONS) issues += "at most $MAX_ACTIONS actions allowed"
        when (val t = request.template) {
            is LiveUpdateTemplate.Metric -> {
                if (t.metrics.isEmpty() || t.metrics.size > MAX_METRICS) {
                    issues += "MetricStyle requires 1..$MAX_METRICS metrics"
                }
                if (t.criticalIndex !in t.metrics.indices) {
                    issues += "criticalIndex out of bounds"
                }
            }
            is LiveUpdateTemplate.Progress -> {
                val totalLen = t.segments.sumOf { it.length }
                if (!t.indeterminate && totalLen <= 0) {
                    issues += "ProgressStyle requires positive segment lengths"
                }
            }
            else -> Unit
        }
        return issues
    }
}
