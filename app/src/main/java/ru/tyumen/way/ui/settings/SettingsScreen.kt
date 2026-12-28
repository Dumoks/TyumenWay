package ru.tyumen.way.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate
import ru.tyumen.way.BuildConfig
import ru.tyumen.way.R
import ru.tyumen.way.data.local.SyncMetaEntity
import ru.tyumen.way.data.local.SyncStatus
import ru.tyumen.way.data.repository.ThemeMode
import ru.tyumen.way.di.AppContainer
import ru.tyumen.way.domain.SyncUiState
import ru.tyumen.way.domain.TransitOverview
import ru.tyumen.way.ui.components.IconCircle
import ru.tyumen.way.ui.components.SyncProgressSection
import ru.tyumen.way.util.DateText
import ru.tyumen.way.util.NumberText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
    val dynamicColors by viewModel.dynamicColors.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val overview by viewModel.overview.collectAsStateWithLifecycle()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "travel") { ru.tyumen.way.ui.TravelSettings() }
            item(key = "appearance_header") {
                SectionTitle(text = stringResource(R.string.settings_section_appearance))
            }
            item(key = "appearance_card") {
                AppearanceCard(
                    dynamicColors = dynamicColors,
                    themeMode = themeMode,
                    onDynamicColorsChange = viewModel::setDynamicColors,
                    onThemeModeChange = viewModel::setThemeMode,
                )
            }

            item(key = "data_header") {
                SectionTitle(
                    text = stringResource(R.string.settings_section_data),
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            item(key = "data_status_card") {
                DataStatusCard(
                    overview = overview,
                    onSyncClick = viewModel::syncNow,
                )
            }
            item(key = "auto_sync_card") {
                AutoSyncCard()
            }

            item(key = "about_header") {
                SectionTitle(
                    text = stringResource(R.string.settings_section_about),
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            item(key = "about_card") {
                AboutCard()
            }
        }
    }
}

@Composable
private fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 4.dp, top = 4.dp),
    )
}

