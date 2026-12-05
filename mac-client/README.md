# SibiTV for macOS

The Mac app uses the same Watch interface and player as the LG webOS client. Enable sharing in SibiTV Admin on your Android phone, then enter the address from the **Server** tab and the four-digit **Access PIN** on the Mac. Both devices must be able to reach each other on the local network.

With Node.js 22.12 or later, from this directory:

```sh
npm ci
npm start
```

To build a standalone app for the Mac you are using:

```sh
npm run package
```

Open `releases/SibiTV-darwin-<architecture>/SibiTV.app`. This is a local build and is not notarized for distribution. The Mac app uses Electron's media engine, so media format support may differ from LG webOS.
