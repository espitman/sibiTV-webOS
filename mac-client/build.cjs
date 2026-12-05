const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { execFileSync } = require('node:child_process');

const project = path.resolve(__dirname, '..');
const scratch = fs.mkdtempSync(path.join(os.tmpdir(), 'sibitv-mac-'));
const webos = path.join(scratch, 'webos-client');
const dist = path.join(__dirname, 'dist');

function rewrite(file, replacements) {
    const target = path.join(dist, file);
    let source = fs.readFileSync(target, 'utf8');
    for (const [before, after] of replacements) {
        if (!(before instanceof RegExp ? before.test(source) : source.includes(before))) throw new Error(`Shared asset changed: ${file}: ${before}`);
        source = before instanceof RegExp ? source.replace(before, after) : source.replaceAll(before, after);
    }
    fs.writeFileSync(target, source);
}

try {
    fs.mkdirSync(path.join(webos, 'scripts'), { recursive: true });
    fs.mkdirSync(path.join(webos, 'validation'));
    fs.mkdirSync(path.join(scratch, 'android-admin/app/src/main'), { recursive: true });
    fs.symlinkSync(path.join(project, 'webos-client/src'), path.join(webos, 'src'), 'dir');
    fs.symlinkSync(path.join(project, 'android-admin/app/src/main/assets'),
        path.join(scratch, 'android-admin/app/src/main/assets'), 'dir');
    const builder = path.join(webos, 'scripts/build.cjs');
    fs.copyFileSync(path.join(project, 'webos-client/scripts/build.cjs'), builder);
    execFileSync(process.execPath, [builder], { stdio: 'inherit' });

    fs.rmSync(dist, { recursive: true, force: true });
    fs.cpSync(path.join(webos, 'dist'), dist, { recursive: true });
    rewrite('index.html', [
        ['<script src="vendor/webOSTV.js" defer></script>', '<script src="mac-player.js" defer></script>'],
        ['</head>', '<link rel="stylesheet" href="mac-window.css"></head>'],
        ['<main id="watch-root">', '<div class="mac-title-drag" aria-hidden="true"></div><main id="watch-root">'],
    ]);
    const stylesheet = path.join(dist, 'tv.css');
    const css = fs.readFileSync(stylesheet, 'utf8');
    fs.writeFileSync(stylesheet, css.replace(/(font-size:\s*)(\d+(?:\.\d+)?)px/g,
        (_rule, property, size) => property + Math.round(Number(size) * .85) + 'px'));
    for (const asset of ['mac-player.js', 'mac-window.css']) {
        fs.copyFileSync(path.join(__dirname, asset), path.join(dist, asset));
    }
    rewrite('watch.js', [
        ["if(window.SibiTV&&e.type==='pointermove')return;", ''],
    ]);
    rewrite('tv-runtime.js', [
        ["name:'SibiTV webOS'", "name:'SibiTV Mac'"],
        ['<button class="watch-text" id="tv-search">Find phone automatically</button>', ''],
        ['<button class="watch-text" id="tv-manual">Enter address manually</button>', ''],
        [/^async function searchPhones\(\).*$/m, 'async function searchPhones(){form()}'],
        [/^async function recoverPhone\(\).*$/m, 'async function recoverPhone(){return false}'],
    ]);
} finally {
    fs.rmSync(scratch, { recursive: true, force: true });
}
