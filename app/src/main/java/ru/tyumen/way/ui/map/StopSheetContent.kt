package ru.tyumen.way.ui.map

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.tyumen.way.R
import ru.tyumen.way.data.local.RouteAtStop
import ru.tyumen.way.domain.DepartureCalculator
import ru.tyumen.way.domain.ScheduleEntryKey
import ru.tyumen.way.domain.StopSchedule
import ru.tyumen.way.domain.UpcomingDeparture
import ru.tyumen.way.domain.live.LiveFeed
import ru.tyumen.way.domain.live.StopArrivalPrediction
import ru.tyumen.way.domain.live.StopLiveData
import ru.tyumen.way.domain.live.predictionsForRoute
import ru.tyumen.way.ui.components.IconCircle
import ru.tyumen.way.ui.components.RouteNumberBadge
import ru.tyumen.way.ui.components.displayName
import ru.tyumen.way.util.NumberText

/**
 * Содержимое шторки остановки: название, улица/направление, список всех проходящих
 * маршрутов с живым прогнозом (или ближайшим временем из Room).
 */
@Composable
fun StopSheetContent(
    stopId: Int,
    card: StopCardState,
    nowMinutes: Int,
    onClose: () -> Unit,
    onRouteClick: (RouteAtStop) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "stop_header") {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    IconCircle(
                        icon = Icons.Rounded.DirectionsBus,
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        size = 44.dp,
                        iconSize = 22.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = card.stop?.name ?: stringResource(R.string.stop_sheet_loading),
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val street = card.stop?.street
                        if (!street.isNullOrBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = street,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val code = card.stop?.codeNumber
                        val routeCount = card.routes.size
                        if (routeCount > 0 || !code.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = listOfNotNull(
                                    code?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.stop_code, it) },
                                    if (routeCount > 0) pluralStringResource(
                                        R.plurals.routes_count, routeCount, NumberText.format(routeCount),
                                    ) else null,
                                ).joinToString("  ·  "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    MapAction(Icons.Rounded.Close, stringResource(R.string.map_action_close_sheet), onClose)
                }
                LiveStatusBanner(
                    live = card.live,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }

        when {
            card.loading -> item(key = "stop_loading") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.stop_sheet_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            card.stop == null -> item(key = "stop_not_found") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.62f),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.stop_not_found_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.stop_not_found_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            card.routes.isEmpty() -> item(key = "stop_routes_empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.62f),
                ) {
                    Text(
                        text = stringResource(R.string.stop_routes_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }

            else -> items(
                items = card.routes,
                key = { route ->
                    "stop-route-${route.route.id}-${route.direction}-${route.stopIndex}-${route.isPrimary}"
                },
            ) { route ->
                StopRouteRow(
                    modifier = Modifier.animateItem(),
                    stopId = stopId,
                    item = route,
                    liveFeed = card.live,
                    schedule = card.schedule,
                    nowMinutes = nowMinutes,
                    onClick = { onRouteClick(route) },
                )
            }
        }
    }
}

private sealed interface StopForecastUi {
    data class Live(val predictions: List<StopArrivalPrediction>) : StopForecastUi
    data class Schedule(val upcoming: List<UpcomingDeparture>, val hasEntry: Boolean) : StopForecastUi
    data object Loading : StopForecastUi
}

@Composable
private fun StopRouteRow(
    stopId: Int,
    item: RouteAtStop,
    liveFeed: LiveFeed<StopLiveData>,
    schedule: StopSchedule?,
    nowMinutes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val key = ScheduleEntryKey(
        routeId = item.route.id,
        direction = item.direction,
        stopIndex = item.stopIndex,
        stopId = stopId,
        isPrimary = item.isPrimary,
    )
    val roomEntry = schedule?.entryFor(key)
    val roomUpcoming = remember(roomEntry?.allDepartureTimes, nowMinutes) {
        roomEntry?.let { entry ->
            DepartureCalculator.upcoming(entry.allDepartureTimes, nowMinutes, limit = 2)
        }.orEmpty()
    }
    val livePredictions = remember(liveFeed, item.route.id) {
        (liveFeed as? LiveFeed.Online)?.value?.predictionsForRoute(item.route.id).orEmpty()
    }

    val forecastUi: StopForecastUi = when {
        liveFeed is LiveFeed.Online && livePredictions.isNotEmpty() -> StopForecastUi.Live(livePredictions.take(2))
        schedule == null -> StopForecastUi.Loading
        else -> StopForecastUi.Schedule(upcoming = roomUpcoming, hasEntry = roomEntry != null)
    }

    val directionName = if (item.direction == 0) item.route.direction0Name else item.route.direction1Name

    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.62f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RouteNumberBadge(number = item.route.number, type = item.route.type, large = true)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = directionName.ifBlank { item.route.name },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = listOf(item.route.type.displayName(), item.route.kind)
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            AnimatedContent(
                targetState = forecastUi,
                transitionSpec = {
                    (fadeIn(tween(200)) + slideInVertically { it / 3 }) togetherWith fadeOut(tween(120))
                },
                label = "stop_route_forecast",
            ) { forecast -> ForecastRow(forecast) }
        }
    }
}

@Composable
private fun ForecastRow(forecast: StopForecastUi) {
    when (forecast) {
        StopForecastUi.Loading -> {
            Text(
                text = stringResource(R.string.label_loading),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        is StopForecastUi.Live -> {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                forecast.predictions.forEachIndexed { index, prediction ->
                    LiveForecastPill(prediction = prediction, first = index == 0)
                }
            }
        }

        is StopForecastUi.Schedule -> {
            when {
                forecast.upcoming.isNotEmpty() -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                R.string.forecast_schedule_prefix,
                                forecast.upcoming.joinToString(separator = ", ") { it.time },
                            ),
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                forecast.hasEntry -> {
                    Text(
                        text = stringResource(R.string.stop_upcoming_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> {
                    Text(
                        text = stringResource(R.string.stop_sheet_schedule_no_data),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
