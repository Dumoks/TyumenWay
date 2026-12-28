package ru.tyumen.way.ui.map

import androidx.compose.animation.AnimatedContent
import androidx.compose.material.icons.rounded.Route
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.tyumen.way.R
import ru.tyumen.way.data.local.RouteEntity
import ru.tyumen.way.domain.StopSearchItem
import ru.tyumen.way.ui.components.IconCircle
import ru.tyumen.way.ui.components.LabelPill
import ru.tyumen.way.ui.components.RouteNumberBadge
import ru.tyumen.way.ui.components.containerColors
import ru.tyumen.way.ui.components.displayName
import ru.tyumen.way.util.NumberText

/** Поиск растёт вверх, поле ввода остаётся над клавиатурой. */
@Composable
internal fun MapBottomOverlay(
    state: MapUiState,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onQueryChange: (String) -> Unit,
    onStopSelected: (Int) -> Unit,
    onRouteSelected: (RouteEntity) -> Unit,
    onPlaceSelected: (TyumenPlace) -> Unit,
    city: CityData,
    onAddress: (Endpoint) -> Unit,
    onOpenSettings: () -> Unit,
    onPlan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .navigationBarsPadding().imePadding().statusBarsPadding()
            .widthIn(max = 540.dp).fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AnimatedContent(
            targetState = state.searchActive,
            contentAlignment = Alignment.BottomCenter,
            transitionSpec = {
                (fadeIn() + slideInVertically(spring(Spring.DampingRatioLowBouncy, 420f)) { it / 3 }) togetherWith
                    (fadeOut(tween(110)) + slideOutVertically(spring(Spring.DampingRatioLowBouncy, 600f)) { it / 4 })
            },
            label = "bottom_search",
        ) { searching ->
            if (searching) {
                val focus = remember { FocusRequester() }
                val manager = LocalFocusManager.current
                LaunchedEffect(Unit) { focus.requestFocus() }
                Column(
                    Modifier.fillMaxWidth().mapGlass(RoundedCornerShape(30.dp), tintAlpha = 0.62f),
                ) {
                    Box(Modifier.weight(1f, fill = false)) {
                        SearchResultsPanel(state, onStopSelected, onRouteSelected, onPlaceSelected, city, onAddress)
                    }
                    SheetDivider(Modifier.fillMaxWidth())
                    TextField(
                        value = state.query,
                        onValueChange = onQueryChange,
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { manager.clearFocus() }),
                        placeholder = { Text(stringResource(R.string.map_search_placeholder)) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = colors.primary) },
                        trailingIcon = {
                            MapAction(Icons.Rounded.Close, stringResource(R.string.map_action_close_search), onCloseSearch)
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        ),
                    )
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().mapGlass(RoundedCornerShape(32.dp)).padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MapAction(
                        Icons.Rounded.Search, stringResource(R.string.map_search_placeholder), onOpenSearch,
                        Modifier.weight(1f), showLabel = true, accent = true,
                    )
                    MapAction(
                        Icons.Rounded.Route, "Маршрут", onPlan,
                        Modifier.weight(.86f), showLabel = true,
                    )
                    MapAction(Icons.Rounded.Settings, "Настройки", onOpenSettings)
                }
            }
        }
    }
}

