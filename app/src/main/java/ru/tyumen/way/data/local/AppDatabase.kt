package ru.tyumen.way.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * Локальная офлайн-база TyumenWay.
 *
 * База полностью пересоздаётся при каждой успешной синхронизации в одной
 * транзакции, поэтому приложение работает без интернета, а неудачное
 * обновление никогда не повреждает ранее загруженные данные.
 */
@Database(
    entities = [
        StopEntity::class,
        RouteEntity::class,
        RouteStopCrossRef::class,
        RouteGeometryEntity::class,
        ScheduleEntity::class,
        SyncMetaEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun transitDao(): TransitDao

    companion object {
        const val DATABASE_NAME: String = "tyumen_way.db"

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                DATABASE_NAME,
            )
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                // База — полностью восстанавливаемый кэш справочника: при несовместимом
                // изменении схемы безопаснее пересоздать её и загрузить заново,
                // чем блокировать запуск приложения.
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
