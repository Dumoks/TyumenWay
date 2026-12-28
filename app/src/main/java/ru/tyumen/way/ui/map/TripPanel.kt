package ru.tyumen.way.ui.map

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.tyumen.way.data.local.TransitDao
import ru.tyumen.way.domain.*
import ru.tyumen.way.ui.LocalTravel
import ru.tyumen.way.ui.cityDate
import ru.tyumen.way.util.TextNormalizer
import ru.tyumen.way.util.TransitTime

internal data class Endpoint(val title: String, val point: GeoPoint, val detail: String = "")
internal class TripState {
    var a by mutableStateOf<Endpoint?>(null)
    var b by mutableStateOf<Endpoint?>(null)
    var editing by mutableStateOf<Int?>(null)
    var picking by mutableStateOf(false)
    var serviceDate by mutableStateOf(cityDate())
    var results by mutableStateOf<List<Journey>?>(null)
    var selected by mutableStateOf<Journey?>(null)
    var drawing by mutableStateOf<TripDrawing?>(null)
    var locating by mutableStateOf(false)

    fun choose(value: Endpoint) {
        if (editing == 0) a = value else b = value
        editing = null
        picking = false
        locating = false
        results = null
    }
}

data class TripDrawing(val lines: List<List<GeoPoint>>, val walks: List<List<GeoPoint>>) {
    val pins = walks.flatMap { listOf(it.first(), it.last()) }.distinct()
}

private suspend fun Journey.draw(dao: TransitDao, a: GeoPoint, b: GeoPoint): TripDrawing {
    val walks = mutableListOf<List<GeoPoint>>()
    var cursor = a
    val paths = rides.map { ride ->
        walks += listOf(cursor, ride.board.point)
        cursor = ride.exit.point
        val geometry = dao.getRouteGeometry(ride.line.id, ride.line.direction, true)
        val track = RouteGeo.buildPolyline(geometry)
        val calls = ride.line.stops.subList(ride.from, ride.to + 1).map { it.point }
        RouteGeo.section(track, calls)
    }
    walks += listOf(cursor, b)
    return TripDrawing(paths, footpaths.ifEmpty { walks })
}

