const path = require('node:path');
const { pathToFileURL } = require('node:url');
const { app, BrowserWindow, Menu, session, ipcMain } = require('electron');

const entry = path.join(__dirname, 'dist', 'index.html');
const entryUrl = pathToFileURL(entry).href;
const networkPermissions = new Set(['local-network', 'local-network-access', 'loopback-network']);
function allowLocalNetwork(contents, permission) {
    return networkPermissions.has(permission) && contents?.getURL().split('#')[0] === entryUrl;
}

function openWindow() {
    const window = new BrowserWindow({
        width: 1280,
        height: 800,
        minWidth: 720,
        minHeight: 480,
        titleBarStyle: 'hiddenInset',
        trafficLightPosition: { x: 14, y: 9 },
        backgroundColor: '#09090b',
        webPreferences: {
            contextIsolation: true,
            sandbox: true,
            nodeIntegration: false,
            preload: path.join(__dirname, 'preload.cjs'),
        },
    });
    const contents = window.webContents;
    contents.setWindowOpenHandler(() => ({ action: 'deny' }));
    contents.on('will-navigate', event => event.preventDefault());
    contents.on('will-redirect', event => event.preventDefault());
    const publishFullscreen = () => {
        if (!contents.isDestroyed()) contents.send('sibi-mac:fullscreen-changed', window.isFullScreen());
    };
    window.on('enter-full-screen', publishFullscreen);
    window.on('leave-full-screen', publishFullscreen);
    contents.on('did-finish-load', publishFullscreen);
    window.loadFile(entry);
}

ipcMain.handle('sibi-mac:player-fullscreen', (event, enabled) => {
    const frame = event.senderFrame;
    if (!frame || frame.parent || frame.url.split('#')[0] !== entryUrl || typeof enabled !== 'boolean') return false;
    const window = BrowserWindow.fromWebContents(event.sender);
    if (!window) return false;
    window.setFullScreen(enabled);
    return true;
});

app.whenReady().then(() => {
    session.defaultSession.setPermissionCheckHandler(allowLocalNetwork);
    session.defaultSession.setPermissionRequestHandler((contents, permission, callback) => {
        callback(allowLocalNetwork(contents, permission));
    });
    Menu.setApplicationMenu(Menu.buildFromTemplate([
        { role: 'appMenu' },
        { role: 'editMenu' },
        { role: 'viewMenu', submenu: [{ role: 'togglefullscreen' }] },
        { role: 'windowMenu' },
    ]));
    openWindow();
    app.on('activate', () => {
        if (BrowserWindow.getAllWindows().length === 0) openWindow();
    });
});
app.on('window-all-closed', () => {
    if (process.platform !== 'darwin') app.quit();
});
