package com.liveglance.app.ui.screens

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.liveglance.app.R
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.ExpressiveSectionLabel
import com.liveglance.app.ui.components.GlanceIcons
import com.liveglance.app.ui.components.GroupPosition
import com.liveglance.app.ui.components.groupPositionFor
import com.liveglance.app.ui.model.TrackedFlightUi
import com.liveglance.app.ui.theme.glanceCardBackground
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MAX_DEPARTURE_HOURS = 8760.0
private const val MAX_DURATION_HOURS = 24.0

/** Saveable (enum → Bundle) manual-flight form validation error. */
private enum class FlightFormError(@param:StringRes val messageRes: Int) {
    MISSING_NUMBER(R.string.flights_error_number),
    INVALID_DEPARTURE(R.string.flights_error_departure),
    INVALID_DURATION(R.string.flights_error_duration)
}

@Composable
fun FlightTrackerScreen(
    flights: List<TrackedFlightUi>,
    onAddFlight: (
        flightNumber: String,
        origin: String,
        destination: String,
        departsInHours: Double,
        durationHours: Double,
        gate: String
    ) -> Unit,
    onRemoveFlight: (Long) -> Unit,
    onOpenAirlineApps: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var flightNo by rememberSaveable { mutableStateOf("") }
    var origin by rememberSaveable { mutableStateOf("") }
    var dest by rememberSaveable { mutableStateOf("") }
    var gate by rememberSaveable { mutableStateOf("") }
    var hoursFromNow by rememberSaveable { mutableStateOf("2") }
    var durationHours by rememberSaveable { mutableStateOf("3") }
    var formError by rememberSaveable { mutableStateOf<FlightFormError?>(null) }

    val dateFmt = remember { SimpleDateFormat("MMM d", Locale.getDefault()) }
    val timeFmt = remember(context) { DateFormat.getTimeFormat(context) }

    PredictiveBackDetailScaffold(title = stringResource(R.string.flights_title), onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item(key = "manual_form", contentType = "form") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = glanceCardBackground(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.flights_form_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = flightNo,
                                onValueChange = {
                                    flightNo = it
                                    formError = null
                                },
                                label = { Text(stringResource(R.string.flights_field_number)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = gate,
                                onValueChange = { gate = it },
                                label = { Text(stringResource(R.string.flights_field_gate)) },
                                singleLine = true,
                                modifier = Modifier.weight(0.7f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = origin,
                                onValueChange = { origin = it },
                                label = { Text(stringResource(R.string.flights_field_from)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = dest,
                                onValueChange = { dest = it },
                                label = { Text(stringResource(R.string.flights_field_to)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = hoursFromNow,
                                onValueChange = {
                                    hoursFromNow = it
                                    formError = null
                                },
                                label = { Text(stringResource(R.string.flights_field_departs)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = durationHours,
                                onValueChange = {
                                    durationHours = it
                                    formError = null
                                },
                                label = { Text(stringResource(R.string.flights_field_duration)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        formError?.let { error ->
                            Text(
                                text = stringResource(error.messageRes),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Button(
                            onClick = {
                                val depHrs = hoursFromNow.toDoubleOrNull()
                                val durHrs = durationHours.toDoubleOrNull()
                                when {
                                    flightNo.isBlank() -> formError = FlightFormError.MISSING_NUMBER
                                    depHrs == null || !depHrs.isFinite() || depHrs !in 0.0..MAX_DEPARTURE_HOURS ->
                                        formError = FlightFormError.INVALID_DEPARTURE
                                    durHrs == null || !durHrs.isFinite() || durHrs <= 0.0 || durHrs > MAX_DURATION_HOURS ->
                                        formError = FlightFormError.INVALID_DURATION
                                    else -> {
                                        onAddFlight(flightNo, origin, dest, depHrs, durHrs, gate)
                                        flightNo = ""
                                        origin = ""
                                        dest = ""
                                        gate = ""
                                        formError = null
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.flights_add_button))
                        }
                    }
                }
            }

            item(key = "airline_apps", contentType = "row") {
                ExpressiveGroupedRow(
                    position = GroupPosition.SINGLE,
                    title = stringResource(R.string.flights_airline_title),
                    subtitle = stringResource(R.string.flights_airline_subtitle),
                    icon = GlanceIcons.Apps,
                    useTertiaryBadge = true,
                    onClick = onOpenAirlineApps
                )
            }

            item(key = "sec_flights", contentType = "section_label") {
                ExpressiveSectionLabel(stringResource(R.string.flights_tracked_header, flights.size))
            }
            if (flights.isEmpty()) {
                item(key = "empty_flights", contentType = "empty") {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = stringResource(R.string.flights_empty_title),
                        subtitle = stringResource(R.string.flights_empty_subtitle),
                        icon = GlanceIcons.Flight
                    )
                }
            } else {
                items(
                    count = flights.size,
                    key = { flights[it].id },
                    contentType = { "flight_row" }
                ) { idx ->
                    val f = flights[idx]
                    val depDate = Date(f.departureEpochMs)
                    val subtitle = if (f.gate.isNotBlank()) {
                        stringResource(R.string.flights_row_subtitle_gate, dateFmt.format(depDate), timeFmt.format(depDate), f.source, f.gate)
                    } else {
                        stringResource(R.string.flights_row_subtitle, dateFmt.format(depDate), timeFmt.format(depDate), f.source)
                    }
                    ExpressiveGroupedRow(
                        position = groupPositionFor(idx, flights.size),
                        title = stringResource(R.string.flights_route_title, f.flightNumber, f.origin, f.destination),
                        subtitle = subtitle,
                        icon = GlanceIcons.Flight,
                        trailing = {
                            IconButton(onClick = { onRemoveFlight(f.id) }) {
                                Icon(GlanceIcons.DeleteOutline, contentDescription = stringResource(R.string.action_remove))
                            }
                        }
                    )
                }
            }
        }
    }
}
