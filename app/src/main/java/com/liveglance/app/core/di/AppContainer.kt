package com.liveglance.app.core.di

import android.content.Context
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.liveupdate.LiveUpdatePublisher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.time.Clock

data class AppDispatchers(
    val io: CoroutineDispatcher = Dispatchers.IO,
    val default: CoroutineDispatcher = Dispatchers.Default,
    val main: CoroutineDispatcher = Dispatchers.Main
)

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
    )
) {
    val appContext: Context = context.applicationContext
}
