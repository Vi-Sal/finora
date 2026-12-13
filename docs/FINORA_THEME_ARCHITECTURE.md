# Theme architecture (Finora 2.0)

## Overview

```
/api/v1/auth/me ──appearance──┐
PATCH /account/appearance ◄───┤  useAppearance (zustand, src/themes/appearance.ts)
                              │     │ applyToDocument()  → <html data-*>
localStorage finora-appearance◄─────┤ writeCache()
public/appearance.js ──────────────►  same attributes before first paint
CSS (app.css + themes.css) reads only the data attributes and tokens.
```

React components never branch on the theme for colour. They render the same markup, and CSS selects on attributes. The exceptions are decorative: mascots and the ambient layer render in both themes, and CSS shows or hides them.

## Document attributes

| Attribute | Values | Set from |
|-----------|--------|----------|
| `data-theme` | `glacier`, `retropop` | `theme` (`GLACIER`, `RETRO_ARCADE`) |
| `data-appearance` | `light`, `dark` | `appearance_mode`, with SYSTEM resolved by `prefers-color-scheme` |
| `data-glass` | `off`, `subtle`, `balanced`, `immersive` | `glass_intensity`; always `off` in RetroPop |
| `data-background` | kebab-case preset id | `backgrounds[theme]`, with THEME_DEFAULT resolved |
| `data-illustrations` | `full`, `minimal`, `none` | `illustration_mode` |
| `data-bg-motion` | `on`, `off` | `background_animation` and reduced motion |
| `data-reduce` | `true`, `false` | `motion_preference`, with SYSTEM resolved by `prefers-reduced-motion` |
| `data-density` | `comfortable`, `compact` | `interface_density` |
| `data-privacy` | `true`, `false` | cached `hide_balances_by_default`, then the session toggle |
| `data-page-hidden` | `true`, `false` | `visibilitychange`; pauses ambient animation |

`data-appearance` replaced the 1.x use of `data-theme` for light/dark, and all selectors were updated.

## Files

- `src/themes/theme.types.ts`: the settings model, which mirrors the API.
- `src/themes/theme.registry.ts`: theme metadata (name, palette, chrome colour, glass flag), background presets with preview gradients, and `DEFAULT_APPEARANCE`.
- `src/themes/appearance.ts`: the store, `applyToDocument`, cache helpers and `watchSystem`.
- `public/appearance.js`: the pre-paint script. Keep it in step with `applyToDocument`.
- `src/styles/themes.css`: tokens and component styling for both themes, loaded after `app.css`.
- `src/components/theme/`: `FinoraAmbientBackground.tsx` and `Illustrations.tsx`.
- `src/features/appearance/AppearanceStudio.tsx`: the settings UI.
- Backend: `user/Appearance.java` and `V13__appearance.sql`.

## Persistence and consistency

- Signed out (login, demo): changes are applied and cached on the device only.
- Signed in (`remote = true`): every change is applied immediately, cached, then sent to `PATCH /api/v1/account/appearance` with only the changed keys.
- Each write takes a sequence number. A response is committed only if it belongs to the newest write, so a slow older response can't overwrite a newer choice. `/auth/me` snapshots are ignored while writes are pending.
- If a write fails, the local choice is kept and a toast explains it was not saved.
- Backgrounds are stored per theme (`glacier_background`, `retro_background`), so switching themes restores each theme's own wallpaper.
- Legacy columns stay in sync for older clients:
  - `user_preferences.theme` stores light, dark or system.
  - `dashboard_layout` stores the density.
  - `privacy` stores "hide balances by default".
  - `reduced_motion` mirrors `motion_preference = REDUCED`.

## Security

- The endpoint is scoped to `db.user()`. There is no user id in the path or body, and unknown keys or values return 422.
- The admin can change their own appearance. `Appearance` injects no financial service and never calls `db.lock`.
- The localStorage cache holds display settings only: no identifiers, no amounts, no tokens. On a shared device the next account hydrates its own settings from `/auth/me`.
- The pre-paint script is a same-origin file, so the CSP is unchanged (no inline script, no hashes).

## Adding a theme

1. Add the id to `FinoraTheme`, `THEMES`, the backend `THEMES` set and a new migration (V14 or later) that widens the check constraint.
2. Add tokens under `[data-theme="<attr>"]` and `[data-theme="<attr>"][data-appearance="dark"]` in `themes.css`.
3. Add background presets to the registry, the backend sets and the constraint.
4. Mirror the attribute mapping in `public/appearance.js`.
