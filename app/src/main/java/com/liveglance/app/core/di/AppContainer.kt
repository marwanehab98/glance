package com.liveglance.app.core.di

import android.content.Context
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import com.liveglance.app.engine.ai.NotificationRuleCache
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.time.Clock

data class AppDispatchers(
    val io: CoroutineDispatcher = Dispatchers.IO,
    val default: CoroutineDispatcher = Dispatchers.Default,
    val main: CoroutineDispatcher = Dispatchers.Main
)

/**
 * Process-wide manual dependency graph. Every Activity, ViewModel, Worker, Receiver, Service
 * and engine resolves its collaborators from the single instance owned by `LiveGlanceApp`.
 */
class AppContainer(
    context: Context,
    val dispatchers: AppDispatchers = AppDispatchers(),
    val clock: Clock = Clock.systemDefaultZone(),
    val db: AppDatabase = AppDatabase.getInstance(context.applicationContext),
    val preferencesStore: PreferencesStore = PreferencesStore(context.applicationContext),
    val publisher: LiveUpdatePublisher = LiveUpdatePublisher(
        context = context.applicationContext,
        db = db,
        ioDispatcher = dispatchers.io
    ),
    val bannerBus: AppBannerBus = AppBannerBus()
) {
    val appContext: Context = context.applicationContext

    /** Shared in-memory compiled learned-rule cache used by the listener, classifier and ViewModels. */
    val ruleCache: NotificationRuleCache = NotificationRuleCache(db.notificationRuleDao(), clock)

    val workerFactory: LiveGlanceWorkerFactory by lazy { LiveGlanceWorkerFactory(this) }
}
