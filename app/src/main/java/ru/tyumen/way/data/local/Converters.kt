package ru.tyumen.way.data.local

import androidx.room.TypeConverter

/** Преобразователи enum-значений для Room. */
class Converters {
    @TypeConverter
    fun fromRouteType(value: RouteType): String = value.name

    @TypeConverter
    fun toRouteType(value: String): RouteType =
        RouteType.entries.firstOrNull { it.name == value } ?: RouteType.BUS

    @TypeConverter
    fun fromSyncStatus(value: SyncStatus): String = value.name

    @TypeConverter
    fun toSyncStatus(value: String): SyncStatus =
        SyncStatus.entries.firstOrNull { it.name == value } ?: SyncStatus.NEVER
}
