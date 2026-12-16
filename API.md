# kino.pub API spec (from com.kinopub 1.34)

Source: decompiled TV app 1.34 (`decompiled/jadx/sources/`). Status: static analysis only.
No request in this file was sent to the live server. Every fact has a source path. Items marked UNVERIFIED need a live check.

Type names in brackets (`[v5.c0]`) are the obfuscated Gson classes in `decompiled/jadx/sources/v5/`. Readable names below are ours.

## 1. Transport

| Item | Value | Source |
| --- | --- | --- |
| Default base URL | `http://cdn-service.online/` (reversed Base64 in code) | `c6/a.java:778` |
| Runtime base URL | Firebase Remote Config key `api_server`. Saved in SharedPreferences `api_server`, applied with `RetrofitUrlManager.setGlobalDomain`. Default = value above | `com/kinopub/App.java:96`, `:258`, `com/kinopub/a.java:29`, `d5/d.java:92` |
| Path prefixes | `api/v1/...` (main), `api/oauth2/...` (auth), `api2/v1/...`, `api2/v1.1/...` (extra). All 4 clients use the same base URL | `p5/a.java`, `p5/c.java`, `p5/d.java`, `p5/e.java` |
| JSON | Gson, `setLenient()` | same |
| Auth header | `Authorization: Bearer <access_token>` on main API only | `p5/a.java:53` |
| User-Agent | `kinopub/<versionName> device/<Build.MODEL without spaces> os/Android<release> id/<ANDROID_ID upper> username/<pref user_name>` | `d6/d.java:100-126` |
| User-Agent on | main API, OAuth, `api2/v1.1`. Not on `api2/v1` (`ExtraInterface`) | `p5/a.java`, `p5/e.java`, `p5/c.java`, `p5/d.java` |
| Timeouts main | connect 120 s, read 60 s, HTTP cache 50 MiB | `p5/a.java` |
| Timeouts OAuth | 30 s / 30 s | `p5/e.java` |
| Timeouts api2 | 20 s / 15 s, call 30 s | `p5/c.java`, `p5/d.java` |
| DNS over HTTPS | A DoH client (`dns.google`, bootstrap 8.8.4.4, 8.8.8.8) is built, but the result is discarded (`new ha.c(aVar2);` not assigned). System DNS is in use | `p5/a.java:77-84` |
| Offline check | Interceptor throws `NoConnectivityException` when no network | `p5/b.java` |
| Form posts | `@o` + `@c` = `POST` with `application/x-www-form-urlencoded` fields | `com/kinopub/api/ApiInterface.java` |

Retrofit annotations are obfuscated: `@f` = GET, `@o` = POST, `@t` = query, `@s` = path, `@c` = form field, `@u` = query map, `@y` = full URL, `@a` = body.

Response envelope: most responses carry `status` (Integer). Errors: HTTP status code. 401 triggers token refresh (section 2.3).

## 2. Auth: OAuth 2 device flow

Client: `client_id=android`, `client_secret` = see `com/kinopub/api/OathInterface.java`. Never put the secret in git.
All 3 calls are `POST` with the parameters in the query string, empty body.

### 2.1 Device code

`POST api/oauth2/device?grant_type=device_code&client_id=android&client_secret=<secret>`

Response `DeviceCode` [v5.q]:

| Field | Type |
| --- | --- |
| `code` | String (device code, for polling) |
| `user_code` | String (shown to the user) |
| `verification_uri` | String |
| `interval` | Integer (seconds) |
| `expires_in` | Integer (seconds) |

App behaviour (`n5/d.java`): requests a new code every 7 s for up to 600 s until `user_code` has no `0` and no `O`. HTTP 429 and 504 are ignored (retry on next tick). Other errors show `Код ошибки сервиса: <code>`.
The screen shows the fixed URL `http://kino.pub/device`, not `verification_uri`.

### 2.2 Token polling

`POST api/oauth2/device?grant_type=device_token&client_id=android&client_secret=<secret>&code=<code>&username=<pref user_name>&timestamp=<ms>`

