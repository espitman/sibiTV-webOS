# SibiTV

SibiTV streams movies and TV episodes stored on your Android phone to an LG webOS TV over your home network. Manage your library on the phone, then use the TV remote to browse titles, choose subtitles, and resume playback.

TMDB provides title information and artwork. Your video and subtitle files stay in their original folders on the phone.

## Getting started

1. **Add a title on Android.** Search in the **TMDB** tab, open a result, and select **Add to library**. Choose a folder to scan it automatically, or link a folder later.
2. **Turn on sharing.** Open the **Server** tab on the phone. Make sure the phone and TV can reach each other on the local network.
3. **Connect from the TV.** Open SibiTV, select your phone, and enter the four-digit **Access PIN**. If discovery fails, enter the address shown in the phone's **Server** tab. The default port is `8191`.

## Build from source

### Android

Use JDK 17 and Android SDK 35. The app runs on Android 8 or later.

```sh
cd android-admin
./gradlew :app:assembleDebug
```

The APK is generated in `android-admin/app/build/outputs/apk/debug/`.

### LG webOS

Install Node.js and the webOS CLI, then enable Developer Mode on your TV. From the repository root, run:

```sh
npm --prefix webos-client run package
```

The IPK is generated in `webos-client/releases/`. Install it on your configured TV with `ares-install`, then launch `com.sibitv.watch`.

Playback uses the webOS media player. Supported video and audio formats depend on your TV model.
