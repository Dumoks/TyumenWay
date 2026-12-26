package ru.tyumen.way.ui.map

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Повторный жест отменяет отложенное появление кнопок. */
internal class CameraControls(private val scope: CoroutineScope) {
    var visible by mutableStateOf(true)
        private set
    private var reveal: Job? = null

    fun onMoveStarted() {
        reveal?.cancel()
        visible = false
    }

    fun onIdle() {
        reveal?.cancel()
        reveal = scope.launch {
            delay(500L)
            visible = true
        }
    }
}