Polling loop (`j4/e.java:52-70`): every `interval + 3` s until `expires_in` ends.
Response `Token` [v5.j1]: `access_token` String, `refresh_token` String, `expires_in` Integer (seconds).
The app stores expiry as `now + expires_in - 60 s` (`n5/c.java:80`).

After the token: `POST api/v1/device/notify` with `title=Android KinoPub`, `hardware=<model>`, `software=Android<release>`. HTTP 200 opens `LaunchActivity` (`n5/c.java`).

### 2.3 Refresh

`POST api/oauth2/device?grant_type=refresh_token&client_id=android&client_secret=<secret>&refresh_token=<token>`

Response: `Token` [v5.j1]. Trigger: OkHttp `Authenticator` on 401 (`x0/l.java`).
Rules in the old app: max 1 refresh per 4 s, a `ReentrantLock` makes parallel requests wait. Refresh failure clears both tokens (user must activate again).

## 3. Main API (`api/v1/`)

Source: `com/kinopub/api/ApiInterface.java`. All calls send the Bearer token.

### 3.1 User and device

| Method | Path | Params | Response |
| --- | --- | --- | --- |
| GET | `user` | - | `UserResponse` [v5.a] |
| GET | `device/info` | - | `DeviceResponse` [v5.r] |
| GET | `device/device` | - | untyped (`Object`) |
| POST | `device/notify` | form `title`, `hardware`, `software` | empty |
| POST | `device/{id}/settings` | form `supportSsl`, `supportHevc`, `supportHdr`, `support4k`, `mixedPlaylist`, `streamingType`, `serverLocation` (all int) | `DeviceResponse` [v5.r] |
| POST | `device/unlink` | - | empty |

### 3.2 Catalog

| Method | Path | Params | Response |
| --- | --- | --- | --- |
| GET | `items` | `type`, `sort`, `page` | `ItemList` [v5.f0] |
| GET | `items` | `type`, `genre`, `sort`, `page` | `ItemList` |
| GET | `items` | `type`, `sort`, `quality`, `page` | `ItemList` |
| GET | `items` | `type`, `page`, query map (`genre`, `sort`, `country`, `subtitles`, `quality`, `finished`), repeated `conditions[]` | `ItemList` |
| GET | `items` | `title`, `type`, `perpage` | `ItemList` |
| GET | `items` | `actor` or `director`, `sort`, `perpage` | `ItemList` |
| GET | `items/{shortcut}` | `type`, `page`, optional `genre` | `ItemList` |
| GET | `items/{id}` | - | `ItemResponse` [v5.l0] |
| GET | `items/search` | `q`, `field`, `perpage` | `ItemList` |
| GET | `items/similar` | `id` | `ItemList` |
| GET | `items/comments` | `id` | `CommentsResponse` [v5.m] |
| GET | `items/trailer` | `sid` | untyped (`Object`) |
| GET | `genres` | - | `GenresResponse` [v5.a0] |
| GET | `countries` | - | `CountriesResponse` [v5.n] |
| GET | `subtitles` | - | `SubtitleLangsResponse` [v5.d1] |
| GET | `tv` | - | `TvResponse` [v5.i1] |

Values used by the app:

| Param | Values | Source |
| --- | --- | --- |
| `type` | `movie`, `serial`, `3D`, `concert`, `documovie`, `docuserial`, `tvshow`. The 4K menu passes `<type>&quality=4k` inside `type` | `b4/b.java:48`, string search |
| `shortcut` | `fresh`, `popular`, `hot` | `b4/b.java:42` |
| `sort` | field + suffix. Fields: `updated`, `year`, `created`, `rating`, `views`, `kinopoisk_rating`, `imdb_rating`. Suffix `-` = descending, empty = ascending. Defaults: `updated-`, `views-`, `year-` (actor/director search) | `r5/a.java:16`, `:95` |
| `genre` | comma-separated genre ids | `RootActivity.java:391` |
| `finished` | `1`, `0` | `r5/a.java:99` |
| `quality` | `4k` | `RootActivity.java:403` |
| `conditions[]` | `kinopoisk_rating=N`, `kinopoisk_rating>=N`, `kinopoisk_rating<=N`, same for `imdb_rating` and `year` (1912 + index), `created>unix_ts` (now, -1 d, -7 d, -30 d, -90 d). The "at least" mode sends `field >= N` with spaces | `RootActivity.java:409-459`, `r5/a.java:103` |
| `items/search` `field` | `title` | call site in `searchItems(..., "title", 200)` |
| `perpage` | 200 | call sites |

