# SibiTV for LG webOS

SibiTV plays movies and episodes from the [Android library server](../android-admin/README.md) over your local network. The TV app includes library browsing, search, Continue Watching, episode selection, and a player designed for the remote.

## Build and install

Install Node.js and the webOS CLI. Enable Developer Mode on the TV and add it as a target in the CLI. From this directory, run:

```sh
npm run package
```

The package is written to `releases/` as `com.sibitv.watch_<version>_all.ipk`. Replace the target name and package version in the example with your own values:

```sh
ares-install -d my-tv "releases/com.sibitv.watch_<version>_all.ipk"
ares-launch -d my-tv com.sibitv.watch
```

## Connect to Android

1. Turn on sharing in the phone app's **Server** tab.
2. Open SibiTV on the TV. Select the phone it discovers, or use **Enter address manually** and enter the address shown on the phone. The default port is `8191`.
3. Enter the four-digit **Access PIN** from the phone's **Connection security** settings.

The TV remembers the pairing and reconnects on later launches. The connection menu lets you change phones or disconnect. You can also revoke access from the phone.

## Playback and the remote

- Use the arrow keys to move focus, **Enter** to select, and **Back** to close a menu or return to the previous screen.
- On Home, press **Up** from a carousel poster to reach that carousel's **View All** button. Pressing **Up** again moves focus to the last fully visible item in the carousel above, when available.
- With player controls hidden, **Left** and **Right** seek ten seconds per press. On the focused seek bar, they adjust the position in five-second steps.
- Use the subtitle menu to choose a track, adjust timing, or change its appearance. Available audio tracks and media formats depend on the TV's decoder and media APIs.
- The player offers to resume videos with saved progress. For series, it can also offer the next available episode.

The app streams the original file. Codec and container support vary by TV model, so a file that plays on the phone may require conversion before it plays on the TV.

## Development

```sh
npm run build
npm test
npm run preview
```

The build copies shared playback and library UI files from `android-admin/app/src/main/assets` into `dist/`. Edit those source files for shared behavior and `src/` for TV-specific behavior. The [Watch design references](../design/watch-v2/) are available in the repository.

The preview runs at `http://127.0.0.1:18194`. It can connect to a phone server or a development fixture. To start the fixture from this directory, run `SIBITV_PREVIEW_PORT=18192 node ../android-admin/tests/watch.cjs` and use the test PIN `1234`. Test media stays outside the installable IPK.

The TV discovers phones through DNS-SD. API calls use the device's bearer token. Media elements use a short-lived, read-only media ticket in their URLs. If the phone restarts and rejects the ticket, the player can request a new one and retry playback. Artwork is cached in IndexedDB within the device's storage quota and cleared on exit or on the next launch after a forced close.
