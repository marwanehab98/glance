// Canvas badge geometry (px offsets, radii, alpha) and match-clock minute tables.
@file:Suppress("MagicNumber")

package com.liveglance.app.engine.sports

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.LruCache
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import com.liveglance.app.core.network.HttpClient
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * Fetches & caches ESPN team crests over HTTPS and renders transparent edge-to-edge
 * team logos for Android Live Update ProgressStyle start/end slots and largeIcon badges.
 */
object SportsBadgeRenderer {
    private const val SINGLE_SIZE_PX = 128
    private const val DUAL_SIZE_PX = 192
    private const val MAX_LOGO_BYTES = 2 * 1024 * 1024 // 2 MB download cap
    private const val LOGO_CACHE_KB = 4 * 1024 // 4 MB memory cap

    private val logoCache = object : LruCache<String, Bitmap>(LOGO_CACHE_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    fun renderTeamCrest(
        logoUrl: String,
        abbr: String,
        colorHex: String,
        fallbackColor: Int = 0xFF2B60F0.toInt(),
        client: OkHttpClient = HttpClient.okHttp
    ): Bitmap {
        val logo = fetchLogo(logoUrl, client)
        return renderSingleCrestBitmap(
            abbr = abbr,
            logo = logo,
            clubColor = parseClubColor(colorHex, fallbackColor)
        )
    }

    internal fun renderSingleCrestBitmap(
        abbr: String,
        logo: Bitmap?,
        clubColor: Int
    ): Bitmap {
        val out = createBitmap(SINGLE_SIZE_PX, SINGLE_SIZE_PX)
        val canvas = Canvas(out)
        val size = SINGLE_SIZE_PX.toFloat()
        val center = size / 2f

        if (logo != null) {
            // Draw the transparent PNG crest edge-to-edge with zero white circle background
            val trimmed = trimTransparentBounds(logo)
            val srcW = trimmed.width().coerceAtLeast(1).toFloat()
            val srcH = trimmed.height().coerceAtLeast(1).toFloat()
            val scale = minOf(size / srcW, size / srcH)
            val drawW = srcW * scale
            val drawH = srcH * scale
            val dst = RectF(center - drawW / 2f, center - drawH / 2f, center + drawW / 2f, center + drawH / 2f)
            val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(logo, trimmed, dst, bmpPaint)
        } else {
            // Club-colored monogram fallback only when offline or crest unavailable
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = clubColor }
            canvas.drawCircle(center, center, center - 2f, bgPaint)

            val label = abbr.take(3).uppercase(Locale.ROOT).ifBlank { "?" }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = contrastTextColor(clubColor)
                textSize = if (label.length >= 3) 34f else 40f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val fm = textPaint.fontMetrics
            val baseline = center - (fm.ascent + fm.descent) / 2f
            canvas.drawText(label, center, baseline, textPaint)
        }
        return out
    }

    fun renderMatchBadge(
        match: MatchSnapshot,
        client: OkHttpClient = HttpClient.okHttp
    ): Bitmap {
        val homeLogo = fetchLogo(match.homeLogoUrl, client)
        val awayLogo = fetchLogo(match.awayLogoUrl, client)
        return compositeDualCrest(
            homeAbbr = match.homeAbbr,
            awayAbbr = match.awayAbbr,
            homeLogo = homeLogo,
            awayLogo = awayLogo,
            homeColor = parseClubColor(match.homeColorHex, 0xFF2B60F0.toInt()),
            awayColor = parseClubColor(match.awayColorHex, 0xFFE53935.toInt())
        )
    }

    internal fun compositePreRenderedCrests(
        homeCrest: Bitmap,
        awayCrest: Bitmap
    ): Bitmap {
        val out = createBitmap(DUAL_SIZE_PX, DUAL_SIZE_PX)
        val canvas = Canvas(out)
        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(homeCrest, null, RectF(0f, 4f, 114f, 118f), bmpPaint)
        canvas.drawBitmap(awayCrest, null, RectF(78f, 74f, 192f, 188f), bmpPaint)
        return out
    }