### 3.3 Bookmarks

| Method | Path | Params | Response |
| --- | --- | --- | --- |
| GET | `bookmarks` | - | `FoldersResponse` [v5.g] |
| GET | `bookmarks/{id}` | `page` | `FolderItems` [v5.f] |
| POST | `bookmarks/create` | form `title` | `FolderResponse` [v5.x] |
| POST | `bookmarks/add` | form `item`, `folder` | `WatchState` [v5.x0] |
| POST | `bookmarks/remove-item` | form `item`, `folder` | `WatchState` [v5.x0] |
| POST | `bookmarks/remove-folder` | form `folder` | `FolderResponse` [v5.x] |

### 3.4 Collections

| Method | Path | Params | Response |
| --- | --- | --- | --- |
| GET | `collections` | `sort`, `page` | `CollectionList` [v5.k] |
| GET | `collections/view` | `id` | `CollectionView` [v5.j] |

### 3.5 Watching and history

| Method | Path | Params | Response |
| --- | --- | --- | --- |
| GET | `watching/{type}` | `subscribed` (int). Old app: `movies` and `serials`, `subscribed=1` | `WatchingList` [v5.b0] |
| GET | `watching/marktime` | `id`, `video`, `time` (movie) or `id`, `season`, `video`, `time` (series). `time` in seconds | `WatchState` [v5.x0] |
| GET | `watching/toggle` | `id` + optional `season`, `video`, `status`. Old app sends `status=1` (watched) and `-1` | `WatchState` [v5.x0] |
| GET | `watching/togglewatchlist` | `id` | `WatchlistState` [v5.y0] |
| GET | `history` | `page` | `HistoryResponse` (section 5.3) |
| POST | `history/clear-for-item` | query `id` | `HistoryResponse` |
| POST | `history/clear-for-media` | query `id` | empty |
| POST | `history/clear-for-season` | query `id` | `HistoryResponse` |

Note: `marktime` and `toggle` change state but use GET.

### 3.6 Files

`downloadFile(@Url)` and `downloadTextFile(@Url)`: GET of a full URL (subtitles, files). Response = raw body.

## 4. Extra API (`api2/`)

Same base URL as the main API. No Bearer token. UNVERIFIED: whether the current `api_server` serves `api2`.

| Method | Path | Params | Response | Source |
| --- | --- | --- | --- | --- |
| GET | `api2/v1/backdrop/{id}` | `kp_id` | untyped | `ExtraInterface.java` |
| GET | `api2/v1/imdb/{id}` | - | untyped | same |
| POST | `api2/v1/upload_report/{filename}` | raw body | raw | same |
| GET | `api2/v1.1/items/{id}` | - | `ItemResponse` [v5.l0] | `ExtraInterface2.java` |
| GET | `api2/v1.1/items/search` | `q` | `ItemList` [v5.f0] | same |
| GET | `api2/v1.1/items/collections/{id}` | - | `CollectionList` [v5.k] | same |
| GET | `api2/v1.1/notifications/{id}` | `device_token` (Firebase) | `NotificationResponse` [v5.o0] | same |
| GET | `api2/v1.1/notifications/add/{id}` | `device_token` | `NotificationResponse` | same |
| GET | `api2/v1.1/notifications/delete/{id}` | `device_token` | `NotificationResponse` | same |

## 5. Models

