package ru.tyumen.way.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.work.WorkInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.tyumen.way.data.repository.SettingsRepository
import ru.tyumen.way.data.repository.ThemeMode
import ru.tyumen.way.data.repository.TransitRepository
import ru.tyumen.way.di.AppContainer
import ru.tyumen.way.domain.TransitOverview

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    repository: TransitRepository,
    manualWork: Flow<List<WorkInfo>>,
    periodicWork: Flow<List<WorkInfo>>,
    private val onSyncRequested: () -> Unit,
) : ViewModel() {

    val dynamicColors: StateFlow<Boolean> = settingsRepository.dynamicColors
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = true,
        )

    val themeMode: StateFlow<ThemeMode> = settingsRepository.themeMode
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ThemeMode.SYSTEM,
        )

    val overview: StateFlow<TransitOverview?> = repository.observeOverview(manualWork, periodicWork)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    fun setDynamicColors(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDynamicColors(enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun syncNow() = onSyncRequested()

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SettingsViewModel(
                    settingsRepository = container.settingsRepository,
                    repository = container.transitRepository,
                    manualWork = container.manualSyncWork,
                    periodicWork = container.periodicSyncWork,
                    onSyncRequested = container::syncNow,
                )
            }
        }
    }
}
