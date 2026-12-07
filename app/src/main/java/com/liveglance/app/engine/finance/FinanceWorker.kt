package com.liveglance.app.engine.finance

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.liveupdate.LiveMetricItem
import com.liveglance.app.core.liveupdate.LiveMetricValue
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.core.liveupdate.LiveUpdateRequest
import com.liveglance.app.core.liveupdate.LiveUpdateTemplate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlin.math.abs

class FinanceWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = PreferencesStore(applicationContext).currentSettings()
        if (!settings.isEnabled(FeatureModule.FINANCE)) return@withContext Result.success()

        val db = AppDatabase.getInstance(applicationContext)
        val watchlist = db.financeTickerDao().getAll()
        if (watchlist.isEmpty()) return@withContext Result.success()

        val baseUrl = inputData.getString(KEY_YAHOO_BASE_URL) ?: YahooFinanceClient.DEFAULT_BASE_URL
        val quotes = watchlist.mapNotNull { entity ->
            val q = YahooFinanceClient.fetchQuote(entity.symbol, baseUrl = baseUrl)
            if (q != null) {
                db.financeTickerDao().upsert(
                    entity.copy(
                        displayName = q.displayName,
                        lastPrice = q.price,
                        lastChangePercent = q.changePercent,
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                )
            }
            q
        }
        if (quotes.isEmpty()) return@withContext Result.success()

        val publisher = LiveUpdatePublisher(applicationContext, db)
        val threshold = settings.financeMoveThresholdPercent
        val bigMovers = quotes.filter { abs(it.changePercent) >= threshold }
            .sortedByDescending { abs(it.changePercent) }

        val localHour = inputData.getInt(KEY_OVERRIDE_HOUR, LocalTime.now().hour)
        val isMarketCloseWindow = localHour in 16..18 || inputData.getBoolean(KEY_FORCE_CLOSE_SUMMARY, false)
        val dateKey = LocalDate.now().toString()

        when {
            bigMovers.isNotEmpty() -> {
                val top = bigMovers.first()
                val sign = if (top.changePercent >= 0) "+" else ""
                val pctStr = String.format(Locale.US, "%s%.1f%%", sign, top.changePercent)
                val metrics = bigMovers.take(3).map { q ->
                    val s = if (q.changePercent >= 0) "+" else ""
                    LiveMetricItem(
                        label = q.symbol.take(10),
                        value = LiveMetricValue.TextVal(String.format(Locale.US, "%s%.1f%%", s, q.changePercent))
                    )
                }
                publisher.publish(
                    LiveUpdateRequest(
                        module = FeatureModule.FINANCE,
                        dedupKey = "fin_move_${dateKey}_${top.symbol}_${(top.changePercent).toInt()}",
                        title = "${top.symbol} moved $pctStr",
                        subText = "Price alert",
                        shortChipText = pctStr.take(7),
                        template = LiveUpdateTemplate.Metric(metrics = metrics, criticalIndex = 0),
                        dismissCooldownMs = 4 * 60 * 60 * 1000L
                    )
                )
            }

            isMarketCloseWindow -> {
                val top3 = quotes.sortedByDescending { abs(it.changePercent) }.take(3)
                val lead = top3.first()
                val sign = if (lead.changePercent >= 0) "+" else ""
                val chip = String.format(Locale.US, "%s%.1f%%", sign, lead.changePercent).take(7)
                val metrics = top3.map { q ->
                    val s = if (q.changePercent >= 0) "+" else ""
                    LiveMetricItem(
                        label = q.symbol.take(10),
                        value = LiveMetricValue.TextVal(String.format(Locale.US, "%s%.1f%%", s, q.changePercent))
                    )
                }
                publisher.publish(
                    LiveUpdateRequest(
                        module = FeatureModule.FINANCE,
                        dedupKey = "fin_close_$dateKey",
                        title = "Market close summary",
                        shortChipText = chip,
                        template = LiveUpdateTemplate.Metric(metrics = metrics, criticalIndex = 0),
                        dismissCooldownMs = 12 * 60 * 60 * 1000L
                    )
                )
            }
        }

        Result.success()
    }

    companion object {
        const val KEY_YAHOO_BASE_URL = "yahoo_base_url"
        const val KEY_OVERRIDE_HOUR = "override_hour"
        const val KEY_FORCE_CLOSE_SUMMARY = "force_close_summary"
    }
}
