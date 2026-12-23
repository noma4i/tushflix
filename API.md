# Спецификация API kino.pub (по com.kinopub 1.34)

Источник: декомпилированное TV-приложение 1.34 (`decompiled/jadx/sources/`). Статус: только статический анализ.
Ни один запрос из этого файла не отправлялся на живой сервер. У каждого факта есть путь к источнику. Пункты с пометкой UNVERIFIED нужно проверить вживую.

Имена типов в скобках (`[v5.c0]`) - обфусцированные классы Gson в `decompiled/jadx/sources/v5/`. Читаемые имена ниже - наши.

## 1. Транспорт

| Пункт | Значение | Источник |
| --- | --- | --- |
| Базовый URL по умолчанию | `http://cdn-service.online/` (перевёрнутый Base64 в коде) | `c6/a.java:778` |
| Базовый URL в рантайме | Ключ `api_server` из Firebase Remote Config. Сохраняется в SharedPreferences `api_server`, применяется через `RetrofitUrlManager.setGlobalDomain`. По умолчанию = значение выше | `com/kinopub/App.java:96`, `:258`, `com/kinopub/a.java:29`, `d5/d.java:92` |
| Префиксы путей | `api/v1/...` (основной), `api/oauth2/...` (авторизация), `api2/v1/...`, `api2/v1.1/...` (дополнительный). Все 4 клиента используют один базовый URL | `p5/a.java`, `p5/c.java`, `p5/d.java`, `p5/e.java` |
| JSON | Gson, `setLenient()` | там же |
| Заголовок авторизации | `Authorization: Bearer <access_token>` только в основном API | `p5/a.java:53` |
| User-Agent | `kinopub/<versionName> device/<Build.MODEL without spaces> os/Android<release> id/<ANDROID_ID upper> username/<pref user_name>` | `d6/d.java:100-126` |
| User-Agent где | основном API, OAuth, `api2/v1.1`. Не на `api2/v1` (`ExtraInterface`) | `p5/a.java`, `p5/e.java`, `p5/c.java`, `p5/d.java` |
| Таймауты основного | соединение 120 с, чтение 60 с, HTTP-кэш 50 МиБ | `p5/a.java` |
| Таймауты OAuth | 30 с / 30 с | `p5/e.java` |
| Таймауты api2 | 20 с / 15 с, вызов 30 с | `p5/c.java`, `p5/d.java` |
| DNS over HTTPS | DoH-клиент (`dns.google`, bootstrap 8.8.4.4, 8.8.8.8) создан, но результат отбрасывается (`new ha.c(aVar2);` не присваивается). Используется системный DNS | `p5/a.java:77-84` |
| Проверка офлайн | Interceptor выбрасывает `NoConnectivityException` при отсутствии сети | `p5/b.java` |
| Form-запросы | `@o` + `@c` = `POST` с полями `application/x-www-form-urlencoded` | `com/kinopub/api/ApiInterface.java` |

Аннотации Retrofit обфусцированы: `@f` = GET, `@o` = POST, `@t` = query, `@s` = path, `@c` = поле формы, `@u` = карта query, `@y` = полный URL, `@a` = тело.

Конверт ответа: в большинстве ответов есть `status` (Integer). Ошибки: HTTP-код статуса. 401 запускает обновление токена (раздел 2.3).

## 2. Авторизация: OAuth 2 device flow

Клиент: `client_id=android`, `client_secret` - см. `com/kinopub/api/OathInterface.java`. Никогда не кладите секрет в git.
Все 3 вызова - `POST` с параметрами в query string и пустым телом.

### 2.1 Код устройства

`POST api/oauth2/device?grant_type=device_code&client_id=android&client_secret=<secret>`

Ответ `DeviceCode` [v5.q]:

| Поле | Тип |
| --- | --- |
| `code` | String (код устройства, для опроса) |
| `user_code` | String (показывается пользователю) |
| `verification_uri` | String |
| `interval` | Integer (секунды) |
| `expires_in` | Integer (секунды) |

