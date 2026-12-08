package com.liveglance.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.liveglance.app.core.data.TrackedFlightEntity
import com.liveglance.app.core.di.AppContainer
import com.liveglance.app.engine.travel.FlightTrackerEngine
import com.liveglance.app.ui.model.TrackedFlightUi
import com.liveglance.app.ui.model.toUi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

/** NavBackStackEntry-scoped ViewModel for [GlanceRoute.FlightTracker] (#16 Travel). */
class FlightTrackerViewModel(private val container: AppContainer) : ViewModel() {

    private val db = container.db
    private val io = container.dispatchers.io

    val flights: StateFlow<List<TrackedFlightUi>> = db.trackedFlightDao().observeAll()
        .map { rows -> rows.map { it.toUi() } }
        .stateIn(viewModelScope, WhileUiSubscribed, emptyList())

    /**
     * Adds a manual flight departing [departsInHours] from now (resolved against the injected
     * [java.time.Clock]) and lasting [durationHours] (at least 1h).
     */
    fun addManualFlight(
        flightNumber: String,
        origin: String,
        destination: String,
        departsInHours: Double,
        durationHours: Double,
        gate: String
    ) {
        val departureMs = container.clock.millis() + (departsInHours * HOUR_MS).toLong()
        val arrivalMs = departureMs + (durationHours * HOUR_MS).toLong()
        viewModelScope.launch(io) {
            db.trackedFlightDao().upsert(
                TrackedFlightEntity(
                    flightNumber = flightNumber.trim().uppercase(Locale.ROOT),
                    origin = origin.trim().uppercase(Locale.ROOT).ifBlank { "DEP" },
                    destination = destination.trim().uppercase(Locale.ROOT).ifBlank { "ARR" },
                    departureEpochMs = departureMs,
                    arrivalEpochMs = arrivalMs.coerceAtLeast(departureMs + HOUR_MS),
                    gate = gate.trim().uppercase(Locale.ROOT),
                    source = "MANUAL"
                )
            )
            FlightTrackerEngine.evaluateAndPublish(container.appContext, container.clock.millis(), container)
        }
    }

    fun removeFlight(id: Long) {
        viewModelScope.launch(io) {
            db.trackedFlightDao().deleteById(id)
            FlightTrackerEngine.evaluateAndPublish(container.appContext, container.clock.millis(), container)
        }
    }

    private companion object {
        const val HOUR_MS = 3_600_000L
    }
}
