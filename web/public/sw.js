const CACHE_NAME = 'qingke-bit-v1';
const ASSETS = [
  '/',
  '/index.html',
  '/manifest.webmanifest',
  '/css/app.css',
  '/assets/icon.svg',
  '/assets/reminder_chime.wav',
  '/js/app.js',
  '/js/api.js',
  '/js/storage.js',
  '/js/reminders.js',
  '/js/domain/cryptoHash.js',
  '/js/domain/bitCalendar.js',
  '/js/domain/timetableLayout.js',
  '/js/domain/eventRules.js',
  '/js/domain/bitParsers.js',
  '/js/domain/messageCodec.js',
  '/js/domain/icsExport.js',
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(ASSETS)).then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k)))
    ).then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (event) => {
  const url = new URL(event.request.url);
  if (event.request.method !== 'GET' || url.origin !== self.location.origin) return;
  if (url.pathname.startsWith('/api/')) return;
  event.respondWith(
    fetch(event.request)
      .then((res) => {
        const clone = res.clone();
        caches.open(CACHE_NAME).then((cache) => cache.put(event.request, clone)).catch(() => {});
        return res;
      })
      .catch(() => caches.match(event.request).then((cached) => cached || caches.match('/')))
  );
});
