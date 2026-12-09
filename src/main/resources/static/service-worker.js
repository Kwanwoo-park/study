// Browsers with the retired PWA installed still check this URL for updates.
self.addEventListener('install', event => {
    event.waitUntil(self.skipWaiting());
});

self.addEventListener('activate', event => {
    event.waitUntil(Promise.all([
        caches.delete('myapp-v1'),
        self.registration.unregister(),
    ]));
});
