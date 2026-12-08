package com.liveglance.app.core.di

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Process-wide one-shot snackbar/banner event bus shared by Activity-scoped and
 * NavBackStackEntry-scoped ViewModels. A [Channel] (not a StateFlow) guarantees that
 * repeated identical messages are each delivered exactly once.
 */
class AppBannerBus {
    private val channel = Channel<String>(Channel.BUFFERED)

    val events: Flow<String> = channel.receiveAsFlow()

    fun emit(message: String) {
        channel.trySend(message)
    }
}
