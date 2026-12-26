package ru.tyumen.way.ui.map

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.tyumen.way.R
import ru.tyumen.way.domain.SyncUiState

/**
 * Полноэкранный экран первичной загрузки базы: блокирует пустую карту и поиск,
 * показывает анимированную иконку автобуса, прогресс с процентами и этапом
 * синхронизации. При отсутствии сети или ошибке предлагает повторить попытку.
 */
@Composable
fun InitialLoadOverlay(
    isOnline: Boolean,
    syncState: SyncUiState?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val running = syncState as? SyncUiState.Running
    val error = syncState as? SyncUiState.Error

    Surface(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { change -> change.consume() }
                    }
                }
            },
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp),
                shape = RoundedCornerShape(32.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 1.dp,
                shadowElevation = 4.dp,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 30.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when {
                        running != null -> LoadingContent(
                            percent = running.percent,
                            stage = running.stage,
                        )

                        !isOnline -> MessageContent(
                            icon = Icons.Rounded.CloudOff,
                            iconContainer = MaterialTheme.colorScheme.tertiaryContainer,
                            iconContent = MaterialTheme.colorScheme.onTertiaryContainer,
                            title = stringResource(R.string.initial_load_offline_title),
                            body = stringResource(R.string.initial_load_offline_body),
                            onRetry = onRetry,
                        )

                        error != null -> MessageContent(
                            icon = Icons.Rounded.ErrorOutline,
                            iconContainer = MaterialTheme.colorScheme.errorContainer,
                            iconContent = MaterialTheme.colorScheme.onErrorContainer,
                            title = stringResource(R.string.initial_load_error_title),
                            body = error.message.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.initial_load_error_body),
                            onRetry = onRetry,
                        )

                        else -> LoadingContent(
                            percent = 0,
                            stage = stringResource(R.string.sync_stage_stops),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingContent(
    percent: Int,
    stage: String,
) {
    val safePercent = percent.coerceIn(0, 100)
    val animatedProgress by animateFloatAsState(
        targetValue = safePercent / 100f,
        animationSpec = tween(durationMillis = 450),
        label = "initial_load_progress",
    )

    LoadingBusArtwork()
    Spacer(Modifier.height(24.dp))
    Text(
        text = stringResource(R.string.initial_load_title),
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = stringResource(R.string.initial_load_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(26.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = syncStageLabel(stage),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = stringResource(R.string.sync_progress_percent, safePercent),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    Spacer(Modifier.height(10.dp))
    LinearProgressIndicator(
        progress = { animatedProgress },
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp)),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
    )
    Spacer(Modifier.height(22.dp))

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.initial_load_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MessageContent(
    icon: ImageVector,
    iconContainer: Color,
    iconContent: Color,
    title: String,
    body: String,
    onRetry: () -> Unit,
) {
    Surface(
        modifier = Modifier.size(104.dp),
        shape = CircleShape,
        color = iconContainer,
        contentColor = iconContent,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
            )
        }
    }
    Spacer(Modifier.height(24.dp))
    Text(
        text = title,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = body,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(24.dp))
    Button(
        onClick = onRetry,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(text = stringResource(R.string.action_retry))
    }
    Spacer(Modifier.height(18.dp))
    Text(
        text = stringResource(R.string.initial_load_hint),
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Пульсирующая и плавно покачивающаяся иконка автобуса. */
@Composable
private fun LoadingBusArtwork(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "initial_bus_artwork")
    val offsetFraction by transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "initial_bus_offset",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "initial_bus_pulse",
    )
    val halo by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.68f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "initial_bus_halo",
    )
    val travelPx = with(LocalDensity.current) { 14.dp.toPx() }

    Box(
        modifier = modifier.size(136.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(116.dp)
                .graphicsLayer {
                    val haloScale = 0.92f + halo * 0.24f
                    scaleX = haloScale
                    scaleY = haloScale
                    alpha = halo
                }
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), CircleShape),
        )
        Surface(
            modifier = Modifier
                .size(94.dp)
                .graphicsLayer {
                    translationX = offsetFraction * travelPx
                    scaleX = pulse
                    scaleY = pulse
                },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shadowElevation = 6.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.DirectionsBus,
                    contentDescription = null,
                    modifier = Modifier.size(50.dp),
                )
            }
        }
    }
}

/** Приводит произвольный этап SyncEngine к одному из трёх основных этапов загрузки. */
@Composable
internal fun syncStageLabel(stage: String): String {
    val normalized = stage.lowercase()
    return when {
        normalized.contains("останов") -> stringResource(R.string.sync_stage_stops)
        normalized.contains("расписан") || normalized.contains("сохранен") ->
            stringResource(R.string.sync_stage_schedules)
        normalized.contains("маршрут") || normalized.contains("геометр") ->
            stringResource(R.string.sync_stage_routes)
        else -> stringResource(R.string.sync_stage_stops)
    }
}