@Composable
private fun AppearanceCard(
    dynamicColors: Boolean,
    themeMode: ThemeMode,
    onDynamicColorsChange: (Boolean) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
) {
    val dynamicColorsAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconCircle(
                    icon = Icons.Rounded.Palette,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    size = 40.dp,
                    iconSize = 20.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_dynamic_colors_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when {
                            !dynamicColorsAvailable -> stringResource(R.string.settings_dynamic_colors_unavailable)
                            dynamicColors -> stringResource(R.string.settings_dynamic_colors_body_on)
                            else -> stringResource(R.string.settings_dynamic_colors_body_off)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = dynamicColorsAvailable && dynamicColors,
                    onCheckedChange = onDynamicColorsChange,
                    enabled = dynamicColorsAvailable,
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )

            Text(
                text = stringResource(R.string.settings_theme_mode_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(10.dp))

            val modes = listOf(
                ThemeMode.SYSTEM to stringResource(R.string.settings_theme_system),
                ThemeMode.LIGHT to stringResource(R.string.settings_theme_light),
                ThemeMode.DARK to stringResource(R.string.settings_theme_dark),
            )
            val selectedIndex = modes.indexOfFirst { it.first == themeMode }.coerceAtLeast(0)

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, (mode, label) ->
                    SegmentedButton(
                        selected = selectedIndex == index,
                        onClick = { onThemeModeChange(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                        icon = {},
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DataStatusCard(
    overview: TransitOverview?,
    onSyncClick: () -> Unit,
) {
    val state = overview?.syncState
    val meta = overview?.meta

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            when (state) {
                null -> {
                    StatusHeader(
                        icon = Icons.Rounded.Storage,
                        iconContainer = MaterialTheme.colorScheme.primaryContainer,
                        iconContent = MaterialTheme.colorScheme.onPrimaryContainer,
                        title = stringResource(R.string.settings_data_status_title),
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.home_checking_db),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is SyncUiState.Running -> {
                    StatusHeader(
                        icon = Icons.Rounded.Refresh,
                        iconContainer = MaterialTheme.colorScheme.primaryContainer,
                        iconContent = MaterialTheme.colorScheme.onPrimaryContainer,
                        title = stringResource(R.string.home_sync_running_title),
                    )
                    Spacer(Modifier.height(14.dp))
                    SyncProgressSection(percent = state.percent, stage = state.stage)
                }

                is SyncUiState.Waiting -> {
                    StatusHeader(
                        icon = Icons.Rounded.HourglassEmpty,
                        iconContainer = MaterialTheme.colorScheme.tertiaryContainer,
                        iconContent = MaterialTheme.colorScheme.onTertiaryContainer,
                        title = stringResource(R.string.home_sync_waiting_title),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = state.stage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.home_sync_waiting_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (meta?.lastSyncAt != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(
                                R.string.settings_sync_last_success,
                                DateText.formatDateTime(meta.lastSyncAt),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                is SyncUiState.Error -> {
                    StatusHeader(
                        icon = Icons.Rounded.ErrorOutline,
                        iconContainer = MaterialTheme.colorScheme.errorContainer,
                        iconContent = MaterialTheme.colorScheme.onErrorContainer,
                        title = stringResource(R.string.settings_sync_error_title),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    SyncMetaDetails(
                        meta = meta,
                        showCounts = state.lastSuccessAt != null,
                        lastAttemptFallback = state.lastSuccessAt,
                    )
                }

                is SyncUiState.Success -> {
                    StatusHeader(
                        icon = Icons.Rounded.CheckCircle,
                        iconContainer = MaterialTheme.colorScheme.primaryContainer,
                        iconContent = MaterialTheme.colorScheme.onPrimaryContainer,
                        title = stringResource(R.string.home_db_ready),
                    )
                    if (meta != null) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(
                                R.string.settings_data_counts,
                                pluralStringResource(
                                    R.plurals.stops_count,
                                    meta.stopsCount,
                                    NumberText.format(meta.stopsCount),
                                ),
                                pluralStringResource(
                                    R.plurals.routes_count,
                                    meta.routesCount,
                                    NumberText.format(meta.routesCount),
                                ),
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(10.dp))
                        SyncMetaDetails(meta = meta, showCounts = false)
                    }
                }

                SyncUiState.NeverSynced -> {
                    StatusHeader(
                        icon = Icons.Rounded.Download,
                        iconContainer = MaterialTheme.colorScheme.primaryContainer,
                        iconContent = MaterialTheme.colorScheme.onPrimaryContainer,
                        title = stringResource(R.string.home_db_empty_title),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.home_db_empty_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            val busy = state is SyncUiState.Running || state is SyncUiState.Waiting || state == null
            val buttonLabel = when {
                state == null -> stringResource(R.string.label_loading)
                state is SyncUiState.Running -> stringResource(R.string.settings_sync_in_progress)
                state is SyncUiState.Waiting -> stringResource(R.string.settings_sync_waiting)
                state is SyncUiState.Error -> stringResource(R.string.action_retry)
                state is SyncUiState.NeverSynced -> stringResource(R.string.action_load_base)
                else -> stringResource(R.string.settings_sync_now)
            }

            val buttonContent: @Composable () -> Unit = {
                if (state is SyncUiState.Running) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    )
                } else {
                    Icon(
                        imageVector = if (state is SyncUiState.NeverSynced) Icons.Rounded.Download else Icons.Rounded.Refresh,
                        contentDescription = null,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(text = buttonLabel)
            }

            val buttonShape = RoundedCornerShape(16.dp)
            when {
                state is SyncUiState.Success || state is SyncUiState.NeverSynced -> {
                    FilledTonalButton(
                        onClick = onSyncClick,
                        modifier = Modifier.fillMaxWidth(),
                        shape = buttonShape,
                    ) { buttonContent() }
                }

                else -> {
                    Button(
                        onClick = onSyncClick,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        shape = buttonShape,
                    ) { buttonContent() }
                }
            }
        }
    }
}

@Composable
private fun SyncMetaDetails(
    meta: SyncMetaEntity?,
    showCounts: Boolean,
    lastAttemptFallback: Long? = null,
) {
    if (meta == null) return
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (showCounts && meta.stopsCount > 0) {
            Text(
                text = stringResource(
                    R.string.settings_data_counts,
                    pluralStringResource(R.plurals.stops_count, meta.stopsCount, NumberText.format(meta.stopsCount)),
                    pluralStringResource(R.plurals.routes_count, meta.routesCount, NumberText.format(meta.routesCount)),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = stringResource(
                R.string.settings_sync_last_success,
                meta.lastSyncAt?.let { DateText.formatDateTime(it) }
                    ?: stringResource(R.string.settings_sync_never),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val lastAttempt = meta.lastAttemptAt ?: lastAttemptFallback
        if (lastAttempt != null) {
            Text(
                text = stringResource(
                    R.string.settings_sync_last_attempt,
                    DateText.formatDateTime(lastAttempt),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (meta.scheduleRowsCount > 0) {
            Text(
                text = stringResource(
                    R.string.settings_data_schedule_rows,
                    NumberText.format(meta.scheduleRowsCount),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (meta.geometrySegmentsCount > 0) {
            Text(
                text = stringResource(
                    R.string.settings_data_geometry_segments,
                    NumberText.format(meta.geometrySegmentsCount),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val horizonLabel = meta.horizonEnd?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { DateText.formatDayMonth(LocalDate.parse(raw)) }.getOrDefault(raw)
        }
        if (horizonLabel != null) {
            Text(
                text = stringResource(R.string.home_horizon_until, horizonLabel),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (meta.lastStatus == SyncStatus.SUCCESS && meta.durationMs > 0) {
            Text(
                text = stringResource(R.string.settings_sync_took, DateText.formatDuration(meta.durationMs)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(R.string.settings_data_source),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AutoSyncCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.Top,
        ) {
            IconCircle(
                icon = Icons.Rounded.Update,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                size = 40.dp,
                iconSize = 20.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_auto_sync_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.settings_auto_sync_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AboutCard() {
    val uriHandler = LocalUriHandler.current

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconCircle(
                    icon = Icons.Rounded.Info,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    size = 40.dp,
                    iconSize = 20.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.settings_about_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_about_offline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_about_data_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = { uriHandler.openUri("https://www.openstreetmap.org/copyright") },
            ) {
                Text("Карта MapLibre · © OpenStreetMap contributors (ODbL)")
            }
            TextButton(
                onClick = { uriHandler.openUri(BuildConfig.DATA_SOURCE_URL) },
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
            ) {
                Text(text = stringResource(R.string.settings_open_source_site))
            }
        }
    }
}

@Composable
private fun StatusHeader(
    icon: ImageVector,
    iconContainer: Color,
    iconContent: Color,
    title: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconCircle(
            icon = icon,
            containerColor = iconContainer,
            contentColor = iconContent,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
    }
}
