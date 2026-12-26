# ============================================================================
# «Тюмень.Путь» — правила R8 для release-сборки (full mode, minify + shrink).
# Правила намеренно узкие: сохраняем только то, что реально используется через
# reflection/JNI/генерацию кода, всё остальное безжалостно удаляется и сжимается.
# ============================================================================

-renamesourcefileattribute SourceFile
-keepattributes SourceFile,LineNumberTable
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeVisibleTypeAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod,MethodParameters

# Убираем отладочные логи из release-сборки.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# ----------------------------------------------------------------------------
# Kotlin, корутины
# ----------------------------------------------------------------------------
-dontwarn kotlinx.coroutines.**
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keepclassmembers class kotlin.coroutines.SafeContinuation {
    volatile <fields>;
}

# ----------------------------------------------------------------------------
# kotlinx.serialization (официальные правила для @Serializable + собственные
# сериализаторы DTO, сущностей Room и промежуточных файлов синхронизации)
# ----------------------------------------------------------------------------
-dontnote kotlinx.serialization.**
-keepattributes *Annotation*, InnerClasses

-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}

-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclassmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class ru.tyumen.way.**$$serializer { *; }

# Модели сетевого слоя и промежуточных файлов: имена полей используются
# kotlinx.serialization и Retrofit, поэтому фиксируем их целиком (это ~20 КБ кода).
-keep class ru.tyumen.way.data.remote.** { *; }
-keep class ru.tyumen.way.data.sync.StagedRouteFile { *; }
-keep class ru.tyumen.way.data.local.ExtraTrip { *; }

# ----------------------------------------------------------------------------
# Retrofit + OkHttp
# ----------------------------------------------------------------------------
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn retrofit2.**

# Интерфейс API и generic-типы ответов создаются Retrofit через динамические
# прокси и должны сохранить сигнатуры и аннотации HTTP-методов.
-keep interface ru.tyumen.way.data.remote.TyumenTransportApi {
    @retrofit2.http.* <methods>;
}
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.Result

# ----------------------------------------------------------------------------
# Room
# ----------------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }

# Enum-значения сохраняются в SQLite по имени (TypeConverters).
-keepclassmembers enum ru.tyumen.way.data.local.RouteType {
    <fields>;
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum ru.tyumen.way.data.local.SyncStatus {
    <fields>;
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ----------------------------------------------------------------------------
# WorkManager: SyncWorker создаётся фабрикой по умолчанию через reflection
# ----------------------------------------------------------------------------
-keep class ru.tyumen.way.data.sync.SyncWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}

# ----------------------------------------------------------------------------
# MapLibre сохраняет GeoJSON и классы с @Keep через consumer rules.
# Имена JNI-методов и типов их параметров должны совпадать с libmaplibre.so.
-keepclasseswithmembers,includedescriptorclasses class org.maplibre.android.** {
    native <methods>;
}
# JNI создаёт объекты и вызывает обратные методы, в том числе из потока загрузки.
-keep class org.maplibre.android.http.** { *; }
-keep class org.maplibre.android.module.http.** { *; }
-keep class org.maplibre.android.style.sources.** { *; }
-keep class org.maplibre.android.style.layers.** { *; }
-keep class org.maplibre.android.storage.** { *; }
-keep class org.maplibre.geojson.** { *; }

# Compose поставляет правила для runtime и анимаций в AAR. Типизированные
# маршруты Navigation сериализуются через @Serializable (правила выше).
-keepnames @kotlinx.serialization.Serializable class ru.tyumen.way.ui.**

# ----------------------------------------------------------------------------
# Прочее
# ----------------------------------------------------------------------------
-dontwarn java.lang.invoke.**
-dontwarn org.jetbrains.annotations.**
