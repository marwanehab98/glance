package com.liveglance.app.core.liveupdate

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.DismissedAlertEntity
import com.liveglance.app.engine.device.FlashlightController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LiveUpdateActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        scope.launch {
            try {
                when (intent.action) {
                    ACTION_DISMISS -> {
                        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
                        val dedupKey = intent.getStringExtra(EXTRA_DEDUP_KEY)
                        val cooldownMs = intent.getLongExtra(EXTRA_COOLDOWN_MS, 2 * 60 * 60 * 1000L)
                        if (notificationId >= 0) {
                            context.getSystemService(NotificationManager::class.java)
                                .cancel(notificationId)
                            val db = AppDatabase.getInstance(context)
                            db.activityLogDao().markInactiveByNotificationId(notificationId)
                            if (!dedupKey.isNullOrBlank() && cooldownMs > 0L) {
                                val now = System.currentTimeMillis()
                                db.dismissedAlertDao().upsert(
                                    DismissedAlertEntity(
                                        dedupKey = dedupKey,
                                        dismissedAtMs = now,
                                        expiresAtMs = now + cooldownMs
                                    )
                                )
                            }
                        }
                    }

                    ACTION_TORCH_OFF -> {
                        FlashlightController.turnOff(context)
                    }

                    ACTION_TORCH_TOGGLE_STRENGTH -> {
                        FlashlightController.toggleStrength(context)
                    }

                    ACTION_TORCH_DIM -> {
                        FlashlightController.stepStrength(context, direction = -1)
                    }

                    ACTION_TORCH_BRIGHTEN -> {
                        FlashlightController.stepStrength(context, direction = +1)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_DISMISS = "com.liveglance.app.ACTION_DISMISS"
        const val ACTION_TORCH_OFF = "com.liveglance.app.ACTION_TORCH_OFF"
        const val ACTION_TORCH_TOGGLE_STRENGTH = "com.liveglance.app.ACTION_TORCH_TOGGLE_STRENGTH"
        const val ACTION_TORCH_DIM = "com.liveglance.app.ACTION_TORCH_DIM"
        const val ACTION_TORCH_BRIGHTEN = "com.liveglance.app.ACTION_TORCH_BRIGHTEN"

        const val EXTRA_NOTIFICATION_ID = "notification_id"
        const val EXTRA_DEDUP_KEY = "dedup_key"
        const val EXTRA_COOLDOWN_MS = "cooldown_ms"
    }
}
