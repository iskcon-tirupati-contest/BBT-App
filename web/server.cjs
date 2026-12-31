// brihatmridangavidyalaya.com (and the older krishnacontest.org): one server for everything public.
//   /            the online book store (files in ../shop)
//   /admin       the admin console (files in ./admin), same features as the Android admin
//   /staff_registration   the form for people who want to join (files in ./staff)
//   /api/*       the BBT API (bbt-api on 127.0.0.1:4000), path without the /api prefix
// Runs under pm2 as `bbt-web` on 127.0.0.1:3000 behind nginx.
'use strict';
const http = require('node:http'), fs = require('node:fs'), path = require('node:path');
const PORT = Number(process.env.WEB_PORT || 3000);
const API_HOST = process.env.API_HOST || '127.0.0.1', API_PORT = Number(process.env.API_PORT || 4000);
const SHOP_DIR = path.join(__dirname, '..', 'shop'), ADMIN_DIR = path.join(__dirname, 'admin'), STAFF_DIR = path.join(__dirname, 'staff');
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.svg': 'image/svg+xml', '.png': 'image/png', '.jpg': 'image/jpeg', '.ico': 'image/x-icon', '.webmanifest': 'application/manifest+json', '.txt': 'text/plain; charset=utf-8', '.webp': 'image/webp', '.woff2': 'font/woff2' };
const FONT_FILE = /^fonts\/[a-z0-9-]+\.woff2$/; // self-hosted store fonts (shop/fonts, see fetch-fonts.cjs)
const SHOP_FILES = new Set(['index.html', 'shop.js', 'shop.css', 'logo.svg', 'robots.txt', 'manifest.webmanifest']);
const ADMIN_FILES = new Set(['index.html', 'admin.js', 'work.js', 'purchases.js', 'team.js', 'sw.js', 'admin.webmanifest', 'icon-192.png', 'icon-512.png', 'icon-mask.png', 'admin.css', 'login-temple.webp', 'login-govinda.webp', 'login-sky.webp', 'login-prabhupada-books.webp']);

const STAFF_FILES = new Set(['staff.js', 'staff.css']);

const COMMON = ["frame-ancestors 'none'", "base-uri 'none'", "form-action 'self'"];
const SHOP_CSP = ["default-src 'self'", "script-src 'self' https://checkout.razorpay.com", 'frame-src https://api.razorpay.com https://checkout.razorpay.com',
  "connect-src 'self' https://api.razorpay.com https://lumberjack.razorpay.com", "img-src 'self' data: https:", "style-src 'self' 'unsafe-inline'", "font-src 'self' data:", ...COMMON].join('; ');
const ADMIN_CSP = ["default-src 'self'", "img-src 'self' data: blob:", "style-src 'self' 'unsafe-inline'", ...COMMON].join('; ');

const POLICY = /^\/(policies|about|pricing|privacy|terms|refund|shipping|contact|delete-account)\/?$/; // the API's public pages

function proxy(req, res, to = req.url.slice(4) || '/') {
  const headers = {};
  for (const k of ['content-type', 'content-length', 'authorization', 'x-razorpay-signature']) if (req.headers[k]) headers[k] = req.headers[k];
  headers['x-real-ip'] = String(req.headers['x-real-ip'] || req.socket.remoteAddress || '');
  const p = http.request({ hostname: API_HOST, port: API_PORT, path: to, method: req.method, headers, timeout: 30000 }, r => {
    const out = { 'content-type': r.headers['content-type'] || 'application/json', 'cache-control': r.headers['cache-control'] || 'no-store' };
    res.writeHead(r.statusCode, out);
    r.pipe(res);
  });
  p.on('timeout', () => p.destroy());
  p.on('error', () => { if (!res.headersSent) res.writeHead(502, { 'content-type': 'application/json' }); res.end(JSON.stringify({ message: 'Server busy; please try again in a moment' })); });
  req.pipe(p);
}

// Pages, scripts and styles are always revalidated (cheap 304 when unchanged), so a deploy shows up on the
// next visit and a browser never mixes a new page with an old script. Fonts never change, so they cache for a year.
function serve(req, res, dir, name, csp) {
  const file = path.join(dir, name);
  fs.stat(file, (err, st) => {
    if (err || !st.isFile()) { res.writeHead(404); res.end(); return; }
    const etag = `"${st.size.toString(36)}-${Math.floor(st.mtimeMs).toString(36)}"`;
    res.setHeader('Content-Security-Policy', csp);
    res.setHeader('Content-Type', TYPES[path.extname(name)] || 'application/octet-stream');
    res.setHeader('Cache-Control', FONT_FILE.test(name) ? 'public, max-age=31536000, immutable' : 'no-cache');
    res.setHeader('ETag', etag);
    if (req.headers['if-none-match'] === etag) { res.writeHead(304); res.end(); return; }
    if (req.method === 'HEAD') { res.setHeader('Content-Length', st.size); res.end(); return; }
    fs.createReadStream(file).on('error', () => res.destroy()).pipe(res);
  });
}

http.createServer((req, res) => {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
  const url = new URL(req.url, 'http://x');
  if (url.pathname.startsWith('/api/') && ['GET', 'POST'].includes(req.method)) return proxy(req, res);
  if (req.method !== 'GET' && req.method !== 'HEAD') { res.writeHead(405); res.end(); return; }
  const policy = POLICY.exec(url.pathname);
  if (policy) return proxy(req, res, '/' + policy[1]);
  if (url.pathname === '/admin') { res.writeHead(301, { location: '/admin/' }); res.end(); return; }
  if (url.pathname.startsWith('/admin/')) {
    const name = url.pathname.slice(7);
    res.setHeader('X-Robots-Tag', 'noindex');
    return serve(req, res, ADMIN_DIR, ADMIN_FILES.has(name) ? name : 'index.html', ADMIN_CSP);
  }
  const staff = /^\/staff[_-]?registration(?:\/(.*))?$/i.exec(url.pathname);
  if (staff) {
    res.setHeader('X-Robots-Tag', 'noindex');
    return serve(req, res, STAFF_DIR, STAFF_FILES.has(staff[1]) ? staff[1] : 'index.html', ADMIN_CSP);
  }
  const name = url.pathname.replace(/^\/+/, '');
  if (FONT_FILE.test(name)) return serve(req, res, SHOP_DIR, name, SHOP_CSP); // a missing font is a 404, never the page
  serve(req, res, SHOP_DIR, SHOP_FILES.has(name) ? name : 'index.html', SHOP_CSP); // storefront: unknown paths open the store
}).listen(PORT, '127.0.0.1', () => console.log(`[web] store + admin on 127.0.0.1:${PORT}`));
