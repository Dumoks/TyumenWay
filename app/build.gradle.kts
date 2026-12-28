import java.util.Properties
import com.android.build.api.variant.FilterConfiguration
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

val appVersionName = "1.4.0"

android {
    namespace = "ru.tyumen.way"

    // Современные AndroidX (Compose BOM 2026.12, Core 1.20, OkHttp 5.5) требуют
    // компиляции против API 37.1. targetSdk при этом остаётся 36.
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.dumoks.tyumenway"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = appVersionName

        vectorDrawables {
            useSupportLibrary = false
        }

        buildConfigField("String", "API_BASE_URL", "\"https://api.tgt72.ru/api/v5/\"")
        buildConfigField("String", "DATA_SOURCE_HOST", "\"api.tgt72.ru\"")
        buildConfigField("String", "DATA_SOURCE_URL", "\"https://tgt72.ru/\"")
        buildConfigField("int", "SYNC_INTERVAL_DAYS", "7")
        buildConfigField("int", "MAX_SYNC_NETWORK_PARALLELISM", "12")
    }

    splits.abi {
        isEnable = true
        reset()
        include("arm64-v8a", "armeabi-v7a")
        isUniversalApk = true
    }

    flavorDimensions += "channel"
    productFlavors {
        for (channel in listOf("github", "galaxystore")) {
            create(channel) {
                dimension = "channel"
                buildConfigField("boolean", "ENABLE_GITHUB_UPDATER", (channel == "github").toString())
            }
        }
    }

    val propertiesFile = rootProject.file("keystore.properties")
    val keys = Properties()
    if (propertiesFile.isFile) propertiesFile.inputStream().use { keys.load(it) }
    val keyFile = keys.getProperty("storeFile")?.let { rootProject.file(it) }
    val releaseKey = signingConfigs.create("release") {
        if (keyFile?.isFile == true) {
            storeFile = keyFile
            storePassword = keys.getProperty("storePassword")
            keyAlias = keys.getProperty("keyAlias")
            keyPassword = keys.getProperty("keyPassword")
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            signingConfig = if (keyFile?.isFile == true) releaseKey else signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    // Оставляем в APK только русскую и английскую локали — все остальные
    // переводы из AndroidX/Room/MapLibre вырезаются на этапе упаковки.
    androidResources {
        localeFilters += listOf("ru", "en")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
            freeCompilerArgs.add("-opt-in=kotlin.RequiresOptIn")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // Сжимаем libmaplibre.so внутри APK: это экономит ~8 МБ размера дистрибутива.
        // При установке библиотека распаковывается системой (android:extractNativeLibs).
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/DEPENDENCIES",
                "META-INF/*.kotlin_module",
                "META-INF/*.version",
                "kotlin-tooling-metadata.json",
                "DebugProbesKt.bin",
            )
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                test.maxHeapSize = "2g"
                val liveSync = (System.getenv("LIVE_SYNC") ?: System.getProperty("liveSync")) == "true"
                test.systemProperty("liveSync", liveSync.toString())
                // Сетевой live-тест под Robolectric не запускается в обычном прогоне:
                // он требователен к сети и занимает несколько минут.
                if (!liveSync) {
                    test.filter.excludeTestsMatching("*Live*IntegrationTest")
                }
            }
        }
    }
}

androidComponents.beforeVariants { variant ->
    variant.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
}

androidComponents.onVariants { variant ->
    val type = variant.buildType
    variant.outputs.forEach { output ->
        val abi = output.filters.find { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
        val (label, offset) = when (abi) {
            "arm64-v8a" -> "arm64" to 2
            "armeabi-v7a" -> "armv7" to 1
            null -> "universal" to 0
            else -> error("Unsupported ABI $abi")
        }
        output.versionCode.set(output.versionCode.get() * 10 + offset)
        val channel = if (variant.flavorName == "github") "" else "-galaxystore"
        output.outputFileName.set("TyumenWay-v$appVersionName$channel-$label-$type.apk")
    }
}

val updateChangelog = tasks.register("updateChangelog") {
    val version = appVersionName
    val notes = rootProject.layout.projectDirectory.file("releases/v$appVersionName.md").asFile
    val history = rootProject.layout.projectDirectory.file("CHANGELOG.md").asFile
    inputs.file(notes)
    inputs.property("version", appVersionName)
    outputs.file(history)
    doLast {
        val entry = notes.readText().trim()
        require(entry.startsWith("## v$version — ") && entry.contains("\n- ")) {
            "Проверьте заголовок и список изменений в ${notes.name}"
        }
        val old = if (history.exists()) history.readText() else ""
        val sections = old.split(Regex("(?m)(?=^## v)"))
            .filter { it.startsWith("## v") && !it.startsWith("## v$version — ") }
        val content = (listOf("# TyumenWay", entry) + sections.map { it.trim() }).joinToString("\n\n") + "\n"
        if (old != content) history.writeText(content)
    }
}

tasks.matching { it.name.matches(Regex("assemble(Github|Galaxystore)?(Release|Debug)")) }.configureEach {
    dependsOn(updateChangelog)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)

    // Compose + Material 3 (динамические цвета Monet)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("dev.chrisbanes.haze:haze:1.7.3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // AndroidX core, lifecycle, navigation
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("com.google.android.gms:play-services-location:21.4.0")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.navigation:navigation-compose:2.10.2")

    // Room — локальная офлайн-база
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    // WorkManager — фоновое обновление базы
    implementation("androidx.work:work-runtime-ktx:2.12.0")

    // DataStore — пользовательские настройки
    implementation("androidx.datastore:datastore-preferences:1.3.0")

    // Сеть: Retrofit + OkHttp + kotlinx.serialization
    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("com.squareup.retrofit2:converter-kotlinx-serialization:3.0.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // Карта: MapLibre Android SDK (OpenGL ES — максимальная совместимость устройств)
    implementation("org.maplibre.gl:android-sdk-opengl:13.8.1")

    // Изображения
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.7.0")

    // Тесты
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
