// BBT Tirupati online book store: static storefront + a narrow proxy to the shop API (/api/shop/* -> bbt-api /shop/*).
// Run with pm2 as `bbt-shop` on 127.0.0.1:3100 behind nginx (see shop/README.md).
'use strict';
const http = require('node:http'), fs = require('node:fs'), path = require('node:path');
const PORT = Number(process.env.SHOP_PORT || 3100);
const API_HOST = process.env.SHOP_API_HOST || '127.0.0.1', API_PORT = Number(process.env.SHOP_API_PORT || 4000);
const types = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.svg': 'image/svg+xml', '.png': 'image/png', '.jpg': 'image/jpeg', '.ico': 'image/x-icon', '.webmanifest': 'application/manifest+json', '.txt': 'text/plain; charset=utf-8' };
const STATIC = new Set(['index.html', 'shop.js', 'shop.css', 'logo.svg', 'robots.txt', 'manifest.webmanifest']);
const CSP = [
  "default-src 'self'",
  "script-src 'self' https://checkout.razorpay.com",
  "frame-src https://api.razorpay.com https://checkout.razorpay.com",
  "connect-src 'self' https://api.razorpay.com https://lumberjack.razorpay.com",
  "img-src 'self' data: https:",
  "style-src 'self' 'unsafe-inline'",
  "font-src 'self' data:",
  "frame-ancestors 'none'", "base-uri 'none'", "form-action 'self'",
].join('; ');

http.createServer((req, res) => {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
  res.setHeader('Content-Security-Policy', CSP);
  const url = new URL(req.url, 'http://x');
  if (url.pathname.startsWith('/api/shop/') && ['GET', 'POST'].includes(req.method)) {
    const headers = { 'content-type': 'application/json' };
    for (const k of ['content-length', 'x-real-ip', 'x-forwarded-for']) if (req.headers[k]) headers[k] = req.headers[k];
    if (!headers['x-real-ip']) headers['x-real-ip'] = req.socket.remoteAddress || '';
    // Staff calls (orders admin) carry a bearer token; forward it.
    if (req.headers.authorization) headers.authorization = req.headers.authorization;
    const p = http.request({ hostname: API_HOST, port: API_PORT, path: req.url.slice(4), method: req.method, headers, timeout: 20000 }, r => {
      const out = { 'content-type': r.headers['content-type'] || 'application/json' };
      if (r.headers['cache-control']) out['cache-control'] = r.headers['cache-control'];
      else out['cache-control'] = 'no-store';
      res.writeHead(r.statusCode, out);
      r.pipe(res);
    });
    p.on('timeout', () => p.destroy());
    p.on('error', () => { if (!res.headersSent) res.writeHead(502, { 'content-type': 'application/json' }); res.end(JSON.stringify({ message: 'The store is busy; please try again in a moment' })); });
    req.pipe(p);
    return;
  }
  if (req.method !== 'GET' && req.method !== 'HEAD') { res.writeHead(405); res.end(); return; }
  let name = url.pathname.replace(/^\/+/, '') || 'index.html';
  if (!STATIC.has(name)) name = 'index.html'; // single-page app: every other path is the storefront
  const file = path.join(__dirname, name);
  res.setHeader('Content-Type', types[path.extname(name)] || 'application/octet-stream');
  res.setHeader('Cache-Control', name === 'index.html' ? 'no-cache' : 'public, max-age=3600');
  fs.createReadStream(file).on('error', () => { res.writeHead(404); res.end(); }).pipe(res);
}).listen(PORT, '127.0.0.1', () => console.log(`[shop] listening on 127.0.0.1:${PORT}`));
