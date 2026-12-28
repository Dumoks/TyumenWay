package ru.tyumen.way.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import java.time.LocalDate
import java.time.ZoneId
import ru.tyumen.way.BuildConfig
import ru.tyumen.way.domain.Payment
import ru.tyumen.way.domain.rubles

internal fun cityDate(): LocalDate = LocalDate.now(ZoneId.of("Asia/Yekaterinburg"))

internal class TravelPreferences(context: Context) {
    val prefs = context.getSharedPreferences("travel", Context.MODE_PRIVATE)
    var payment by mutableStateOf(Payment.entries.find { it.name == prefs.getString("payment", null) })
    var asking by mutableStateOf(!prefs.contains("payment"))
    var check by mutableIntStateOf(0)

    fun choose(value: Payment?) {
        payment = value
        prefs.edit { putString("payment", value?.name.orEmpty()) }
        asking = false
    }
}

internal val LocalTravel = staticCompositionLocalOf<TravelPreferences?> { null }

@Composable
internal fun TravelSettings() {
    val travel = LocalTravel.current ?: return
    Column(Modifier.fillMaxWidth()) {
        TextButton({ travel.asking = true }) {
            Text("Проезд · " + (travel.payment?.title ?: "Выбрать способ оплаты"))
        }
        if (BuildConfig.ENABLE_GITHUB_UPDATER) {
            TextButton({ travel.check++ }) { Text("Проверить обновления") }
        }
    }
}

@Composable
internal fun TravelHost(content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val travel = remember { TravelPreferences(context) }
    CompositionLocalProvider(LocalTravel provides travel) { content() }
    if (travel.asking) {
        val date = cityDate()
        val skip = { travel.choose(travel.payment) }
        AlertDialog(
            onDismissRequest = skip,
            title = { Text("Как вы обычно оплачиваете проезд в Тюмени?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Payment.entries.forEach { method ->
                        TextButton({ travel.choose(method) }, Modifier.fillMaxWidth()) {
                            Text(method.title, Modifier.weight(1f).padding(end = 8.dp))
                            Text(method.fare(date, listOf(0)).rubles())
                        }
                    }
                    Text("ТТС · одна бесплатная пересадка за 60 минут", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(skip) { Text(if (travel.payment == null) "Пропустить" else "Отмена") } },
        )
    }
    if (BuildConfig.ENABLE_GITHUB_UPDATER) UpdateSheet(travel)
}