Поведение приложения (`n5/d.java`): новый код каждые 7 с, максимум 600 с, пока в `user_code` нет `0` и `O`. HTTP 429 и 504 игнорируются (повтор на следующем шаге). Другие ошибки показывают `Код ошибки сервиса: <code>`.
Экран показывает фиксированный URL `http://kino.pub/device`, а не `verification_uri`.

### 2.2 Опрос токена

`POST api/oauth2/device?grant_type=device_token&client_id=android&client_secret=<secret>&code=<code>&username=<pref user_name>&timestamp=<ms>`

Цикл опроса (`j4/e.java:52-70`): каждые `interval + 3` с, пока не истечёт `expires_in`.
Ответ `Token` [v5.j1]: `access_token` String, `refresh_token` String, `expires_in` Integer (секунды).
Приложение хранит срок жизни как `now + expires_in - 60 s` (`n5/c.java:80`).

После получения токена: `POST api/v1/device/notify` с `title=Android KinoPub`, `hardware=<model>`, `software=Android<release>`. HTTP 200 открывает `LaunchActivity` (`n5/c.java`).

### 2.3 Обновление токена

`POST api/oauth2/device?grant_type=refresh_token&client_id=android&client_secret=<secret>&refresh_token=<token>`

Ответ: `Token` [v5.j1]. Триггер: OkHttp `Authenticator` на 401 (`x0/l.java`).
Правила в старом приложении: не больше 1 обновления в 4 с, `ReentrantLock` задерживает параллельные запросы. Сбой обновления очищает оба токена (нужна повторная активация).

## 3. Основной API (`api/v1/`)

Источник: `com/kinopub/api/ApiInterface.java`. Все вызовы отправляют Bearer-токен.

### 3.1 Пользователь и устройство

| Метод | Путь | Параметры | Ответ |
| --- | --- | --- | --- |
| GET | `user` | - | `UserResponse` [v5.a] |
| GET | `device/info` | - | `DeviceResponse` [v5.r] |
| GET | `device/device` | - | без типа (`Object`) |
| POST | `device/notify` | form `title`, `hardware`, `software` | пусто |
| POST | `device/{id}/settings` | form `supportSsl`, `supportHevc`, `supportHdr`, `support4k`, `mixedPlaylist`, `streamingType`, `serverLocation` (все int) | `DeviceResponse` [v5.r] |
| POST | `device/unlink` | - | пусто |

### 3.2 Каталог

| Метод | Путь | Параметры | Ответ |
| --- | --- | --- | --- |
| GET | `items` | `type`, `sort`, `page` | `ItemList` [v5.f0] |
| GET | `items` | `type`, `genre`, `sort`, `page` | `ItemList` |
| GET | `items` | `type`, `sort`, `quality`, `page` | `ItemList` |
| GET | `items` | `type`, `page`, карта query (`genre`, `sort`, `country`, `subtitles`, `quality`, `finished`), повторяющийся `conditions[]` | `ItemList` |
| GET | `items` | `title`, `type`, `perpage` | `ItemList` |
| GET | `items` | `actor` или `director`, `sort`, `perpage` | `ItemList` |
| GET | `items/{shortcut}` | `type`, `page`, опциональный `genre` | `ItemList` |
| GET | `items/{id}` | - | `ItemResponse` [v5.l0] |
| GET | `items/search` | `q`, `field`, `perpage` | `ItemList` |
| GET | `items/similar` | `id` | `ItemList` |
| GET | `items/comments` | `id` | `CommentsResponse` [v5.m] |
| GET | `items/trailer` | `sid` | без типа (`Object`) |
| GET | `genres` | - | `GenresResponse` [v5.a0] |
| GET | `countries` | - | `CountriesResponse` [v5.n] |
| GET | `subtitles` | - | `SubtitleLangsResponse` [v5.d1] |
| GET | `tv` | - | `TvResponse` [v5.i1] |

