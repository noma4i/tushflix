# Старое приложение: com.kinopub 1.34

Факты из декомпилированного APK. Пути — под `decompiled/jadx/sources/`,
если не указано иное. Код приложения использует старое приложение только
как образец поведения и API, переноса кода нет.

## Пакет

| Поле | Значение |
| --- | --- |
| Пакет | `com.kinopub` |
| Версия | 1.34 (versionCode 1) |
| SDK | minSdk 21, targetSdk 30 |
| Установлено на ТВ | впервые 2020-12-03, последнее обновление 2026-07-22 |
| Код приложения | 63 Java-файла в `com/kinopub/` (Kotlin + Java, R8) |

## Экраны (`com/kinopub/activity/`)

| Activity | Роль |
| --- | --- |
| `LaunchActivity` | Точка входа лаунчера |
| `ActivateActivity` | Активация устройства (OAuth device code, `http://kino.pub/device`) |
| `RootActivity` | Главный экран (singleTask) |
| `VideoActivity`, `InfoActivity` | Карточка фильма |
| `SeasonActivity`, `EpisodeActivity` | Сериалы: сезоны, эпизоды |
| `PlayerActivity` | Воспроизведение (ExoPlayer 2), дорожки в `com/kinopub/player/` |
| `SearchActivity`, `FilterActivity` | Поиск и фильтры |
| `BookmarksActivity`, `BookmarkActivity` | Папки закладок и содержимое |
| `CollectionsActivity`, `CollectionActivity` | Подборки |
| `CommentsActivity` | Комментарии |
| `TVActivity` | ТВ-каналы (`api/v1/tv`) |
| `com/kinopub/history/HistoryActivity` | История просмотра |
| `ISeeActivity` | Список «смотрю» (уточнить по коду) |
| `SettingsActivity` | Настройки устройства (SSL, HEVC, HDR, 4K, тип стрима, сервер) |
| `SpeedtestActivity` | Замер скорости сервера |

## Сеть

- Базовый URL: `c6/a.java`, метод `v()`, строка Base64 наоборот. Расшифровано:
  `http://cdn-service.online/`.
- Смена базового URL на ходу: `me.jessyan.retrofiturlmanager`.
- DNS over HTTPS: `https://dns.google/dns-query`, bootstrap 8.8.4.4, 8.8.8.8
  (`p5/a.java`, `p5/e.java`).
- Заголовок авторизации: `Authorization: Bearer <access_token>`
  (`p5/a.java:53`).
- Gson в lenient-режиме.
- Хост эндпоинтов `api2/` (`ExtraInterface*`): не найден, смотреть `p5/c.java`,
  `p5/d.java`.

## Авторизация: OAuth 2 device flow (`com/kinopub/api/OathInterface.java`)

| Вызов | Эндпоинт |
| --- | --- |
| Device code | `POST api/oauth2/device?grant_type=device_code&client_id=android&client_secret=...` |
| Опрос токена | `POST api/oauth2/device?grant_type=device_token&...` с `code`, `username`, `timestamp` |
| Refresh | `POST api/oauth2/device?grant_type=refresh_token&...` с `refresh_token` |

Секретный ключ лежит в файле выше. В git не копировать: только локальный
конфиг. Таймеры активации и опрос: `n5/d.java`.

## Основной API (`com/kinopub/api/ApiInterface.java`, префикс `api/v1/`)

| Группа | Эндпоинты |
| --- | --- |
| Пользователь, устройство | `GET user`, `GET device/info`, `GET device/device`, `POST device/notify`, `POST device/{id}/settings`, `POST device/unlink` |
| Каталог | `GET items` (type, sort, page, genre, quality, actor, director, title, `conditions[]`), `GET items/{shortcut}`, `GET items/{id}`, `GET items/search`, `GET items/similar`, `GET items/comments`, `GET items/trailer` |
| Справочники | `GET genres`, `GET countries`, `GET subtitles`, `GET tv` |
| Закладки | `GET bookmarks`, `GET bookmarks/{id}`, `POST bookmarks/create`, `POST bookmarks/add`, `POST bookmarks/remove-item`, `POST bookmarks/remove-folder` |
| Подборки | `GET collections`, `GET collections/view` |
| Просмотр | `GET watching/{type}`, `GET watching/marktime`, `GET watching/toggle` (item, season, video, status), `GET watching/togglewatchlist` |
| История | `GET history`, `POST history/clear-for-item`, `clear-for-media`, `clear-for-season` |

Дополнительный API (`ExtraInterface.java`, `ExtraInterface2.java`):
`api2/v1/backdrop/{id}`, `api2/v1/imdb/{id}`, `api2/v1/upload_report/{filename}`,
`api2/v1.1/items/{id}`, `api2/v1.1/items/search`, `api2/v1.1/items/collections/{id}`,
`api2/v1.1/notifications/*` (push по Firebase-токену).

Модели ответов: обфусцированные классы (`v5/*` и другие) и читаемые
`com/kinopub/history/api/response/`.

## Интеграция с Android TV

- `android.software.leanback`, баннер, тачскрин не требуется.
- Каналы и программы домашнего экрана: `com/kinopub/recommendations/`
  (WorkManager, JobService, `READ/WRITE_EPG_DATA`, `androidx.tvprovider`).
- Глобальный поиск: `com/kinopub/data/VideoProvider.java` (authority
  `com.kinopub`).

## Библиотеки старого приложения

Retrofit 2, OkHttp 3 (+ DoH), Gson, RxJava 2, корутины, ExoPlayer 2, Glide,
Picasso, Fast Android Networking, Room, WorkManager, Paging, Firebase
(Messaging, Analytics, Crashlytics), TedPermission, CircleImageView,
`org.zloy.android.downloader`, компоненты Tubi TV (`com/tubitv`).

## Разрешения, которые не нужны новому приложению

`REQUEST_INSTALL_PACKAGES` (самообновление), `MANAGE_EXTERNAL_STORAGE`,
`WRITE/READ_EXTERNAL_STORAGE`, `SYSTEM_ALERT_WINDOW`, `AD_ID`,
Firebase/C2DM. Оставить только то, что нужно новому функционалу.

## Факты, перенесённые из комментариев кода

- Нормализация громкости в старом приложении отсутствует: grep
  декомпилированных исходников `com.kinopub` не находит LoudnessEnhancer и
  Equalizer. Поэтому новое приложение не делает software-нормализацию и
  просит системный аудиопуть через `CONTENT_TYPE_MOVIE`.
- Выбор потока: файл по качеству, URL по типу стрима — образец `v5/g0.java`.
- Истечение токена как now + expires_in - 60 с — образец `n5/c.java:80`.
- Сбой refresh очищает оба токена — образец `x0/l.java`.
- Опрос активации и таймеры — образец `n5/d.java`.
- Эпизод и видео в старом приложении — два класса с одинаковыми полями:
  `v5/u` (Episode) и `v5/q1` (Video).
- Ответ `device/device` в старом приложении не типизирован (Object).
- Таймауты старого приложения: 120/60, 30/30, 20/15 с.
- Старое приложение писало токены в лог открытым текстом; новое не
  повторяет этого.

## Открытые вопросы

- Хост эндпоинтов `api2/` и как `RetrofitUrlManager` меняет домены.
- Точная роль `ISeeActivity` и `TVActivity`.
- Формат URL потока, HLS против MP4, загрузка субтитров, выбор качества.
- Список дефектов старого приложения (собирать из использования на ТВ).