All fields are nullable in the old app (boxed types). Unix timestamps are seconds.

### 5.1 Envelopes

| Name [class] | Fields |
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

### 5.2 Entities

| Name [class] | Fields |
| --- | --- |
| `Pagination` [p0] | `total`, `current`, `perpage`, `total_items` |
| `User` [n1] | `username`, `reg_date`, `subscription`: {`active` Boolean, `end_time`, `days` Double} [a1], `settings`: DeviceSettings, `profile`: {`name`, `avatar`} [t0] |
| `Device` [s] | `id`, `title`, `hardware`, `software`, `created`, `updated`, `last_seen`, `is_browser` Boolean, `settings`: DeviceSettings |
| `DeviceSettings` [w0] | `supportSsl`, `supportHevc`, `supportHdr`, `support4k`, `mixedPlaylist`: each {`value` Integer, `label`} [h1, g1, f1, e1, k0]. `serverLocation`: {`type`, `label`, `value`: [{`id`, `label`, `description`, `selected`}]} [v0, p1]. `streamingType`: {`type`, `label`, `value`: [Object]} [z0] |
| `Item` [c0] | `id`, `type`, `subtype`, `title`, `year`, `cast`, `director`, `voice`, `plot`, `genres`: [IdTitle], `countries`: [IdTitle], `langs`, `quality` String, `ac3`, `fps` Float, `age_rating`, `duration`: {`average` Double, `total`} [t], `imdb`, `imdb_rating` Double, `imdb_votes`, `kinopoisk`, `kinopoisk_rating` Double, `kinopoisk_votes`, `rating`, `rating_votes` String, `rating_percentage` String, `views`, `comments`, `posters`: Posters, `trailer`: {`id` String, `url`} [k1], `finished`, `advert`, `poor_quality`, `in_watchlist`, `subscribed` (Boolean), `created_at`, `updated_at`, `subtitles` String, `bookmarks`: [IdTitle], `videos`: [Video], `seasons`: [Season], `total`, `watched`, `new` |
| `Posters` [s0] | `small`, `medium`, `big`, `wide` |
| `Season` [u0] | `title`, `number`, `watching`: WatchMark, `episodes`: [Episode] |
| `Episode` [u] | `id`, `title`, `thumbnail`, `duration`, `tracks`, `number`, `ac3`, `watched`, `watching`: WatchMark, `audios`: [Audio], `subtitles`: [Subtitle], `files`: [File] |
| `Video` [q1] | Same fields as Episode. Used for movies (`Item.videos`) |
| `WatchMark` [s1] | `status`, `time` (seconds) |
| `Audio` [c] | `id`, `index`, `codec`, `channels`, `lang`, `type`: {`id`, `title`, `short_title`} [l1], `author`: {`id`, `title`, `short_title`} [d] |
| `Subtitle` [b1] | `lang`, `shift`, `embed` Boolean, `url` |
| `File` [v] | `codec`, `w`, `h`, `quality` (for example `1080p`), `quality_id`, `url`: StreamUrls |
| `StreamUrls` [m1] | `http`, `hls`, `hls2`, `hls4` |
| `Genre` [z] | `id`, `type`, `title` |
| `IdTitle` [o, y, e, e0] | `id`, `title` |
| `Folder` [w] | `id`, `title`, `views`, `count`, `created`, `updated` |
| `Collection` [i] | `id`, `title`, `watchers`, `views`, `created`, `updated`, `posters`: Posters |
| `Comment` [l] | `id`, `depth`, `unread`, `deleted`, `message`, `created`, `rating` String, `user`: {`id`, `name`, `avatar`} [o1] |
| `TvChannel` [h] | `id`, `name`, `title`, `logos`: {`s`, `m`} [j0], `stream`, `embed`, `current`, `playlist`, `status` (untyped) |

### 5.3 History (`GET api/v1/history`)

Kotlin data classes in `com/kinopub/history/api/response/`. Field name = JSON key. Types are non-null in the old code (`int`), the server may still send null: UNVERIFIED.