Значения, которые использует приложение:

| Параметр | Значения | Источник |
| --- | --- | --- |
| `type` | `movie`, `serial`, `3D`, `concert`, `documovie`, `docuserial`, `tvshow`. Меню 4K передаёт `<type>&quality=4k` внутри `type` | `b4/b.java:48`, поиск по строкам |
| `shortcut` | `fresh`, `popular`, `hot` | `b4/b.java:42` |
| `sort` | поле + суффикс. Поля: `updated`, `year`, `created`, `rating`, `views`, `kinopoisk_rating`, `imdb_rating`. Суффикс `-` = по убыванию, пусто = по возрастанию. По умолчанию: `updated-`, `views-`, `year-` (поиск по актёру или режиссёру) | `r5/a.java:16`, `:95` |
| `genre` | id жанров через запятую, 25 = аниме. Исключить жанр нельзя: `genre=-25` даёт пустой список, `genre!=25`, `not_genre`, `exclude_genre`, `conditions[]=genre!=25` не действуют | `RootActivity.java:391`, живая проверка 2026-12-22 |
| `finished` | `1`, `0` | `r5/a.java:99` |
| `quality` | `4k` | `RootActivity.java:403` |
| `conditions[]` | `kinopoisk_rating=N`, `kinopoisk_rating>=N`, `kinopoisk_rating<=N`, то же для `imdb_rating` и `year` (1912 + индекс), `created>unix_ts` (сейчас, -1 дн, -7 дн, -30 дн, -90 дн). Режим "как минимум" отправляет `field >= N` с пробелами | `RootActivity.java:409-459`, `r5/a.java:103` |
| `items/search` `field` | `title` | место вызова в `searchItems(..., "title", 200)` |
| `perpage` | 200 | места вызова |

### 3.3 Закладки

| Метод | Путь | Параметры | Ответ |
| --- | --- | --- | --- |
| GET | `bookmarks` | - | `FoldersResponse` [v5.g] |
| GET | `bookmarks/{id}` | `page` | `FolderItems` [v5.f] |
| POST | `bookmarks/create` | form `title` | `FolderResponse` [v5.x] |
| POST | `bookmarks/add` | form `item`, `folder` | `WatchState` [v5.x0] |
| POST | `bookmarks/remove-item` | form `item`, `folder` | `WatchState` [v5.x0] |
| POST | `bookmarks/remove-folder` | form `folder` | `FolderResponse` [v5.x] |

### 3.4 Коллекции

| Метод | Путь | Параметры | Ответ |
| --- | --- | --- | --- |
| GET | `collections` | `sort`, `page` | `CollectionList` [v5.k] |
| GET | `collections/view` | `id` | `CollectionView` [v5.j] |

### 3.5 Просмотр и история

| Метод | Путь | Параметры | Ответ |
| --- | --- | --- | --- |
| GET | `watching/{type}` | `subscribed` (int). Старое приложение: `movies` и `serials`, `subscribed=1` | `WatchingList` [v5.b0] |
| GET | `watching/marktime` | `id`, `video`, `time` (фильм) или `id`, `season`, `video`, `time` (сериал). `time` в секундах | `WatchState` [v5.x0]. Тело `null` при HTTP 200 = сервер ничего не сохранил (начало фильма, точная граница неизвестна), это не ошибка сети или входа |
| GET | `watching/toggle` | `id` + опционально `season`, `video`, `status`. Старое приложение отправляет `status=1` (просмотрено) и `-1` | `WatchState` [v5.x0] |
| GET | `watching/togglewatchlist` | `id` | `WatchlistState` [v5.y0] |
| GET | `history` | `page` | `HistoryResponse` (раздел 5.3) |
| POST | `history/clear-for-item` | query `id` | `HistoryResponse` |
| POST | `history/clear-for-media` | query `id` | пусто |
| POST | `history/clear-for-season` | query `id` | `HistoryResponse` |

