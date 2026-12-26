package ru.tyumen.way.ui.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Accessible
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.tyumen.way.R
import ru.tyumen.way.domain.live.LiveFeed
import ru.tyumen.way.domain.live.StopArrivalPrediction

/** Пульсирующая зелёная точка «живых» данных. */
@Composable
fun LiveDot(
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF22A06B),
) {
    val transition = rememberInfiniteTransition(label = "live_dot")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "live_dot_alpha",
    )
    Box(
        modifier = modifier
            .size(8.dp)
            .graphicsLayer { this.alpha = alpha }
            .background(color, CircleShape),
    )
}

/** Подпись ETA: «сейчас» или «5 мин». */
@Composable
fun etaShortLabel(minutes: Int): String =
    if (minutes <= 0) {
        stringResource(R.string.stop_upcoming_now)
    } else {
        pluralStringResource(R.plurals.minutes_short, minutes, minutes)
    }

/** Подпись ETA с предлогом: «сейчас» или «через 5 мин». */
@Composable
fun etaFullLabel(minutes: Int): String =
    if (minutes <= 0) {
        stringResource(R.string.stop_upcoming_now)
    } else {
        stringResource(
            R.string.stop_upcoming_in,
            pluralStringResource(R.plurals.minutes_short, minutes, minutes),
        )
    }

/** Сначала ближайший рейс. Для остальных достаточно менее контрастной заливки. */
@Composable
fun LiveForecastPill(
    prediction: StopArrivalPrediction,
    first: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (first) colors.primary else colors.surfaceContainerHigh,
        contentColor = if (first) colors.onPrimary else colors.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (first) {
                LiveDot(color = LocalContentColor.current)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = etaShortLabel(prediction.etaMinutes),
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }
    }
}

@Composable
fun LiveArrivalTile(
    prediction: StopArrivalPrediction,
    first: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (first) colors.primaryContainer else colors.surfaceContainerLow,
        contentColor = if (first) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = if (first) 14.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = etaFullLabel(prediction.etaMinutes),
                    style = if (first) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = prediction.carNumber ?: stringResource(R.string.route_car_fallback, prediction.carId),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalContentColor.current.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = prediction.arrivalTime,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }
    }
}

/** Чип точного времени из расписания Room; рейсы с низким полом выделены цветом. */
@Composable
fun ScheduleTimeChip(
    time: String,
    lowFloor: Boolean,
    modifier: Modifier = Modifier,
) {
    val container = if (lowFloor) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val content = if (lowFloor) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = container,
        contentColor = content,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (lowFloor) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Accessible,
                    contentDescription = stringResource(R.string.stop_low_floor_content_description),
                    tint = content,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = time,
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }
    }
}

/** Плавно появляющийся баннер оффлайн-режима / недоступности онлайн-прогноза. */
@Composable
fun LiveStatusBanner(
    live: LiveFeed<*>,
    modifier: Modifier = Modifier,
) {
    val text: String? = when (live) {
        LiveFeed.Offline -> stringResource(R.string.offline_banner)
        is LiveFeed.Unavailable -> stringResource(R.string.online_unavailable_banner)
        else -> null
    }
    val isOffline = live is LiveFeed.Offline
    val container by animateColorAsState(
        targetValue = if (isOffline) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "live_banner_container",
    )
    val content by animateColorAsState(
        targetValue = if (isOffline) {
            MaterialTheme.colorScheme.onTertiaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "live_banner_content",
    )

    AnimatedVisibility(
        visible = text != null,
        modifier = modifier,
        enter = fadeIn(tween(220)) + expandVertically(tween(220)),
        exit = fadeOut(tween(160)) + shrinkVertically(tween(160)),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = container,
            contentColor = content,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (isOffline) Icons.Rounded.CloudOff else Icons.Rounded.Info,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = text.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** Баннер о резервном расписании по дню недели (дата вне загруженного горизонта). */
@Composable
fun WeekdayFallbackBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.stop_weekday_fallback),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** Небольшая строка-подпись с заголовком секции. */
@Composable
fun MapSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

/** Цветная плашка с количеством (используется в заголовках секций). */
@Composable
fun CountBadge(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            maxLines = 1,
        )
    }
}

/** Тонкий разделитель секций внутри шторки. */
@Composable
fun SheetDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .clip(RoundedCornerShape(1.dp))
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    )
}
