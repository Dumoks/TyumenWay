# TyumenWay · Тюмень.Путь

**Карта общественного транспорта Тюмени для Android.** Нажмите на остановку, чтобы узнать, когда придёт автобус. Планируете поездку на выходные? Выберите маршрут, направление и дату, чтобы посмотреть расписание.

[Скачать APK v1.2.2](https://github.com/Dumoks/TyumenWay/releases/download/v1.2.2/TyumenWay-v1.2.2-arm64-release.apk) · [Что изменилось](CHANGELOG.md) · [Как устроено приложение](docs/architecture.md)

**Android 8.0+** · **arm64-v8a** · **107 маршрутов** · **1 571 остановка**

| Карта Тюмени | Поиск с размытием Haze | Остановка «ул. Смоленская» |
| :---: | :---: | :---: |
| ![Главный экран с картой Тюмени](docs/images/map.png) | ![Панель поиска с размытием карты](docs/images/search.png) | ![Карточка остановки](docs/images/stop.png) |

*TyumenWay v1.2.2 на Samsung Galaxy S25 в тёмной теме.*

## В дороге

- **Поиск по номеру и названию.** Выберите остановку, чтобы увидеть проходящие маршруты и ближайшие рейсы. В карточке маршрута можно сменить направление и дату.
- **Прогноз каждые 10 секунд.** Пока открыта карточка, приложение обновляет время прибытия. Положение автобуса на карте приблизительное и рассчитывается по прогнозу и линии маршрута.
- **Расписания без сети.** При первом запуске подключитесь к интернету и дождитесь синхронизации. Затем расписания доступны из Room, а база обновляется раз в неделю.
- **Векторная карта OpenFreeMap.** В APK входит 231 обзорный тайл z8–z12. Без сети можно увидеть территорию всех 107 маршрутов Тюмени и 1 571 остановки на дату выпуска. При приближении MapLibre использует четыре встроенных детальных тайла, кэш и сетевые данные.
- **Быстрая геолокация.** С разрешения пользователя карта сразу показывает последнюю известную позицию, затем плавно уточняет её. Без Google Play Services используется системный LocationManager.
- **Material 3 Expressive.** Пружинные анимации и тактильный отклик дополняют светлую и тёмную темы. На Android 12+ доступны адаптивная палитра Monet и живое размытие карты под панелями через Haze.

Приблизьте карту до масштаба 13,5 и найдите три звёздочки. У каждой своя история.

## Стек

| Компонент | Технологии |
| --- | --- |
| Язык и интерфейс | Kotlin, Jetpack Compose, Material 3 Expressive, Haze, Coil |
| Карта и геопозиция | MapLibre Native, OpenFreeMap, Fused Location Provider |
| Данные | Room, DataStore, WorkManager, Coroutines и Flow |
| Сеть | Retrofit, OkHttp, kotlinx.serialization |
| Тесты | JUnit, Robolectric, Compose UI Test |

## Сборка

Установите JDK 25, Android SDK Platform 37.1 и Build-Tools 37.0.0. Укажите путь к SDK через `ANDROID_HOME` или `sdk.dir` в локальном файле `local.properties`.

```bash
git clone https://github.com/Dumoks/TyumenWay.git
cd TyumenWay
```

Для проверки и сборки запустите команду для своей системы.

```powershell
# Windows
.\gradlew.bat test assembleRelease
```

```bash
# Linux / macOS
./gradlew test assembleRelease
```

APK появится в `app/build/outputs/apk/release/TyumenWay-v1.2.2-arm64-release.apk`. Gradle также сохранит локальную копию в `releases/` и обновит [историю выпусков](CHANGELOG.md). Сетевые интеграционные тесты запускаются отдельно с переменной окружения `LIVE_SYNC=true`.

Сборка Release использует R8, удаление неиспользуемых ресурсов и локальный debug-ключ Android. Для обновления установленного пакета `ru.tyumen.way` нужна та же подпись. Ключ в репозиторий не входит.

## Данные и атрибуция

TyumenWay — независимый проект. Расписания и прогнозы предоставляет [Тюменьгортранс](https://tgt72.ru/). Карта — [OpenFreeMap](https://openfreemap.org/), © [OpenMapTiles](https://openmaptiles.org/), © [участники OpenStreetMap](https://www.openstreetmap.org/copyright) (ODbL). Шрифт Noto Sans распространяется по [SIL Open Font License](app/src/main/assets/mapfonts/OFL.txt).