Примечание: `marktime` и `toggle` меняют состояние, но используют GET.

### 3.6 Файлы

`downloadFile(@Url)` и `downloadTextFile(@Url)`: GET полного URL (субтитры, файлы). Ответ = сырое тело.

## 4. Дополнительный API (`api2/`)

Тот же базовый URL, что и у основного API. Без Bearer-токена. UNVERIFIED: отвечает ли текущий `api_server` на `api2`.

| Метод | Путь | Параметры | Ответ | Источник |
| --- | --- | --- | --- | --- |
| GET | `api2/v1/backdrop/{id}` | `kp_id` | без типа | `ExtraInterface.java` |
| GET | `api2/v1/imdb/{id}` | - | без типа | там же |
| POST | `api2/v1/upload_report/{filename}` | сырое тело | сырой ответ | там же |
| GET | `api2/v1.1/items/{id}` | - | `ItemResponse` [v5.l0] | `ExtraInterface2.java` |
| GET | `api2/v1.1/items/search` | `q` | `ItemList` [v5.f0] | там же |
| GET | `api2/v1.1/items/collections/{id}` | - | `CollectionList` [v5.k] | там же |
| GET | `api2/v1.1/notifications/{id}` | `device_token` (Firebase) | `NotificationResponse` [v5.o0] | там же |
| GET | `api2/v1.1/notifications/add/{id}` | `device_token` | `NotificationResponse` | там же |
| GET | `api2/v1.1/notifications/delete/{id}` | `device_token` | `NotificationResponse` | там же |

## 5. Модели

Все поля nullable в старом приложении (boxed-типы). Unix-время в секундах.

### 5.1 Конверты

| Имя [класс] | Поля |
| --- | --- |
| `UserResponse` [a] | `status`, `user`: User |
| `DeviceResponse` [r] | `status`, `device`: Device |
| `ItemList` [f0] | `status`, `items`: [Item], `pagination`: Pagination |
| `ItemResponse` [l0] | `status`, `item`: Item |
| `WatchingList` [b0] | `status`, `items`: [Item] |
| `GenresResponse` [a0] | `status`, `items`: [Genre] |
| `CountriesResponse` [n] | `status`, `items`: [IdTitle] |
| `SubtitleLangsResponse` [d1] | `status`, `items`: [{`id` String, `title`}] |
| `TvResponse` [i1] | `status`, `channels`: [TvChannel] |
| `CommentsResponse` [m] | `status`, `item`: {`id`, `title`}, `comments`: [Comment] |
| `FoldersResponse` [g] | `status`, `items`: [Folder] |
| `FolderItems` [f] | `status`, `folder`: Folder, `items`: [Item], `pagination` |
| `FolderResponse` [x] | `status`, `folder`: Folder |
| `CollectionList` [k] | `status`, `items`: [Collection], `pagination` |
| `CollectionView` [j] | `status`, `collection`: Collection, `items`: [Item] |
| `WatchState` [x0] | `status`, `watched` Integer, `watching`: WatchMark |
| `WatchlistState` [y0] | `status`, `watching` Boolean |
| `NotificationResponse` [o0] | `status`, `notification`: {`notification_added` Double, `notification_added_str`, `notification_type_id`} |

### 5.2 Сущности