| Name | Fields |
| --- | --- |
| `ApiResponse` | `history`: [History], `pagination`: {`current`, `perpage`, `total`, `total_items`} |
| `History` | `counter`, `first_seen`, `last_seen`, `time`, `deleted` Boolean, `item`: HItem, `media`: Media |
| `HItem` | `id`, `type`, `subtype`, `title`, `year`, `cast`, `director`, `voice`, `plot`, `genres`, `countries`, `langs`, `quality` Integer, `ac3`, `duration`: {`average` String, `total` String}, `imdb`, `imdb_rating` String, `imdb_votes`, `kinopoisk`, `kinopoisk_rating` String, `kinopoisk_votes`, `rating`, `rating_votes`, `rating_percentage`, `views`, `comments`, `posters`, `trailer`: {`id` Integer, `file`, `url`}, `finished`, `advert`, `poor_quality`, `in_watchlist`, `subscribed`, `created_at`, `updated_at`, `tracklist`: [{`artists`, `title`, `url`}] |
| `Media` | `id`, `number`, `snumber`, `title`, `thumbnail`, `duration`, `tracks`, `ac3`, `audios`: [Audio], `files`: [{`codec`, `file`, `w`, `h`, `quality`, `quality_id`}], `subtitles`: [{`lang`, `file`, `shift`, `embed`}] |

Note the shape differences between history and catalog: `files[].file` vs `files[].url`, `subtitles[].file` vs `subtitles[].url`, rating types.

## 6. Playback: stream URL choice

Source: `v5/g0.java` method `d(...)`, settings `res/values/arrays.xml:93-116`.

1. Pick a `File` by quality: setting `stream_quality` = `best` (default), `1080p`, `720p`, `480p`. No match or `best` = file with the largest `h` (`d6/w.java:208`).
2. Pick the URL by setting `stream_type` (default `hls4`):
   - `hls4`: `url.hls4`, fallback `url.hls`. With `ac3_auto` on, the app adds `ac3default=1` to the query.
   - `hls2`: `url.hls2`.
   - `hls`: `url.hls`.
   - `http`: `url.http` (or `url.hls4` with a flag).
3. App labels: HLS4 = adaptive, all audio tracks, subtitles (recommended). HLS2 = adaptive, 1 audio, no subtitles. HLS = not adaptive, 1 audio, no subtitles.
4. Progress: `watching/marktime` with position in seconds. Old app setting `next_episode` = autoplay next.

## 7. Defects found in the old client

| Defect | Source |
| --- | --- |
| DoH client is built but not used: DNS block bypass does not work | `p5/a.java:77-84`, `p5/e.java` |
| Device name lookup: condition `length != 2 && split[1]...` is inverted. Lookup in `res/raw/devices` never matches, a line without `=` throws | `n5/c.java:95-99` |
| Activation screen ignores `verification_uri`, shows a fixed `http://kino.pub/device` (plain HTTP) | `n5/d.java:73` |
| Default base URL is plain HTTP | `c6/a.java:778` |
| Filter "at least" mode sends `field >= N` with spaces, other modes without. Server handling UNVERIFIED | `RootActivity.java:418`, `:435`, `:450` |
| State-changing calls use GET (`watching/toggle`, `marktime`, `togglewatchlist`) | `ApiInterface.java` |
| Tokens and refresh are logged in plain text (`need refresh token: ...`) | `x0/l.java` |

## 8. Open items (need live checks)

1. Current value of Remote Config `api_server`. The TV app data is not readable without root. Get it from a live Remote Config fetch or from traffic.
2. Whether `api2/` endpoints still answer on the current host.
3. Real JSON for untyped responses: `device/device`, `items/trailer`, `api2/v1/backdrop`, `api2/v1/imdb`, `DeviceSettings.streamingType.value`.
4. Error body format (non-2xx).
5. Nullability of every field.

A live check needs a token from a device activation. Do that only with the owner's approval.
