package com.liveglance.app.engine.listener

import com.liveglance.app.core.liveupdate.LiveUpdateValidator
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

enum class FoodStage(val progress: Int, val chipFallback: String, val label: String) {
    CONFIRMED(25, "Order", "Order confirmed"),
    PREPARING(50, "Prep", "Preparing order"),
    ON_THE_WAY(75, "Way", "Courier on the way"),
    ARRIVING(92, "Near", "Arriving now"),
    DELIVERED(100, "Done", "Delivered")
}

enum class PackageStage(val progress: Int, val chip: String, val label: String) {
    SHIPPED(33, "Ship", "Shipped"),
    OUT_FOR_DELIVERY(68, "Out", "Out for delivery"),
    READY_FOR_PICKUP(90, "Pick", "Ready for pickup"),
    DELIVERED(100, "Done", "Delivered")
}

data class ParsedFoodOrder(
    val stage: FoodStage,
    val etaEpochMs: Long?,
    val etaMinutes: Int?,
    val summary: String
)

data class ParsedPackageUpdate(
    val stage: PackageStage,
    val summary: String
)

data class ParsedAirlineAlert(
    val flightNumber: String?,
    val gate: String?,
    val terminal: String?,
    val status: String,
    val summary: String
)

/**
 * Shared domain types for Live Update notification rendering plus lightweight helpers
 * for fixed Google system-app mirrors (Clock Bedtime, Pixel Weather, Calendar/Tasks).
 *
 * Watched third-party app notifications (Food, Packages, Airlines) are classified
 * exclusively by the on-device LiteRT-LM LLM in [com.liveglance.app.engine.ai.LocalLlmNotificationClassifier].
 */
object OrderPackageParser {

    private val ETA_MINUTES_EN = Regex("""\b(\d{1,3})\s*(?:min|mins|minute|minutes|m)\b""", RegexOption.IGNORE_CASE)
    private val ETA_MINUTES_AR = Regex("""(?:خلال|بعد|في\s*غضون)?\s*(\d{1,3})\s*(?:دقيقة|دقائق|دقيقتين|د)""")
    private val ETA_CLOCK_TIME = Regex("""\b(\d{1,2}):(\d{2})\s*(AM|PM|am|pm)?\b""")

    fun isClockBedtimeNotification(packageName: String, title: String, body: String): Boolean {
        if (packageName != "com.google.android.deskclock") return false
        val lower = "$title $body".lowercase()
        return containsAny(lower, "bedtime", "wind down", "sleep", "وقت النوم")
    }

    fun isPixelWeatherSevereAlert(packageName: String, title: String, body: String): Boolean {
        val isWeatherPkg = packageName.contains("weather", ignoreCase = true) ||
            packageName == "com.google.android.googlequicksearchbox"
        if (!isWeatherPkg) return false
        val lower = "$title $body".lowercase()
        return containsAny(
            lower,
            "warning", "advisory", "severe", "storm", "flood", "heat", "tornado", "hurricane", "sandstorm", "dust storm", "تحذير"
        )
    }

    fun isReminderNotification(packageName: String, title: String, body: String): Boolean {
        val isTaskPkg = packageName == "com.google.android.apps.tasks" ||
            packageName == "com.google.android.calendar"
        return isTaskPkg && (title.isNotBlank() || body.isNotBlank())
    }

    fun classifyReminderChip(
        packageName: String,
        title: String,
        body: String,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val combined = "$title $body"
        val lower = combined.lowercase()

        if (containsAny(lower, "birthday", "b-day", "bday", "عيد ميلاد")) {
            return "B-day"
        }

        val etaMin = extractEtaMinutes(combined, nowMs)
        if (etaMin != null) {
            return if (etaMin >= 60) "${etaMin / 60}h${etaMin % 60}m".take(LiveUpdateValidator.MAX_CHIP_CHARS) else "${etaMin}m"
        }

        if (packageName == "com.google.android.apps.tasks" ||
            containsAny(lower, "task", "to-do", "todo", "مهمة")
        ) {
            return "Task"
        }

        if (containsAny(lower, "all day", "all-day", "today", "اليوم")) {
            return "Today"
        }

        return if (packageName == "com.google.android.calendar") "Event" else "Remind"
    }

    @Suppress("CyclomaticComplexMethod", "ReturnCount")
    fun extractEtaMinutes(text: String, nowMs: Long = System.currentTimeMillis()): Int? {
        val normalized = convertArabicDigits(text)
        ETA_MINUTES_EN.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { mins ->
            if (mins in 1..240) return mins
        }
        ETA_MINUTES_AR.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { mins ->
            if (mins in 1..240) return mins
        }
        ETA_CLOCK_TIME.find(normalized)?.let { m ->
            val rawHour = m.groupValues[1].toIntOrNull() ?: return null
            val minute = m.groupValues[2].toIntOrNull() ?: return null
            val amPm = m.groupValues[3].uppercase()
            val hour24 = when {
                amPm == "PM" && rawHour in 1..11 -> rawHour + 12
                amPm == "AM" && rawHour == 12 -> 0
                rawHour in 0..23 -> rawHour
                else -> return null
            }
            if (minute !in 0..59) return null
            val zone = ZoneId.systemDefault()
            val nowZdt = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMs), zone)
            var target = nowZdt.with(LocalTime.of(hour24, minute, 0))
            if (target.isBefore(nowZdt)) target = target.plusDays(1)
            val diffMin = ((target.toInstant().toEpochMilli() - nowMs) / 60_000L).toInt()
            if (diffMin in 1..240) return diffMin
        }
        return null
    }

    private fun convertArabicDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - '\u0660'.code)).toChar())
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun containsAny(text: String, vararg keywords: String): Boolean =
        keywords.any { text.contains(it) }
}
