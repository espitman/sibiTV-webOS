let windowFullscreen = false;
let ownsFullscreen = false;
let transition = false;

function playerButton() {
    return document.querySelector('.watch-cinema .sibi-fullscreen');
}

window.SibiMacPlayer.onFullscreenChange(enabled => {
    windowFullscreen = enabled;
    transition = false;
    if (!enabled) ownsFullscreen = false;
    if (enabled && ownsFullscreen && document.body.dataset.view !== 'player') {
        void window.SibiMacPlayer.setFullscreen(false);
        return;
    }
    document.body.classList.toggle('mac-player-fullscreen', enabled);
    const button = playerButton();
    if (button) {
        button.setAttribute('aria-label', enabled ? 'Exit fullscreen' : 'Enter fullscreen');
        button.innerHTML = enabled ? '<i data-lucide="minimize"></i>' : '<i data-lucide="maximize"></i>';
        window.lucide?.createIcons();
    }
});

async function togglePlayerFullscreen() {
    if (transition) return;
    transition = true;
    ownsFullscreen = !windowFullscreen;
    try {
        if (!await window.SibiMacPlayer.setFullscreen(!windowFullscreen)) transition = false;
    } catch {
        transition = false;
    }
}

document.addEventListener('click', event => {
    if (!event.target.closest?.('.watch-cinema .sibi-fullscreen')) return;
    event.preventDefault();
    event.stopPropagation();
    void togglePlayerFullscreen();
}, true);

document.addEventListener('keydown', event => {
    if (event.defaultPrevented || event.repeat || !playerButton()
        || event.metaKey || event.ctrlKey || event.altKey
        || event.target.closest?.('input, textarea, select, [contenteditable="true"]')) return;

    if (event.key.toLowerCase() !== 'f' && !(event.key === 'Escape' && windowFullscreen)) return;
    event.preventDefault();
    event.stopPropagation();
    void togglePlayerFullscreen();
}, true);

new MutationObserver(() => {
    if (document.body.dataset.view !== 'player' && ownsFullscreen && windowFullscreen && !transition) {
        void togglePlayerFullscreen();
    }
}).observe(document.body, { attributes: true, attributeFilter: ['data-view'] });
