# Old app: com.kinopub 1.34

Facts from the decompiled APK. Paths are under `decompiled/jadx/sources/` unless noted.

## Package

| Field | Value |
| --- | --- |
| Package | `com.kinopub` |
| Version | 1.34 (versionCode 1) |
| SDK | minSdk 21, targetSdk 30 |
| Installed on TV | first 2020-12-03, last update 2026-07-22 |
| App code | 63 Java files in `com/kinopub/` (Kotlin + Java origin, R8 obfuscated) |

## Screens (`com/kinopub/activity/`)

| Activity | Role (from name, check in code) |
| --- | --- |
| `LaunchActivity` | Launcher entry |
| `ActivateActivity` | Device activation (OAuth device code, `http://kino.pub/device`) |
| `RootActivity` | Main screen (singleTask) |
| `VideoActivity`, `InfoActivity` | Item details |
| `SeasonActivity`, `EpisodeActivity` | Series: seasons, episodes |
| `PlayerActivity` | Playback (ExoPlayer 2), track selection in `com/kinopub/player/` |
| `SearchActivity`, `FilterActivity` | Search and filters |
| `BookmarksActivity`, `BookmarkActivity` | Bookmark folders and items |
| `CollectionsActivity`, `CollectionActivity` | Collections |
| `CommentsActivity` | Comments |
| `TVActivity` | TV channels (`api/v1/tv`) |
| `com/kinopub/history/HistoryActivity` | Watch history |
| `ISeeActivity` | Watching list (check in code) |
| `SettingsActivity` | Device settings (SSL, HEVC, HDR, 4K, streaming type, server location) |
| `SpeedtestActivity` | Server speed test |

## Network

- Base URL: `c6/a.java` method `v()`, a reversed Base64 string. Decoded: `http://cdn-service.online/`.
- Runtime base URL switch: `me.jessyan.retrofiturlmanager` (`RetrofitUrlManager`). Check where the URL changes.
- DNS over HTTPS: `https://dns.google/dns-query` with bootstrap 8.8.4.4, 8.8.8.8 (`p5/a.java`, `p5/e.java`).
- Auth header: `Authorization: Bearer <access_token>` (`p5/a.java:53`).
- Gson in lenient mode.
- Host for `api2/` endpoints (`ExtraInterface*`): not found yet. Check `p5/c.java`, `p5/d.java`.

## Auth: OAuth 2 device flow (`com/kinopub/api/OathInterface.java`)

| Call | Endpoint |
| --- | --- |
| Device code | `POST api/oauth2/device?grant_type=device_code&client_id=android&client_secret=...` |
| Poll token | `POST api/oauth2/device?grant_type=device_token&...` with `code`, `username`, `timestamp` |
| Refresh | `POST api/oauth2/device?grant_type=refresh_token&...` with `refresh_token` |

The client secret is in the file above. Do not copy it into git: keep it in local config.
Activation timer and polling: `n5/d.java`.

## Main API (`com/kinopub/api/ApiInterface.java`, prefix `api/v1/`)

| Group | Endpoints |
| --- | --- |
| User, device | `GET user`, `GET device/info`, `GET device/device`, `POST device/notify`, `POST device/{id}/settings`, `POST device/unlink` |
| Catalog | `GET items` (type, sort, page, genre, quality, actor, director, title, `conditions[]`), `GET items/{shortcut}`, `GET items/{id}`, `GET items/search`, `GET items/similar`, `GET items/comments`, `GET items/trailer` |
| Reference | `GET genres`, `GET countries`, `GET subtitles`, `GET tv` |
| Bookmarks | `GET bookmarks`, `GET bookmarks/{id}`, `POST bookmarks/create`, `POST bookmarks/add`, `POST bookmarks/remove-item`, `POST bookmarks/remove-folder` |
| Collections | `GET collections`, `GET collections/view` |
| Watching | `GET watching/{type}`, `GET watching/marktime`, `GET watching/toggle` (item, season, video, status), `GET watching/togglewatchlist` |
| History | `GET history`, `POST history/clear-for-item`, `clear-for-media`, `clear-for-season` |

Extra API (`ExtraInterface.java`, `ExtraInterface2.java`): `api2/v1/backdrop/{id}`, `api2/v1/imdb/{id}`, `api2/v1/upload_report/{filename}`, `api2/v1.1/items/{id}`, `api2/v1.1/items/search`, `api2/v1.1/items/collections/{id}`, `api2/v1.1/notifications/*` (push by Firebase token).

Response models: obfuscated classes (`v5/*` and others) plus readable `com/kinopub/history/api/response/`.

## Android TV integration

- `android.software.leanback`, banner, touchscreen not required.
- Home screen channels and programs: `com/kinopub/recommendations/` (WorkManager, JobService, `READ/WRITE_EPG_DATA`, `androidx.tvprovider`).
- Global search provider: `com/kinopub/data/VideoProvider.java` (authority `com.kinopub`).

## Libraries in the old app

Retrofit 2, OkHttp 3 (+ DoH), Gson, RxJava 2, coroutines, ExoPlayer 2, Glide, Picasso, Fast Android Networking, Room, WorkManager, Paging, Firebase (Messaging, Analytics, Crashlytics settings), TedPermission, CircleImageView, `org.zloy.android.downloader`, Tubi TV components (`com/tubitv`).

## Permissions to drop in the rewrite

`REQUEST_INSTALL_PACKAGES` (self-update), `MANAGE_EXTERNAL_STORAGE`, `WRITE/READ_EXTERNAL_STORAGE`, `SYSTEM_ALERT_WINDOW`, `AD_ID`, Firebase/C2DM. Keep only what the new features need.

## Open questions

- Host of `api2/` endpoints and how `RetrofitUrlManager` switches domains.
- Exact role of `ISeeActivity` and `TVActivity`.
- Stream URL format, HLS vs MP4, subtitle loading, quality selection.
- List of defects in the old app (collect from use on the TV).