    internal fun compositeDualCrest(
        homeAbbr: String,
        awayAbbr: String,
        homeLogo: Bitmap?,
        awayLogo: Bitmap?,
        homeColor: Int,
        awayColor: Int
    ): Bitmap {
        val homeSingle = renderSingleCrestBitmap(homeAbbr, homeLogo, homeColor)
        val awaySingle = renderSingleCrestBitmap(awayAbbr, awayLogo, awayColor)
        return try {
            compositePreRenderedCrests(homeSingle, awaySingle)
        } finally {
            homeSingle.recycle()
            awaySingle.recycle()
        }
    }

    /**
     * Crops away invisible transparent margin around ESPN PNG crests so every logo
     * renders at maximum visual size inside Android's notification icon slots.
     */
    private fun trimTransparentBounds(bitmap: Bitmap): Rect {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return Rect(0, 0, w, h)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val rowOffset = y * w
            for (x in 0 until w) {
                if ((pixels[rowOffset + x] ushr 24) > 12) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        return if (maxX >= minX && maxY >= minY) {
            Rect(minX, minY, maxX + 1, maxY + 1)
        } else {
            Rect(0, 0, w, h)
        }
    }

    @Suppress("CyclomaticComplexMethod")
    fun estimateMatchProgress(state: String, shortDetail: String): Int {
        if (state == "pre") return 5
        if (state == "post") return 100
        val upper = shortDetail.uppercase(Locale.ROOT)
        if (upper.contains("HT") || upper.contains("HALF")) return 50
        if (upper.contains("FT") || upper.contains("FINAL")) return 100
        // Soccer minute format: "67'", "45+2'", "90+4'"
        val minMatch = Regex("""(\d{1,3})\s*(?:\+\s*(\d{1,2}))?'""").find(shortDetail)
        if (minMatch != null) {
            val baseMin = minMatch.groupValues[1].toIntOrNull() ?: 45
            val added = minMatch.groupValues[2].toIntOrNull() ?: 0
            return (((baseMin + added).toFloat() / 90f) * 100f).toInt().coerceIn(5, 98)
        }
        return when {
            upper.contains("1ST") || upper.contains("Q1") -> 18
            upper.contains("2ND") || upper.contains("Q2") -> 42
            upper.contains("3RD") || upper.contains("Q3") -> 68
            upper.contains("4TH") || upper.contains("Q4") -> 88
            upper.contains("OT") -> 96
            else -> 50
        }
    }

    fun readableSegmentColor(hex: String, fallback: Int): Int {
        val parsed = parseClubColor(hex, fallback)
        val luminance = (0.299 * Color.red(parsed) + 0.587 * Color.green(parsed) + 0.114 * Color.blue(parsed)) / 255.0
        return if (luminance > 0.88 || luminance < 0.12) fallback else parsed
    }

    @Suppress("ReturnCount")
    private fun fetchLogo(url: String, client: OkHttpClient): Bitmap? {
        if (url.isBlank() || !url.startsWith("https://")) return null
        logoCache.get(url)?.let { return it }
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "image/*")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val contentLength = resp.body.contentLength()
                if (contentLength > MAX_LOGO_BYTES) return null
                val bytes = readBoundedBytes(resp.body.byteStream(), MAX_LOGO_BYTES) ?: return null
                if (bytes.isEmpty()) return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 256 && bounds.outHeight / sample > 256) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.also { bmp ->
                    logoCache.put(url, bmp)
                }
            }
        }.getOrNull()
    }

    private fun readBoundedBytes(stream: java.io.InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        stream.use { input ->
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                total += read
                if (total > maxBytes) return null
                out.write(buf, 0, read)
            }
        }
        return out.toByteArray()
    }

    internal fun parseClubColor(hex: String, fallback: Int): Int {
        val cleaned = hex.trim().removePrefix("#")
        if (cleaned.length != 6) return fallback
        return runCatching { "#$cleaned".toColorInt() }.getOrDefault(fallback)
    }

    private fun contrastTextColor(bg: Int): Int {
        val luminance = (0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg)) / 255.0
        return if (luminance > 0.62) 0xFF141722.toInt() else Color.WHITE
    }
}