@Composable
internal fun TripPanel(
    state: TripState, ui: MapUiState, controller: TransitMapController, dao: TransitDao,
    locate: () -> Unit, close: () -> Unit, modifier: Modifier,
) {
    val online by rememberUpdatedState(ui.isOnline)
    val scope = rememberCoroutineScope()
    val stops by rememberUpdatedState(ui.stops)
    val origin = state.a
    val destination = state.b
    val selected = state.selected
    val edit = state.editing
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val here = ui.userLocation?.let { Endpoint("Моё местоположение", GeoPoint(it.lat, it.lon)) }
    LaunchedEffect(here, state.locating) {
        if (state.locating && here != null) state.choose(here)
    }
    DisposableEffect(controller) {
        controller.interceptTap = { p ->
            if (state.picking) {
                val slot = state.editing
                val initial = Endpoint(nearbyName(p, stops), p)
                state.choose(initial)
                scope.launch {
                    if (!online) return@launch
                    val place = photon(point = p).firstOrNull() ?: return@launch
                    val named = initial.copy(title = place.title, detail = place.detail)
                    if (slot == 0 && state.a === initial) state.a = named
                    if (slot == 1 && state.b === initial) state.b = named
                }
            }
            true
        }
        onDispose { controller.interceptTap = null }
    }
    fun back() {
        when {
            selected != null -> { state.selected = null; state.drawing = null }
            state.picking -> state.picking = false
            edit != null -> { state.editing = null; state.locating = false }
            state.results != null -> state.results = null
            else -> close()
        }
    }
    BackHandler { back() }
    LaunchedEffect(loading, selected, origin?.point, destination?.point, edit) {
        if (edit != null) loading = false
        if (origin == null || destination == null || edit != null) return@LaunchedEffect
        try {
            if (selected != null) {
                val drawing = withContext(Dispatchers.Default) { selected.draw(dao, origin.point, destination.point) }
                state.drawing = drawing
                controller.handleCommand(MapCommand.FitRoute(drawing.lines.flatten() + drawing.walks.flatten(), 295f))
            } else if (loading) {
                val now = ZonedDateTime.now(ZoneId.of("Asia/Yekaterinburg"))
                state.serviceDate = now.toLocalDate()
                state.results = withContext(Dispatchers.Default) {
                    val options = Raptor.plan(dao.services(now.toLocalDate()), origin.point, destination.point,
                        (now.toLocalTime().toSecondOfDay() + 59) / 60)
                    refine(options, origin.point, destination.point, online)
                }
                loading = false
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            error = true
            loading = false
        }
    }
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.navigationBarsPadding().imePadding().statusBarsPadding().padding(12.dp)
            .widthIn(max = 540.dp).fillMaxWidth().fillMaxHeightLimit(selected != null)
            .mapGlass(RoundedCornerShape(28.dp), tintAlpha = .93f).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (edit != null || state.results != null) IconButton(onClick = ::back) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Назад")
            }
            Text(when {
                state.picking -> "Нажмите на карту"
                edit != null -> if (edit == 0) "Откуда" else "Куда"
                selected != null -> "${selected.minutes} мин · ${selected.rides.joinToString(" → ") { "№" + it.line.number }}"
                state.results != null -> "Варианты поездки"
                else -> "Маршрут"
            }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = close) { Icon(Icons.Rounded.Close, "Закрыть") }
        }
        if (error) Text("Не удалось прочитать данные маршрута", color = colors.error)
        when {
            state.picking -> Unit
            edit != null -> {
                var query by remember(edit) { mutableStateOf("") }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Остановка, улица или место") }, shape = RoundedCornerShape(20.dp))
                Row {
                    TextButton(onClick = { state.locating = false; state.picking = true }) { Text("На карте") }
                    TextButton(onClick = {
                        if (here != null) state.choose(here) else { state.locating = true; locate() }
                    }) { Text("Моё местоположение") }
                }
                if (state.locating) Text("Ждём координаты… Можно выбрать точку вручную.")
                val remote by produceState(emptyList<Endpoint>(), query, online) {
                    value = emptyList()
                    if (online && query.trim().length >= 3) {
                        delay(500)
                        value = photon(query.trim())
                    }
                }
                val matches = remember(ui.stops, query, remote) {
                    val key = TextNormalizer.normalize(query)
                    val places = localSearch(query) + remote + TyumenPlace.search(query)
                        .filter { it == TyumenPlace.SECRET }
                        .map { Endpoint(it.title, GeoPoint(it.lat, it.lon), it.address) }
                    val matchingStops = ui.stops.filter { key in it.nameNormalized || key in it.streetNormalized }
                        .sortedByDescending { it.nameNormalized.startsWith(key) }
                        .map { Endpoint(it.name, GeoPoint(it.lat, it.lon), it.street) }
                    places.distinctBy { it.title to it.point } + matchingStops
                }
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    if (matches.isEmpty()) item { Text("Нет совпадений. Выберите точку на карте.") }
                    items(matches) { p ->
                        Column(Modifier.fillMaxWidth().clickable { state.choose(p) }.padding(10.dp)) {
                            Text(p.title, style = MaterialTheme.typography.titleSmall)
                            Text(p.detail, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            selected != null -> LazyColumn(Modifier.weight(1f, fill = false)) {
                item { FareChip(selected, state.serviceDate) }
                items(selected.rides) { r ->
                    Text("Пешком ${r.walk} мин · ожидание ${r.wait} мин", color = colors.primary)
                    Text("№${r.line.number}  ${TransitTime.format(r.depart)}  ${r.board.name}", style = MaterialTheme.typography.titleMedium)
                    Text("До ${r.exit.name} · ${TransitTime.format(r.arrive)}", Modifier.padding(bottom = 10.dp))
                }
                item { Text("Пешком ${selected.endWalk} мин до точки Б") }
            }
            state.results != null -> {
                val choices = state.results.orEmpty()
                if (choices.isEmpty()) Text("На сегодня рейсов не найдено. Попробуйте другие точки.")
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(choices) { j ->
                        Surface(onClick = { state.selected = j }, modifier = Modifier.fillMaxWidth(),
                            color = colors.secondaryContainer, shape = RoundedCornerShape(18.dp)) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (j.badge.isNotEmpty()) Surface(modifier = Modifier.weight(1f, fill = false),
                                        color = colors.primary, shape = RoundedCornerShape(12.dp)) {
                                        Text(j.badge, Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelMedium)
                                    }
                                    if (j.badge.isEmpty()) Spacer(Modifier.weight(1f))
                                    else Spacer(Modifier.width(6.dp))
                                    FareChip(j, state.serviceDate)
                                    Spacer(Modifier.width(6.dp))
                                    Text("${j.minutes} мин", style = MaterialTheme.typography.titleMedium)
                                }
                                Text(j.rides.joinToString(" → ") { "№" + it.line.number } +
                                    "  ·  пешком ${j.walking} мин (~${j.walkingMeters.toInt()} м)  ·  ждать ${j.rides.sumOf { it.wait }} мин")
                                Text("${TransitTime.format(j.rides.first().depart)}  ${j.rides.first().board.name} → ${j.rides.last().exit.name}")
                            }
                        }
                    }
                }
            }
            else -> {
                listOf(origin, destination).forEachIndexed { index, p ->
                    Surface(onClick = { state.editing = index }, shape = RoundedCornerShape(18.dp),
                        color = colors.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                        Text((if (index == 0) "А    " else "Б    ") + (p?.title ?: if (index == 0) "Откуда" else "Куда"),
                            Modifier.padding(16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text("По расписанию на сегодня · до двух пересадок. Пешие участки примерные.",
                    style = MaterialTheme.typography.bodySmall)
                Button({ error = false; loading = true }, Modifier.fillMaxWidth(),
                    enabled = !loading && origin != null && destination != null && origin.point != destination.point) {
                    Text(if (loading) "Считаем…" else "Построить")
                }
            }
        }
    }
}

@Composable
internal fun FareChip(journey: Journey, date: LocalDate) {
    val travel = LocalTravel.current ?: return
    val price = travel.payment?.fare(date, journey.rides.map { it.depart })
    SuggestionChip(onClick = { travel.asking = true }, label = { Text(price?.rubles() ?: "Тариф") })
}

private fun Modifier.fillMaxHeightLimit(detail: Boolean) = heightIn(max = if (detail) 275.dp else 520.dp)
