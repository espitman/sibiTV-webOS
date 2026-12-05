const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('SibiMacPlayer', {
    setFullscreen: enabled => ipcRenderer.invoke('sibi-mac:player-fullscreen', enabled === true),
    onFullscreenChange: callback => {
        ipcRenderer.on('sibi-mac:fullscreen-changed', (_event, enabled) => callback(enabled === true));
    },
});
