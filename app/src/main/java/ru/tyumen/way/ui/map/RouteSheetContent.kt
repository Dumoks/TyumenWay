package ru.tyumen.way.ui.map

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Accessible
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.delay
import ru.tyumen.way.R
import ru.tyumen.way.data.local.ExtraTrip
import ru.tyumen.way.data.local.RouteEntity
import ru.tyumen.way.data.local.RouteStopWithStop
import ru.tyumen.way.domain.DepartureCalculator
import ru.tyumen.way.domain.ResolvedScheduleEntry
import ru.tyumen.way.domain.live.LiveFeed
import ru.tyumen.way.domain.live.RouteLiveData
import ru.tyumen.way.domain.live.StopArrivalPrediction
import ru.tyumen.way.domain.live.predictionsForStop
import ru.tyumen.way.ui.components.IconCircle
import ru.tyumen.way.ui.components.LabelPill
import ru.tyumen.way.ui.components.RouteNumberBadge
import ru.tyumen.way.ui.components.displayName
import ru.tyumen.way.util.DateText
import ru.tyumen.way.util.NumberText

/**
 * Содержимое шторки маршрута:
 *  - шапка с номером, названием и кнопкой закрытия;
 *  - SingleChoiceSegmentedButtonRow для переключения прямого/обратного направления;
 *  - выбор даты («Сегодня», «Завтра», «Выбрать дату» через DatePickerDialog);
 *  - список остановок направления с подсветкой выбранной и отметкой исходной остановки;
 *  - выбранная остановка: живой прогноз (онлайн) и точное расписание из Room.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RouteSheetContent(
    card: RouteCardState,
    today: LocalDate,
    nowMinutes: Int,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onDirectionSelected: (Int) -> Unit,
    onDateSelected: (LocalDate) -> Unit,
    onOpenDatePicker: () -> Unit,
    onStopSelected: (RouteStopSelection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isToday = card.date == today
    val isTomorrow = card.date == today.plusDays(1)
    val isCustomDate = !isToday && !isTomorrow

    val selectedStop = card.selectedStop
    val liveRoute: RouteLiveData? = (card.live as? LiveFeed.Online)?.value
    val livePredictions = remember(liveRoute, selectedStop?.stopId) {
        if (liveRoute != null && selectedStop != null) {
            liveRoute.predictionsForStop(selectedStop.stopId).take(MAX_LIVE_TILES)
        } else {
            emptyList()
        }
    }
    val roomUpcoming = remember(card.scheduleEntry?.allDepartureTimes, nowMinutes, isToday) {
        if (isToday && card.scheduleEntry != null) {
            DepartureCalculator.upcoming(card.scheduleEntry.allDepartureTimes, nowMinutes, limit = 3)
        } else {
            emptyList()
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // -----------------------------------------------------------------
        // Шапка: маршрут, направление, дата
        // -----------------------------------------------------------------
        item(key = "route_header") {
            Column {
                val route = card.route
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (route != null) {
                        RouteNumberBadge(
                            number = route.number,
                            type = route.type,
                            large = true,
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        if (route == null) {
                            Text(
                                text = stringResource(R.string.route_sheet_loading),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        } else {
                            Text(
                                text = route.type.displayName(),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (route.kind.isNotBlank()) {
                                Text(
                                    text = route.kind,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (card.refreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else {
                        MapAction(Icons.Rounded.Refresh, stringResource(R.string.route_refresh_now), onRefresh)
                    }
                    MapAction(Icons.Rounded.Close, stringResource(R.string.map_action_close_sheet), onClose)
                }

                if (route != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = route.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (selectedStop != null) {
                    Spacer(Modifier.height(12.dp))
                    val next = livePredictions.firstOrNull().takeIf { isToday }
                    val scheduled = roomUpcoming.firstOrNull()?.time.takeUnless { card.scheduleLoading }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.62f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selectedStop.stopName,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (next == null && scheduled != null) {
                                    Text(
                                        text = stringResource(R.string.forecast_schedule_prefix, scheduled),
                                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            if (next != null) {
                                Spacer(Modifier.width(8.dp))
                                AnimatedContent(next, label = "route_next") { prediction ->
                                    LiveForecastPill(prediction)
                                }
                            }
                        }
                    }
                }
                if (route != null) {
                    val headsign = if (card.direction == 0) route.direction0Name else route.direction1Name
                    if (headsign.isNotBlank() && headsign.trim() != route.name.trim()) {
                        Spacer(Modifier.height(6.dp))
                        AnimatedContent(headsign, label = "direction") { name ->
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val fallback0 = stringResource(R.string.route_direction_outbound)
                    val fallback1 = stringResource(R.string.route_direction_inbound)
                    val destinations = listOf(
                        directionDestination(
                            route = route,
                            direction = 0,
                            currentDirection = card.direction,
                            currentPrimaryStops = card.primaryStops,
                            fallback = fallback0,
                        ),
                        directionDestination(
                            route = route,
                            direction = 1,
                            currentDirection = card.direction,
                            currentPrimaryStops = card.primaryStops,
                            fallback = fallback1,
                        ),
                    )
                    destinations.forEachIndexed { index, label ->
                        SegmentedButton(
                            selected = card.direction == index,
                            onClick = { onDirectionSelected(index) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = destinations.size),
                            icon = {},
                            contentPadding = PaddingValues(horizontal = 5.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = isToday,
                        onClick = { onDateSelected(today) },
                        label = { Text(text = stringResource(R.string.label_today), maxLines = 1) },
                    )
                    FilterChip(
                        selected = isTomorrow,
                        onClick = { onDateSelected(today.plusDays(1)) },
                        label = { Text(text = stringResource(R.string.label_tomorrow), maxLines = 1) },
                    )
                    FilterChip(
                        selected = isCustomDate,
                        onClick = onOpenDatePicker,
                        label = {
                            Text(
                                text = if (isCustomDate) {
                                    DateText.formatDayMonthShort(card.date)
                                } else {
                                    stringResource(R.string.route_date_pick)
                                },
                                maxLines = 1,
                            )
                        },
                    )
                }

                LiveStatusBanner(
                    live = card.live,
                    modifier = Modifier.padding(top = 6.dp),
                )

                if (card.live is LiveFeed.Online) {
                    val vehiclesCount = liveRoute?.vehicles?.size ?: 0
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveDot()
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = if (vehiclesCount > 0) {
                                stringResource(R.string.route_live_vehicles, NumberText.format(vehiclesCount))
                            } else {
                                stringResource(R.string.route_live_vehicles_none)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // -----------------------------------------------------------------
        // Список остановок направления
        // -----------------------------------------------------------------
        item(key = "route_stops_header") {
            MapSectionTitle(
                text = stringResource(R.string.route_stops_title),
                modifier = Modifier.padding(top = 4.dp),
                trailing = if (card.primaryStops.isNotEmpty()) {
                    {
                        CountBadge(
                            text = pluralStringResource(
                                R.plurals.stops_count,
                                card.primaryStops.size,
                                NumberText.format(card.primaryStops.size),
                            ),
                        )
                    }
                } else {
                    null
                },
            )
        }

        item(key = "route_stops_list") {
            RouteStopsRow(
                card = card,
                onStopSelected = onStopSelected,
            )
        }

        // -----------------------------------------------------------------
        // Выбранная остановка: онлайн-прогноз и расписание из Room
        // -----------------------------------------------------------------
        item(key = "selected_stop_card") {
            SelectedStopCard(
                card = card,
                isToday = isToday,
                livePredictions = livePredictions,
                roomUpcomingTimes = roomUpcoming.map { it.time },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectedStopCard(
    card: RouteCardState,
    isToday: Boolean,
    livePredictions: List<StopArrivalPrediction>,
    roomUpcomingTimes: List<String>,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().animateContentSize(tween(240)),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.62f),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (card.loading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.route_sheet_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@Column
            }

            val stop = card.selectedStop
            if (stop == null) {
                Text(
                    text = stringResource(R.string.route_no_stops),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            Row(verticalAlignment = Alignment.Top) {
                IconCircle(
                    icon = Icons.Rounded.Schedule,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    size = 40.dp,
                    iconSize = 20.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stop.stopName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (stop.stopStreet.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stop.stopStreet,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val position = card.primaryStops.indexOfFirst { sameStop(it, stop) }
                    if (position >= 0) {
                        Spacer(Modifier.height(4.dp))
                        LabelPill(
                            text = stringResource(R.string.stop_route_pos, NumberText.format(position + 1)),
                        )
                    }
                }
            }

            // Онлайн-прогноз для выбранной остановки (только на сегодня).
            if (isToday && livePredictions.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LiveDot()
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = stringResource(R.string.route_live_forecast_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    livePredictions.forEachIndexed { index, prediction ->
                        LiveArrivalTile(prediction = prediction, first = index == 0)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(12.dp))

            // Точное расписание из Room на выбранную дату.
            val entry = card.scheduleEntry
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.route_room_schedule_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val serverSource = card.refreshedFromServer
                        Icon(
                            imageVector = if (serverSource) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = if (serverSource) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(
                                if (serverSource) {
                                    R.string.route_schedule_source_server
                                } else {
                                    R.string.route_schedule_source_offline
                                },
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (serverSource) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!card.scheduleLoading && entry != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = pluralStringResource(
                            R.plurals.departures_count,
                            entry.allDepartureTimes.size,
                            NumberText.format(entry.allDepartureTimes.size),
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            when {
                card.scheduleLoading -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.route_stop_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                entry == null -> {
                    Text(
                        text = stringResource(R.string.stop_schedule_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.stop_schedule_empty_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> {
                    ScheduleEntryDetails(
                        entry = entry,
                        usesWeekdayFallback = card.schedule?.usesWeekdayFallback == true,
                        isToday = isToday,
                        roomUpcomingTimes = roomUpcomingTimes,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleEntryDetails(
    entry: ResolvedScheduleEntry,
    usesWeekdayFallback: Boolean,
    isToday: Boolean,
    roomUpcomingTimes: List<String>,
) {
    if (usesWeekdayFallback) {
        WeekdayFallbackBanner()
        Spacer(Modifier.height(10.dp))
    }

    if (isToday) {
        Text(
            text = stringResource(R.string.route_room_upcoming_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (roomUpcomingTimes.isNotEmpty()) {
                roomUpcomingTimes.joinToString(separator = " · ")
            } else {
                stringResource(R.string.stop_upcoming_none)
            },
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(12.dp))
    }

    if (entry.allDepartureTimes.isEmpty()) {
        Text(
            text = stringResource(R.string.stop_schedule_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        entry.allDepartureTimes.forEach { time ->
            ScheduleTimeChip(
                time = time,
                lowFloor = time in entry.lowFloorTimes,
            )
        }
    }

    if (entry.lowFloorTimes.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Accessible,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.stop_low_floor_legend),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (entry.shortTripTimes.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(
                R.string.stop_short_trips_note,
                entry.shortTripTimes.joinToString(separator = ", "),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (entry.extraTrips.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        ExtraTripsSection(extraTrips = entry.extraTrips)
    }
}

@Composable
private fun ExtraTripsSection(extraTrips: List<ExtraTrip>) {
    Column {
        Text(
            text = stringResource(R.string.stop_extra_trips_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            extraTrips.forEach { trip ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(
                            text = trip.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = trip.times.joinToString(separator = ", "),
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RouteStopsRow(
    card: RouteCardState,
    onStopSelected: (RouteStopSelection) -> Unit,
) {
    val stops = remember(card.primaryStops, card.selectedStop) {
        val selected = card.selectedStop
        if (selected != null && card.primaryStops.none { sameStop(it, selected) }) {
            card.primaryStops + selected
        } else {
            card.primaryStops
        }
    }
    if (stops.isEmpty()) {
        Text(
            text = if (card.loading) stringResource(R.string.label_loading) else stringResource(R.string.route_no_stops),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        return
    }

    val listState = rememberLazyListState()
    val selected = card.selectedStop
    val selectedIndex = remember(stops, selected) {
        if (selected == null) -1 else stops.indexOfFirst { sameStop(it, selected) }
    }
    LaunchedEffect(selectedIndex, stops.size) {
        if (selectedIndex >= 0) {
            delay(80)
            val target = (selectedIndex - 1).coerceAtLeast(0)
            runCatching { listState.animateScrollToItem(target) }
        }
    }

    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(
            count = stops.size,
            key = { index ->
                val stop = stops[index]
                "route-stop-${stop.stopId}-${stop.stopIndex}-${stop.isPrimary}-$index"
            },
        ) { index ->
            val stop = stops[index]
            val isSelected = selected != null && sameStop(stop, selected)
            val isOrigin = stop.stopId == card.originStopId
            val selection = RouteStopSelection(
                stopId = stop.stopId,
                stopIndex = stop.stopIndex,
                isPrimary = stop.isPrimary,
            )
            val shape = RoundedCornerShape(20.dp)
            val fill by animateColorAsState(
                if (isSelected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.86f),
                label = "stop_selection",
            )
            Surface(
                onClick = { onStopSelected(selection) },
                modifier = Modifier
                    .width(154.dp)
                    .heightIn(min = 84.dp)
                    .semantics { this.selected = isSelected },
                shape = shape,
                color = fill,
                contentColor = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                border = BorderStroke(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    },
                ),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = (index + 1).toString(),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        if (isOrigin) {
                            Spacer(Modifier.width(6.dp))
                            LabelPill(
                                text = stringResource(R.string.route_stop_origin_badge),
                                containerColor = if (isSelected) {
                                    MaterialTheme.colorScheme.surface
                                } else {
                                    MaterialTheme.colorScheme.tertiaryContainer
                                },
                                contentColor = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stop.stopName,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun sameStop(a: RouteStopWithStop, b: RouteStopWithStop): Boolean =
    a.stopId == b.stopId && a.stopIndex == b.stopIndex && a.isPrimary == b.isPrimary

/**
 * Возвращает название конечной остановки направления (например, «ЖК "Апрель"»).
 * Для текущего направления название берётся из последней основной остановки,
 * для соседнего — из строки заголовка вида «Откуда → Куда».
 */
private fun directionDestination(
    route: RouteEntity?,
    direction: Int,
    currentDirection: Int,
    currentPrimaryStops: List<RouteStopWithStop>,
    fallback: String,
): String {
    val headsign = when (direction) {
        0 -> route?.direction0Name.orEmpty()
        else -> route?.direction1Name.orEmpty()
    }.trim()
    val fromHeadsign = if (headsign.contains("→")) {
        headsign.substringAfterLast("→").trim()
    } else {
        ""
    }
    if (fromHeadsign.isNotBlank()) return fromHeadsign

    if (direction == currentDirection) {
        val lastStop = currentPrimaryStops.lastOrNull { it.isPrimary }?.stopName?.trim()
            ?: currentPrimaryStops.lastOrNull()?.stopName?.trim()
        if (!lastStop.isNullOrBlank()) return lastStop
    }

    if (headsign.isNotBlank()) return headsign

    val routeName = route?.name.orEmpty().trim()
    if (routeName.contains("→")) {
        val lastPart = routeName.substringAfterLast("→").trim()
        if (lastPart.isNotBlank()) return lastPart
    }
    return routeName.ifBlank { fallback }
}

private const val MAX_LIVE_TILES: Int = 4
