package com.liveglance.app.engine.listener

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

object OrderPackageParser {

    private val ETA_MINUTES_EN = Regex("""\b(\d{1,3})\s*(?:min|mins|minute|minutes|m)\b""", RegexOption.IGNORE_CASE)
    private val ETA_MINUTES_AR = Regex("""(?:خلال|بعد|في\s*غضون)?\s*(\d{1,3})\s*(?:دقيقة|دقائق|دقيقتين|د)""")
    private val ETA_CLOCK_TIME = Regex("""\b(\d{1,2}):(\d{2})\s*(AM|PM|am|pm)?\b""")
    private val FLIGHT_CODE_REGEX = Regex("""\b([A-Z]{2})\s?(\d{2,4})\b""")
    private val GATE_REGEX = Regex("""\b(?:gate|بوابة)\s*[:#]?\s*([A-Z]?\d{1,3}[A-Z]?)\b""", RegexOption.IGNORE_CASE)
    private val TERMINAL_REGEX = Regex("""\b(?:terminal|تيرمينال|صالة)\s*[:#]?\s*([A-Z0-9]{1,3})\b""", RegexOption.IGNORE_CASE)

    fun parseFoodOrder(
        title: String,
        body: String,
        nowMs: Long = System.currentTimeMillis()
    ): ParsedFoodOrder? {
        val combined = "$title $body".trim()
        if (combined.isBlank()) return null
        val lower = combined.lowercase()

        val stage = when {
            containsAny(lower, "delivered", "enjoy your meal", "order completed", "تم التسليم", "تم توصيل", "بالهنا") ->
                FoodStage.DELIVERED
            containsAny(lower, "arriving", "at your door", "outside", "almost there", "وصل المندوب", "عند الباب", "على وشك الوصول") ->
                FoodStage.ARRIVING
            containsAny(lower, "on the way", "on its way", "picked up", "out for delivery", "heading to you", "driver", "courier", "في الطريق", "خرج للتوصيل", "المندوب في طريقه") ->
                FoodStage.ON_THE_WAY
            containsAny(lower, "preparing", "being prepared", "kitchen", "packing", "packing your", "جاري التحضير", "قيد التحضير", "يتم تجهيز") ->
                FoodStage.PREPARING
            containsAny(lower, "order confirmed", "confirmed", "accepted", "order placed", "order received", "تم تأكيد", "تم قبول الطلب", "تم استلام طلبك") ->
                FoodStage.CONFIRMED
            else -> return null
        }

        val etaMinutes = extractEtaMinutes(combined, nowMs)
        val etaEpochMs = etaMinutes?.let { nowMs + it * 60_000L }
        val summary = body.ifBlank { title }.take(140)
        return ParsedFoodOrder(stage = stage, etaEpochMs = etaEpochMs, etaMinutes = etaMinutes, summary = summary)
    }

    fun parsePackageUpdate(title: String, body: String): ParsedPackageUpdate? {
        val combined = "$title $body".trim()
        if (combined.isBlank()) return null
        val lower = combined.lowercase()

        val stage = when {
            containsAny(lower, "delivered", "left at", "handed to", "collected", "تم التسليم", "تم توصيل الشحنة") ->
                PackageStage.DELIVERED
            containsAny(lower, "ready for pickup", "ready for collection", "pickup locker", "جاهز للاستلام") ->
                PackageStage.READY_FOR_PICKUP
            containsAny(lower, "out for delivery", "arriving today", "with courier", "delivering today", "خارج للتوصيل", "سيصل اليوم", "مع المندوب") ->
                PackageStage.OUT_FOR_DELIVERY
            containsAny(lower, "shipped", "dispatched", "in transit", "shipment", "package", "parcel", "تم الشحن", "شحنتك") ->
                PackageStage.SHIPPED
            else -> return null
        }

        return ParsedPackageUpdate(stage = stage, summary = body.ifBlank { title }.take(140))
    }

    fun parseAirlineAlert(title: String, body: String): ParsedAirlineAlert? {
        val combined = "$title $body".trim()
        if (combined.isBlank()) return null
        val lower = combined.lowercase()
        val looksLikeFlight = containsAny(
            lower,
            "boarding", "gate", "flight", "delayed", "terminal", "check-in", "depart", "رحلة", "بوابة", "صعود"
        )
        if (!looksLikeFlight) return null

        val flightCode = FLIGHT_CODE_REGEX.find(combined)?.let { m ->
            "${m.groupValues[1]}${m.groupValues[2]}"
        }
        val gate = GATE_REGEX.find(combined)?.groupValues?.getOrNull(1)
        val terminal = TERMINAL_REGEX.find(combined)?.groupValues?.getOrNull(1)
        val status = when {
            containsAny(lower, "boarding", "صعود") -> "Boarding"
            containsAny(lower, "delayed", "تأخير") -> "Delayed"
            containsAny(lower, "cancelled", "canceled", "ملغاة") -> "Cancelled"
            containsAny(lower, "gate change", "new gate") -> "Gate Change"
            else -> "Flight Update"
        }
        return ParsedAirlineAlert(
            flightNumber = flightCode,
            gate = gate,
            terminal = terminal,
            status = status,
            summary = body.ifBlank { title }.take(140)
        )
    }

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