| Имя [класс] | Поля |
| --- | --- |
| `Pagination` [p0] | `total`, `current`, `perpage`, `total_items` |
| `User` [n1] | `username`, `reg_date`, `subscription`: {`active` Boolean, `end_time`, `days` Double} [a1], `settings`: DeviceSettings, `profile`: {`name`, `avatar`} [t0] |
| `Device` [s] | `id`, `title`, `hardware`, `software`, `created`, `updated`, `last_seen`, `is_browser` Boolean, `settings`: DeviceSettings |
| `DeviceSettings` [w0] | `supportSsl`, `supportHevc`, `supportHdr`, `support4k`, `mixedPlaylist`: каждое {`value` Integer, `label`} [h1, g1, f1, e1, k0]. `serverLocation`: {`type`, `label`, `value`: [{`id`, `label`, `description`, `selected`}]} [v0, p1]. `streamingType`: {`type`, `label`, `value`: [Object]} [z0] |
| `Item` [c0] | `id`, `type`, `subtype`, `title`, `year`, `cast`, `director`, `voice`, `plot`, `genres`: [IdTitle], `countries`: [IdTitle], `langs`, `quality` String, `ac3`, `fps` Float, `age_rating`, `duration`: {`average` Double, `total`} [t], `imdb`, `imdb_rating` Double, `imdb_votes`, `kinopoisk`, `kinopoisk_rating` Double, `kinopoisk_votes`, `rating`, `rating_votes` String, `rating_percentage` String, `views`, `comments`, `posters`: Posters, `trailer`: {`id` String, `url`} [k1], `finished`, `advert`, `poor_quality`, `in_watchlist`, `subscribed` (Boolean), `created_at`, `updated_at`, `subtitles` String, `bookmarks`: [IdTitle], `videos`: [Video], `seasons`: [Season], `total`, `watched`, `new` |
| `Posters` [s0] | `small`, `medium`, `big`, `wide` |
| `Season` [u0] | `title`, `number`, `watching`: WatchMark, `episodes`: [Episode] |
| `Episode` [u] | `id`, `title`, `thumbnail`, `duration`, `tracks`, `number`, `ac3`, `watched`, `watching`: WatchMark, `audios`: [Audio], `subtitles`: [Subtitle], `files`: [File] |
| `Video` [q1] | Те же поля, что и у Episode. Используется для фильмов (`Item.videos`) |
| `WatchMark` [s1] | `status`, `time` (секунды) |
| `Audio` [c] | `id`, `index`, `codec`, `channels`, `lang`, `type`: {`id`, `title`, `short_title`} [l1], `author`: {`id`, `title`, `short_title`} [d] |
| `Subtitle` [b1] | `lang`, `shift`, `embed` Boolean, `url` |
| `File` [v] | `codec`, `w`, `h`, `quality` (например `1080p`), `quality_id`, `url`: StreamUrls |
| `StreamUrls` [m1] | `http`, `hls`, `hls2`, `hls4` |
| `Genre` [z] | `id`, `type`, `title` |
| `IdTitle` [o, y, e, e0] | `id`, `title` |
| `Folder` [w] | `id`, `title`, `views`, `count`, `created`, `updated` |
| `Collection` [i] | `id`, `title`, `watchers`, `views`, `created`, `updated`, `posters`: Posters |
| `Comment` [l] | `id`, `depth`, `unread`, `deleted`, `message`, `created`, `rating` String, `user`: {`id`, `name`, `avatar`} [o1] |
| `TvChannel` [h] | `id`, `name`, `title`, `logos`: {`s`, `m`} [j0], `stream`, `embed`, `current`, `playlist`, `status` (без типа) |

### 5.3 История (`GET api/v1/history`)

Kotlin data classes в `com/kinopub/history/api/response/`. Имя поля = ключ JSON. Типы non-null в старом коде (`int`), сервер всё ещё может прислать null: UNVERIFIED.