/** Компактная плашка фонового обновления базы: мини-прогресс и процент. */
@Composable
fun SyncProgressPill(
    percent: Int,
    modifier: Modifier = Modifier,
) {
    val safePercent = percent.coerceIn(0, 100)
    val animatedProgress by animateFloatAsState(
        targetValue = safePercent / 100f,
        animationSpec = tween(durationMillis = 450),
        label = "sync_pill_progress",
    )
    Surface(
        modifier = modifier.mapGlass(CircleShape, MaterialTheme.colorScheme.secondaryContainer, tintAlpha = 0.62f),
        shape = CircleShape,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier
                    .width(34.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = stringResource(R.string.sync_background_pill, safePercent),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

/** Компактный индикатор состояния сети: «Онлайн» / «Оффлайн». */
@Composable
fun NetworkStatusPill(
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val container by animateColorAsState(
        targetValue = if (isOnline) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.tertiaryContainer
        },
        animationSpec = tween(350),
        label = "network_pill_container",
    )
    val content by animateColorAsState(
        targetValue = if (isOnline) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onTertiaryContainer
        },
        animationSpec = tween(350),
        label = "network_pill_content",
    )
    val dotColor by animateColorAsState(
        targetValue = if (isOnline) Color(0xFF22A06B) else Color(0xFFC77700),
        animationSpec = tween(350),
        label = "network_pill_dot",
    )

    Surface(
        modifier = modifier.mapGlass(CircleShape, container, tintAlpha = 0.62f),
        shape = CircleShape,
        color = Color.Transparent,
        contentColor = content,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(dotColor, CircleShape),
            )
            Spacer(Modifier.width(6.dp))
            Crossfade(
                targetState = isOnline,
                animationSpec = tween(250),
                label = "network_pill_text",
            ) { online ->
                Text(
                    text = stringResource(if (online) R.string.network_online else R.string.network_offline),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Прячем только кнопки, нижняя панель остаётся доступной при панорамировании. */
@Composable
fun MapSideControls(
    visible: Boolean,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onMyLocation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Alpha transitions allocate a bounded offscreen buffer even with clip=false.
    val slide by animateFloatAsState(
        if (visible) 0f else 1f, spring(Spring.DampingRatioMediumBouncy, 430f), label = "controls",
    )
    if (visible || slide < 0.999f) {
        Column(
            modifier.graphicsLayer {
                translationX = slide * size.width
                clip = false
            }.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                Modifier.mapGlass(RoundedCornerShape(26.dp)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MapAction(Icons.Rounded.Add, stringResource(R.string.map_action_zoom_in), onZoomIn)
                SheetDivider(Modifier.width(26.dp))
                MapAction(Icons.Rounded.Remove, stringResource(R.string.map_action_zoom_out), onZoomOut)
            }
            MapAction(
                Icons.Rounded.MyLocation, stringResource(R.string.map_action_my_location),
                onMyLocation, accent = true, glass = true,
            )
        }
    }
}

@Composable
internal fun MapAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = false,
    accent: Boolean = false,
    glass: Boolean = false,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        if (pressed) 0.91f else 1f, spring(Spring.DampingRatioMediumBouncy, 880f), label = "press_scale",
    )
    val corner by animateDpAsState(
        if (pressed) 12.dp else 26.dp, spring(Spring.DampingRatioLowBouncy, 780f), label = "press_corner",
    )
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(corner)
    val ink = when {
        glass -> colors.onPrimaryContainer
        accent -> colors.onPrimary
        else -> colors.onSurface
    }
    val tint = when {
        accent -> colors.primary.copy(alpha = 0.88f)
        pressed -> colors.primary.copy(alpha = 0.22f)
        else -> colors.surface.copy(alpha = 0.24f)
    }
    Row(
        modifier.then(if (showLabel) Modifier.heightIn(min = 52.dp) else Modifier.size(52.dp))
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(
                if (glass) Modifier.mapGlass(shape, colors.primaryContainer, tintAlpha = 0.62f)
                else Modifier.clip(shape).background(tint),
            )
            .clickable(interactionSource = interactions, indication = null, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                onClick()
            },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, if (showLabel) null else label, tint = ink, modifier = Modifier.size(23.dp))
        if (showLabel) {
            Spacer(Modifier.width(7.dp))
            Text(label, color = ink, style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SearchResultsPanel(
    state: MapUiState,
    onStopSelected: (Int) -> Unit,
    onRouteSelected: (RouteEntity) -> Unit,
    onPlaceSelected: (TyumenPlace) -> Unit,
    city: CityData,
    onAddress: (Endpoint) -> Unit,
) {
    val addresses = if (state.query.length >= 2 && state.query.any(Char::isLetter)) {
        citySuggestions(city, state.query, state, includeSecret = false)
            .filter { p -> state.searchStops.none { it.stop.id == p.stopId } }.take(12)
    } else emptyList()
    val places = remember(state.query) { TyumenPlace.search(state.query) }
    when {
        state.query.isBlank() -> {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                Text(
                    text = stringResource(R.string.map_search_hint_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.map_search_hint_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        state.searchLoading || state.initialSyncRunning -> {
            Column(modifier = Modifier.fillMaxWidth()) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = stringResource(
                        if (state.initialSyncRunning) {
                            R.string.map_search_initial_loading
                        } else {
                            R.string.map_search_loading
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
            }
        }

        addresses.isEmpty() && places.isEmpty() && state.searchRoutes.isEmpty() && state.searchStops.isEmpty() -> {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                Text(
                    text = stringResource(R.string.map_search_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.map_search_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        else -> {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                if (state.searchRoutes.isNotEmpty()) {
                    item(key = "search_routes_header") {
                        SearchSectionHeader(
                            title = stringResource(R.string.map_search_routes_header),
                            count = state.searchRoutes.size,
                        )
                    }
                    items(
                        items = state.searchRoutes,
                        key = { route -> "search-route-${route.id}" },
                    ) { route ->
                        RouteSearchRow(
                            route = route,
                            onClick = { onRouteSelected(route) },
                        )
                    }
                }
                if (places.isNotEmpty()) {
                    item(key = "search_places_header") {
                        SearchSectionHeader(stringResource(R.string.map_search_places_header), places.size)
                    }
                    items(places, key = { "place-${it.name}" }) { place ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable { onPlaceSelected(place) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlaceIcon()
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(place.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    place.address,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
                        }
                    }
                }
                if (addresses.isNotEmpty()) {
                    item { SearchSectionHeader("Адреса и места", addresses.size) }
                    items(addresses) { p ->
                        Column(Modifier.fillMaxWidth().clickable {
                            if (p.stopId != null) onStopSelected(p.stopId) else onAddress(p)
                        }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(p.title, style = MaterialTheme.typography.titleSmall)
                            if (p.detail.isNotBlank()) Text(p.detail, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (state.searchStops.isNotEmpty()) {
                    item(key = "search_stops_header") {
                        SearchSectionHeader(
                            title = stringResource(R.string.map_search_stops_header),
                            count = state.searchStops.size,
                        )
                    }
                    items(
                        items = state.searchStops,
                        key = { item -> "search-stop-${item.stop.id}" },
                    ) { item ->
                        StopSearchRow(
                            item = item,
                            onClick = { onStopSelected(item.stop.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceIcon() {
    IconCircle(
        icon = Icons.Rounded.AutoAwesome,
        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        size = 40.dp,
        iconSize = 21.dp,
    )
}

@Composable
internal fun PlaceCard(place: TyumenPlace, onClose: () -> Unit) {
    Row(
        modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth()
            .mapGlass(MaterialTheme.shapes.large, tintAlpha = 0.56f)
            .padding(start = 16.dp, top = 14.dp, end = 6.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaceIcon()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(place.title, style = MaterialTheme.typography.titleMedium)
            Text(
                place.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        MapAction(Icons.Rounded.Close, stringResource(R.string.map_action_close_sheet), onClose)
    }
}

@Composable
private fun SearchSectionHeader(
    title: String,
    count: Int,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        CountBadge(text = NumberText.format(count))
    }
}

@Composable
private fun RouteSearchRow(
    route: RouteEntity,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RouteNumberBadge(number = route.number, type = route.type, large = true)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            val (typeContainer, typeContent) = route.type.containerColors()
            LabelPill(
                text = route.type.displayName(),
                containerColor = typeContainer,
                contentColor = typeContent,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = route.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StopSearchRow(
    item: StopSearchItem,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconCircle(
            icon = Icons.Rounded.DirectionsBus,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            size = 40.dp,
            iconSize = 20.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.stop.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = item.stop.street,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = pluralStringResource(
                    R.plurals.routes_count,
                    item.routesCount,
                    NumberText.format(item.routesCount),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
