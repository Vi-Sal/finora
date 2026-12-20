const CACHE = "finora-public-v3";
const SHELL = [
  "/offline.html",
  "/offline.css",
  "/offline.js",
  "/appearance.js",
  "/favicon.svg",
  "/brand/icon.svg",
  "/manifest.webmanifest",
];
self.addEventListener("install", (event) =>
  event.waitUntil(caches.open(CACHE).then((cache) => cache.addAll(SHELL))),
);
self.addEventListener("activate", (event) =>
  event.waitUntil(
    caches
      .keys()
      .then((keys) =>
        Promise.all(
          keys
            .filter((k) => k.startsWith("finora-public-") && k !== CACHE)
            .map((k) => caches.delete(k)),
        ),
      ),
  ),
);
self.addEventListener("fetch", (event) => {
  const req = event.request,
    url = new URL(req.url);
  if (req.method !== "GET" || url.origin !== self.location.origin) return;
  if (
    req.mode === "navigate" &&
    /^\/(|dashboard|transactions|wallets|budgets|savings|recurring|calendar|analytics|financial-health|admin\/financial-health|settings|demo|onboarding)$/.test(
      url.pathname,
    )
  ) {
    event.respondWith(fetch(req).catch(() => caches.match("/offline.html")));
    return;
  }
  if (
    !SHELL.includes(url.pathname) &&
    !url.pathname.startsWith("/assets/") &&
    !url.pathname.startsWith("/brand/")
  )
    return;
  event.respondWith(
    caches.open(CACHE).then(async (cache) => {
      const hit = await cache.match(req);
      if (hit) return hit;
      const res = await fetch(req);
      if (res.ok && res.type === "basic") await cache.put(req, res.clone());
      return res;
    }),
  );
});
