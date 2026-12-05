# SibiTV Admin for Android

SibiTV Admin manages the media library on your phone. It provides the metadata, playback progress, web interface, and read-only WebDAV access used by the browser and the [LG webOS client](../webos-client/README.md).

## Set up the library

1. Open **TMDB**, search for a movie or series, and open the result to see its details.
2. Select **Add to library**. The title is saved immediately.
3. Choose a folder to scan it automatically, or select **Skip for now** to link a folder later.

Use the title's menu to link or change its folder, rescan, edit its details, or refresh its TMDB metadata. Episode filenames such as `S01E02` and `1x02` are matched against the episode catalog. You can manually match ambiguous files in **Files**. Scanning links existing files in place. Removing a movie from the library preserves the original files.

In **Settings → Metadata provider**, select Automatic, Proxy, or Direct. Configure a TMDB API key in the app, or set `tmdb.apiKey` in the untracked `local.properties` for local builds. A key built into an APK can be extracted, so keep personal keys out of distributed builds.

## Watch on another device

Enable sharing in **Server** and use the address shown there. The default port is `8191`. The client and phone must be able to reach each other over the local network.

- **Browser:** Open `http://<phone-ip>:8191/` for the admin interface or `http://<phone-ip>:8191/watch` for playback. Enter the four-digit **Access PIN** shown in **Settings → Connection security**.
- **LG TV:** Open SibiTV, select your phone, and enter the Access PIN. If discovery fails, enter the phone's address manually.
- **On the phone:** Open **Watch library** from the app. Local playback does not require the network server to be running.

SibiTV streams source files directly. The playback device must support the video and audio codecs. Watch supports resume, watched status, playback speed, and subtitle controls. External subtitles and supported embedded MKV tracks can be used with the player. Audio track selection depends on the client media engine.

## Build and test

Use JDK 17 and Android SDK 35. The minimum supported OS is Android 8 (API 26).

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintRelease
```

The debug APK is written to `app/build/outputs/apk/debug/`. Use `./gradlew :app:assembleRelease` for a release build. To update an existing release installation, sign with the same key. Keep the keystore and `signing.properties` outside version control.

Run instrumented tests with the network server stopped, on a dedicated test device or emulator:

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w com.sibitv.admin.test/com.sibitv.admin.ServerSmokeInstrumentation
```

The browser tests in [tests/](tests/) use separate media and metadata fixtures. The [Admin design references](../design/android-admin-v2/) and [Watch design references](../design/watch-v2/) are available in the repository.

## Local API and WebDAV

| Endpoint | Purpose |
| --- | --- |
| `GET /health` | Server health and API version |
| `GET /api/v1/server` | Server identity and WebDAV path |
| `GET /api/v1/library` | Library titles and linked files |
| `GET /api/v1/library-events` | Server-sent events for library changes |
| `POST /api/v1/connect` | Connect a TV with the Access PIN |
| `POST /api/v1/pair` and `POST /api/v1/pair/status` | Request and check code-based pairing |
| `POST /api/v1/media-ticket` | Renew the credential used for media URLs |
| `POST /api/v1/disconnect` | Revoke the calling device's token |
| `GET /images/{name}.jpg` | Saved title artwork |
| `GET` or `HEAD /dav/{fileId}/{filename}` | Read a file using its `streamPath` |
| `PROPFIND /dav/` | List WebDAV resources with depth 0 or 1 |
| `POST /api/v1/playback/{fileId}` | Save position and duration in milliseconds, plus watched status |

TV API requests use a bearer token. Browser Watch has its own session, and admin routes require an admin session or the local Android bridge. WebDAV supports single byte ranges, including open-ended and suffix ranges. Invalid or multiple ranges return HTTP 416. Providers that do not report a file size are streamed without ranges.

Android runs the network server as a foreground service. Background service limits on newer Android versions can affect long-running sharing sessions.
