# Glacier Liquid Glass

Glacier Liquid Glass is the default theme and the evolution of the 1.x "Glacier Financial Glass" look (`docs/design-reference.png`). The brand logo and colours are unchanged.

## Look

- **Surfaces** are translucent (`color-mix` of `--surface` at `--surface-alpha`), with `backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturation))`, a 1 px light border, an inner highlight and a diagonal sheen gradient.
- **Behind the glass** is the ambient layer: three soft orbs and two SVG ribbon bands, coloured from `--rib-*` and `--orb-*`. The glass needs something to refract; a flat background made 1.x cards read as plain white.
- **The balance card** is a saturated blue-to-violet gradient with white text, the one strong colour block on the page.
- **The topbar** floats: it's sticky, rounded and glass. On phones it's full-bleed with rounded bottom corners.
- **Dark mode** uses a deep navy base (`#080f1f`), surfaces at `#14243a`, and ribbons in blue and indigo.

## Glass intensity

| Setting | Effect |
|---------|--------|
| Off | 97 % surface opacity, no blur, no sheen. For low-power devices or preference. |
| Subtle | 86 % opacity, 10 px blur. |
| Balanced (default) | 64 % opacity (70 % in dark), 20 px blur. |
| Immersive | 46 % opacity (56 % in dark), 28 px blur, stronger saturation. |

`prefers-reduced-transparency: reduce` forces near-opaque surfaces and no blur, whatever the setting.

## Performance rules

- Blur is never nested: cards inside a blurred container don't blur again.
- On screens 650 px wide or less, card blur is capped at 14 px.
- Ambient animation uses only `transform` and `opacity`, drifts slowly (orbs on 38 s and 46 s cycles, ribbons on 18 s), and pauses on `data-page-hidden="true"` and when `data-bg-motion="off"`.

## Wallpapers

Glacier Flow (default), Ocean Mist, Midnight Waves, Crystal Bloom, Minimal Frost and Solid. See `FINORA_BACKGROUND_SYSTEM.md`.

Mascots are hidden in Glacier.
