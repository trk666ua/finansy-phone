// Работа без интернета. Хранит только саму программу; ваши записи лежат отдельно и сюда не попадают.
const V = 'fin-4c8115ab6ffc', FILES = ['./', 'manifest.webmanifest', 'icon-180.png', 'icon-192.png', 'icon-512.png'];
self.addEventListener('install', e => e.waitUntil(caches.open(V).then(c => c.addAll(FILES.map(f => new Request(f, { cache: 'reload' })))).then(() => self.skipWaiting())));
self.addEventListener('activate', e => e.waitUntil(caches.keys().then(k => Promise.all(k.filter(x => x.startsWith('fin-') && x !== V).map(x => caches.delete(x)))).then(() => self.clients.claim())));
self.addEventListener('fetch', e => {
  const u = new URL(e.request.url); if (e.request.method !== 'GET' || u.origin !== location.origin) return;
  if (e.request.mode !== 'navigate') return e.respondWith(caches.match(e.request).then(r => r || fetch(e.request)));
  // сначала свежая версия из сети, через 3 секунды или без связи — сохранённая
  const saved = () => caches.match('./', { cacheName: V }), net = fetch('./', { cache: 'no-cache' }).then(async r => { if (r.ok) await (await caches.open(V)).put('./', r.clone()); return r; });
  e.respondWith(Promise.race([net.then(r => r.ok ? r : saved().then(s => s || r)), new Promise(r => setTimeout(r, 3000)).then(saved).then(r => r || net)]).catch(() => saved()));
  e.waitUntil(net.catch(() => { }));
});
