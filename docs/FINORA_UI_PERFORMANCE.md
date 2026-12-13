# UI performance (Finora 2.0)

## Measures

- **No heavy graphics.** The ambient layer is CSS gradients plus one inline SVG; there's no canvas, no WebGL and no animation library beyond the existing Motion.
- **Compositor-only animation.** Ambient motion animates only `transform` and `opacity`, slowly (18–46 s cycles). It stops with reduced motion or background animation off, and pauses when the tab is hidden (`data-page-hidden`).
- **Blur budget.** Glass blur is never nested (inner panels use `backdrop-filter: none`), is capped at 14 px on screens 650 px or narrower, and is removed entirely with *Glass: Off*, RetroPop, or `prefers-reduced-transparency`.
- **No theme flash.** `public/appearance.js` applies the cached theme before first paint. It is same-origin, so the CSP is unchanged.
- **Fonts.** Plus Jakarta Sans is self-hosted through Vite as variable `woff2`, split by subset (latin, latin-ext, vietnamese), and only the subsets a page needs are downloaded.
- **No extra requests at startup.** Appearance arrives inside `/auth/me`.

## Measured sizes (production build, `npm run build`)

| Asset | Size |
|-------|------|
| `index-*.js` | 435.5 kB (140.4 kB gzip). Unchanged within ±1 kB from 1.10. |
| `index-*.css` | 86.2 kB (21.5 kB gzip) |
| `themes.css` source | 40.0 kB (8.9 kB gzip -9) |
| `app.css` source | 52.5 kB, against 52.0 kB at 1.10 |
| Plus Jakarta Sans woff2, all subsets | 64 kB on disk. The browser loads only the subsets it needs. |

## Not measured

- No Lighthouse or Web Vitals run in this cycle.
- No profiling on low-end mobile hardware.
- The frame cost of `backdrop-filter` at *Immersive* on older Android devices is untested; *Glass: Off* is the recommended fallback.
