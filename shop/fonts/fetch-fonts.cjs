#!/usr/bin/env node
// Downloads the store's fonts (Cormorant Garamond + Jost, SIL Open Font License) into this folder,
// so visitors load them from brihatmridangavidyalaya.com itself and never from a third party.
// Run once on the server after a deploy:  node shop/fonts/fetch-fonts.cjs
// Safe to re-run: files already present are kept.
const fs = require('node:fs'), path = require('node:path');
const FILES = [
  ['cormorant-garamond', 500, 'normal'], ['cormorant-garamond', 700, 'normal'], ['cormorant-garamond', 500, 'italic'],
  ['jost', 400, 'normal'], ['jost', 500, 'normal'], ['jost', 600, 'normal'],
];
(async () => {
  let failed = 0;
  for (const [family, weight, style] of FILES) for (const subset of ['latin', 'latin-ext']) {
    const name = `${family}-${subset}-${weight}-${style}.woff2`, out = path.join(__dirname, name);
    if (fs.existsSync(out) && fs.statSync(out).size > 1000) { console.log('have', name); continue; }
    const url = `https://cdn.jsdelivr.net/fontsource/fonts/${family}@latest/${subset}-${weight}-${style}.woff2`;
    const r = await fetch(url);
    const buf = Buffer.from(await r.arrayBuffer());
    // woff2 files start with the bytes "wOF2"
    if (!r.ok || buf.subarray(0, 4).toString() !== 'wOF2') { console.error('FAILED', name, r.status); failed++; continue; }
    fs.writeFileSync(out, buf);
    console.log('saved', name, buf.length, 'bytes');
  }
  if (failed) { console.error(`${failed} font(s) failed; the store falls back to system fonts for those.`); process.exit(1); }
})();
