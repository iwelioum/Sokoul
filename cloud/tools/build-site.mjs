// Assembles what the account cloud serves (openspec/changes/web-online) into ./site (generated, not in git):
// the web client from ../web at the root, the account console from ./public under /console/, and _headers.
import { cpSync, lstatSync, mkdirSync, readFileSync, realpathSync, rmSync, writeFileSync } from 'node:fs';
import { basename, dirname, extname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const cloud = realpathSync(join(dirname(fileURLToPath(import.meta.url)), '..'));
const site = join(cloud, 'site');
rmSync(site, { recursive: true, force: true });
mkdirSync(site);
const webRoot = join(cloud, '..', 'web');
function copyAsset(source, target) {
  if (!lstatSync(source).isFile()) throw new Error('Expected a regular asset file');
  cpSync(source, target);
}
copyAsset(join(webRoot, 'manifest.webmanifest'), join(site, 'manifest.webmanifest'));
const html = readFileSync(join(webRoot, 'index.html'), 'utf8');
if (!html.includes('</head>')) throw new Error('Expected a head in the web shell');
writeFileSync(join(site, 'index.html'), html.replace('</head>', '  <meta name="sokoul-host" content="cloud">\n</head>'));
for (const [entry, extensions] of Object.entries({
  css: ['.css'], js: ['.js'], fonts: ['.ttf', '.txt'], icons: ['.png'], vendor: ['.js', '.txt'],
})) {
  cpSync(join(webRoot, entry), join(site, entry), {
    recursive: true,
    filter: (source) => {
      if (basename(source).startsWith('.')) return false;
      const stat = lstatSync(source);
      return stat.isDirectory() || (stat.isFile() && extensions.includes(extname(source)));
    },
  });
}
const consoleDir = join(site, 'console');
mkdirSync(consoleDir);
for (const entry of ['index.html', 'console.css', 'console.js']) {
  copyAsset(join(cloud, 'public', entry), join(consoleDir, entry));
}

// The PC server's web policy (WebFiles.kt CSP), and the console's own, stricter one.
const web = [
  "default-src 'none'", "script-src 'self'", "style-src 'self'", "font-src 'self'", "connect-src 'self'",
  "img-src 'self' data: blob: https://image.tmdb.org https://i.ytimg.com https://assets.fanart.tv https://*.anilist.co https://*.mangadex.org https://*.mangadex.network",
  "media-src 'self' blob:", "worker-src 'self' blob:", 'frame-src https://www.youtube-nocookie.com',
  "manifest-src 'self'", "base-uri 'none'", "form-action 'self'", "frame-ancestors 'none'", "object-src 'none'",
].join('; ');
const consolePolicy = "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'";
writeFileSync(join(site, '_headers'), `/*
  Content-Security-Policy: ${web}
  Referrer-Policy: no-referrer
  X-Content-Type-Options: nosniff
  X-Frame-Options: DENY
  Cache-Control: no-store

/console/*
  ! Content-Security-Policy
  Content-Security-Policy: ${consolePolicy}
`);
// Signed updates (openspec/changes/forced-updates): tools/release.ps1 puts them in cloud/updates/<app>/ (not in git).
// Served only through /api/updates after the session door; the Worker refuses /_updates/* itself.
const updatesSource = join(cloud, 'updates');
let updateApps = 0;
try {
  for (const app of ['tv']) {
    const from = join(updatesSource, app);
    if (!lstatSync(from).isDirectory()) continue;
    cpSync(from, join(site, '_updates', app), {
      recursive: true,
      filter: (source) => !basename(source).startsWith('.') && (lstatSync(source).isDirectory() || /^(manifest\.signed|sokoul-[a-z]+-[0-9.]+\.apk)$/.test(basename(source))),
    });
    updateApps++;
  }
} catch (e) {
  if (e.code !== 'ENOENT') throw e;
}
console.log(`site/ ready (${updateApps} app update folder${updateApps === 1 ? '' : 's'})`);
