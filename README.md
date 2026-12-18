# Tushflix

место где тушат сериалы

Rewrite of the abandoned kino.pub Android TV client (`com.kinopub` 1.34) in Kotlin.
The old app still runs on the Sony BRAVIA TV, but nobody maintains it.
Goal: a new, clean Android TV app with the same features and fixed defects.

## Goals

1. Feature parity with `com.kinopub` 1.34 on Android TV (leanback, D-pad).
2. Kotlin only. Modern stack: Jetpack Compose for TV (or Leanback), Media3 ExoPlayer, Retrofit/OkHttp or Ktor, kotlinx.serialization, coroutines + Flow.
3. Remove dead weight of the old app: Firebase, analytics, RxJava, Picasso + Glide twice, the bundled downloader, `REQUEST_INSTALL_PACKAGES`, `MANAGE_EXTERNAL_STORAGE`.
4. Fix the defects of the old app. The defect list is open: collect it from real use on the TV.
5. Target device: Sony BRAVIA VH1, Android TV 12 (API 31), 4K HDR. Old app: minSdk 21, targetSdk 30.

Non-goals: copying the old code line by line. The decompiled code is a reference for behaviour and API, not a source to port.

## Layout

| Path | Content | In git |
| --- | --- | --- |
| `original/kinopub-1.34.apk` | Original APK pulled from the TV | no (see below) |
| `decompiled/jadx/` | jadx Java sources + resources (`jadx --show-bad-code`, 60 errors) | no |
| `decompiled/apktool/` | apktool output: `AndroidManifest.xml`, `res/`, `smali*/`, `assets/` | no |
| `OLD_APP.md` | What the old app does: screens, API, auth, libraries | yes |
| `API.md` | Full API spec: transport, auth, endpoints, models, playback, defects | yes |
| `app/` | New Kotlin project (not created yet) | yes |

### Restore the original APK and decompiled sources

The APK and decompiled output are not in git (size, third-party code).

- APK on the TV: `adb -s 192.168.4.55:5555 shell pm path com.kinopub`, then `adb pull <path> original/kinopub-1.34.apk`.
- SHA-256: `c74e47a05f1333e36c1e1b60f4b4fe301c5d567818d14024b803be9613e6c11a` (7852009 bytes, versionName 1.34, versionCode 1).
- `jadx --show-bad-code -d decompiled/jadx original/kinopub-1.34.apk`
- `apktool d -f -o decompiled/apktool original/kinopub-1.34.apk`

## Where to look in the old app

| Topic | Path (under `decompiled/jadx/sources/`) |
| --- | --- |
| Screens (Activities) | `com/kinopub/activity/` |
| Main REST API | `com/kinopub/api/ApiInterface.java` |
| OAuth device flow | `com/kinopub/api/OathInterface.java`, screen `ActivateActivity.java`, logic `n5/d.java` |
| Extra API (`api2/`) | `com/kinopub/api/ExtraInterface.java`, `ExtraInterface2.java` |
| HTTP clients (Retrofit, DoH, Bearer) | `p5/a.java`, `p5/c.java`, `p5/d.java`, `p5/e.java` |
| Base URL (Base64, reversed) | `c6/a.java`, method `v()` |
| History models | `com/kinopub/history/api/response/` |
| Player UI | `com/kinopub/player/`, `activity/PlayerActivity.java` |
| Android TV home channels | `com/kinopub/recommendations/` |
| Content provider (search on TV) | `com/kinopub/data/VideoProvider.java` |
| Manifest, layouts, strings | `decompiled/apktool/AndroidManifest.xml`, `decompiled/apktool/res/` |

Names outside `com/kinopub` are obfuscated (R8). Search by string content, not by class name.

Details: [OLD_APP.md](OLD_APP.md).