| Имя | Поля |
| --- | --- |
| `ApiResponse` | `history`: [History], `pagination`: {`current`, `perpage`, `total`, `total_items`} |
| `History` | `counter`, `first_seen`, `last_seen`, `time`, `deleted` Boolean, `item`: HItem, `media`: Media |
| `HItem` | `id`, `type`, `subtype`, `title`, `year`, `cast`, `director`, `voice`, `plot`, `genres`, `countries`, `langs`, `quality` Integer, `ac3`, `duration`: {`average` String, `total` String}, `imdb`, `imdb_rating` String, `imdb_votes`, `kinopoisk`, `kinopoisk_rating` String, `kinopoisk_votes`, `rating`, `rating_votes`, `rating_percentage`, `views`, `comments`, `posters`, `trailer`: {`id` Integer, `file`, `url`}, `finished`, `advert`, `poor_quality`, `in_watchlist`, `subscribed`, `created_at`, `updated_at`, `tracklist`: [{`artists`, `title`, `url`}] |
| `Media` | `id`, `number`, `snumber`, `title`, `thumbnail`, `duration`, `tracks`, `ac3`, `audios`: [Audio], `files`: [{`codec`, `file`, `w`, `h`, `quality`, `quality_id`}], `subtitles`: [{`lang`, `file`, `shift`, `embed`}] |

Отличия формы между историей и каталогом: `files[].file` против `files[].url`, `subtitles[].file` против `subtitles[].url`, типы рейтинга.

## 6. Воспроизведение: выбор URL потока

Источник: метод `d(...)` в `v5/g0.java`, настройки `res/values/arrays.xml:93-116`.

1. Выбор `File` по качеству: настройка `stream_quality` = `best` (по умолчанию), `1080p`, `720p`, `480p`. Нет совпадения или `best` = файл с наибольшим `h` (`d6/w.java:208`).
2. Выбор URL по настройке `stream_type` (по умолчанию `hls4`):
   - `hls4`: `url.hls4`, fallback `url.hls`. При включённом `ac3_auto` приложение добавляет `ac3default=1` в query.
   - `hls2`: `url.hls2`.
   - `hls`: `url.hls`.
   - `http`: `url.http` (или `url.hls4` с флагом).
3. Названия в приложении: HLS4 = адаптивный, все аудиодорожки, субтитры (рекомендуется). HLS2 = адаптивный, 1 аудио, без субтитров. HLS = не адаптивный, 1 аудио, без субтитров.
4. Прогресс: `watching/marktime` с позицией в секундах. Настройка старого приложения `next_episode` = автовоспроизведение следующего.

## 7. Дефекты старого клиента

| Дефект | Источник |
| --- | --- |
| DoH-клиент создан, но не используется: обход DNS-блока не работает | `p5/a.java:77-84`, `p5/e.java` |
| Поиск имени устройства: условие `length != 2 && split[1]...` инвертировано. Поиск в `res/raw/devices` никогда не совпадает, строка без `=` бросает исключение | `n5/c.java:95-99` |
| Экран активации игнорирует `verification_uri`, показывает фиксированный `http://kino.pub/device` (обычный HTTP) | `n5/d.java:73` |
| Базовый URL по умолчанию - обычный HTTP | `c6/a.java:778` |
| Фильтр: режим "как минимум" отправляет `field >= N` с пробелами, остальные режимы без пробелов. Обработка на сервере UNVERIFIED | `RootActivity.java:418`, `:435`, `:450` |
| Вызовы, меняющие состояние, используют GET (`watching/toggle`, `marktime`, `togglewatchlist`) | `ApiInterface.java` |
| Токены и обновление пишутся в лог открытым текстом (`need refresh token: ...`) | `x0/l.java` |

## 8. Открытые вопросы (нужны живые проверки)

1. Текущее значение `api_server` в Remote Config. Данные TV-приложения не читаются без root. Получить из живого запроса Remote Config или из трафика.
2. Отвечают ли эндпоинты `api2/` на текущем хосте.
3. Реальный JSON для ответов без типа: `device/device`, `items/trailer`, `api2/v1/backdrop`, `api2/v1/imdb`, `DeviceSettings.streamingType.value`.
4. Формат тела ошибки (не 2xx).
5. Nullable каждого поля.

Живая проверка требует токена с активации устройства. Делать только с согласия владельца.
