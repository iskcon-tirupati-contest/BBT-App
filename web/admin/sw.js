// Lets the browser install the admin as an app. Nothing is stored: the admin always shows live data.
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()));
self.addEventListener('fetch', e => {
  if (e.request.mode !== 'navigate') return;
  e.respondWith(fetch(e.request).catch(() => new Response('<!doctype html><meta charset="utf-8"><title>BBT Admin</title><body style="font:18px sans-serif;text-align:center;padding:20vh 20px;color:#0a1430"><h1>No internet</h1><p>Check the connection, then reload this page.</p>', { headers: { 'content-type': 'text/html; charset=utf-8' } })));
});
