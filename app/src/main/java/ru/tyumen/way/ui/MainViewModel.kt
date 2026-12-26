package ru.tyumen.way.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import ru.tyumen.way.data.repository.SettingsRepository
import ru.tyumen.way.data.repository.ThemeMode

/** Настройки оформления, влияющие на корневую тему приложения. */
data class MainUiState(
    val dynamicColors: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
)

class MainViewModel(settingsRepository: SettingsRepository) : ViewModel() {

    val uiState: StateFlow<MainUiState> = combine(
        settingsRepository.dynamicColors,
        settingsRepository.themeMode,
    ) { dynamicColors, themeMode ->
        MainUiState(dynamicColors = dynamicColors, themeMode = themeMode)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = MainUiState(),
    )

    companion object {
        fun factory(settingsRepository: SettingsRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { MainViewModel(settingsRepository) }
        }
    }
}
