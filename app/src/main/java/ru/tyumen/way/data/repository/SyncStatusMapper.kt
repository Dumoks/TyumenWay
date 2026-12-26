package ru.tyumen.way.data.repository

import androidx.work.WorkInfo
import ru.tyumen.way.data.local.SyncMetaEntity
import ru.tyumen.way.data.local.SyncStatus
import ru.tyumen.way.data.sync.SyncWorkKeys
import ru.tyumen.way.domain.SyncUiState

/**
 * Преобразует состояние работ WorkManager и sync_meta в единое состояние для UI.
 *
 * Приоритет:
 *  1. Любая выполняющаяся работа (ручная или периодическая) → Running.
 *  2. Разовая работа в очереди (нет сети / ожидает повтора) → Waiting.
 *  3. Иначе — итог последней завершённой синхронизации из sync_meta.
 */
object SyncStatusMapper {

    private const val DEFAULT_RUNNING_STAGE: String = "Синхронизация базы…"

    fun map(
        manualWorkInfos: List<WorkInfo>,
        periodicWorkInfos: List<WorkInfo>,
        meta: SyncMetaEntity?,
    ): SyncUiState {
        val running = (manualWorkInfos + periodicWorkInfos).firstOrNull { it.state == WorkInfo.State.RUNNING }
        if (running != null) {
            val percent = running.progress.getInt(SyncWorkKeys.PROGRESS_PERCENT, 0).coerceIn(0, 100)
            val stage = running.progress.getString(SyncWorkKeys.PROGRESS_STAGE)?.takeIf { it.isNotBlank() }
                ?: DEFAULT_RUNNING_STAGE
            return SyncUiState.Running(percent = percent, stage = stage)
        }

        val pendingManual = manualWorkInfos.firstOrNull {
            it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED
        }
        if (pendingManual != null) {
            val hasPreviousAttempt = meta?.lastAttemptAt != null
            val stage = if (hasPreviousAttempt) {
                "Ожидание сети для повторной попытки…"
            } else {
                "Ожидание подключения к сети…"
            }
            return SyncUiState.Waiting(stage)
        }

        if (meta == null || meta.lastStatus == SyncStatus.NEVER) {
            return SyncUiState.NeverSynced
        }

        return when (meta.lastStatus) {
            SyncStatus.SUCCESS -> SyncUiState.Success(meta)
            SyncStatus.ERROR -> SyncUiState.Error(
                message = meta.lastError?.takeIf { it.isNotBlank() } ?: "Не удалось обновить базу",
                lastSuccessAt = meta.lastSyncAt,
            )
            SyncStatus.NEVER -> SyncUiState.NeverSynced
        }
    }
}
