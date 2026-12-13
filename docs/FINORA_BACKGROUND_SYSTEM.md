# Ambient background system

`src/components/theme/FinoraAmbientBackground.tsx` renders one fixed layer (`.ambient`, `aria-hidden`, `pointer-events: none`, `z-index` below content) in every shell: user, admin and auth.

The layer contains two groups. CSS shows the one for the active theme.

- **Glacier layer:** three blurred orbs (`<i class="orb">`), an inline SVG with two ribbon bands whose gradients use `--rib-a/b/c`, and a faint frost noise.
- **Retro layer:** a top brick band, a halftone dot field, two large circles, two clouds and star clusters. All shapes are inline SVG or CSS.

Everything is code: there are no image files, no external URLs and no image service. SVGs have no scripts, no `<foreignObject>` and no external references.

## Presets

Presets are stored per theme on the account (`glacier_background`, `retro_background`). `THEME_DEFAULT` resolves to the first preset of each theme.

| Theme | Preset | Description |
|-------|--------|-------------|
| Glacier | `GLACIER_FLOW` (default) | Ice blue and lavender glass ribbons. |
| Glacier | `OCEAN_MIST` | Soft cyan, white and blue light. |
| Glacier | `MIDNIGHT_WAVES` | Deep navy with blue and violet waves. |
| Glacier | `CRYSTAL_BLOOM` | Subtle pink, blue and lavender light. |
| Glacier | `MINIMAL_FROST` | Restrained, almost no decoration. |
| Glacier | `SOLID` | A plain background colour. |
| RetroPop | `RETRO_CLASSIC` (default) | Off-white with blue highlights and red brick details. |
| RetroPop | `BLUE_SKY` | Bold blue sky with cartoon clouds and stars. |
| RetroPop | `COMIC_PAPER` | Cream paper with soft halftone dots. |
| RetroPop | `RETRO_MIDNIGHT` | Dark night with blue, yellow and mint accents. |
| RetroPop | `MINIMAL_POP` | Clean surface with a few accents. |
| RetroPop | `SOLID` | A plain background colour. |

Presets are implemented as token overrides and `display` rules keyed on `[data-background=…]`. The Studio tiles use preview gradients from `theme.registry.ts`, so tiles never render the live layer.

## Motion

Orbs drift on 38 s and 46 s cycles, ribbons on 18 s, clouds on 14 s; stars twinkle. Animation runs only when `data-bg-motion="on"`, which means background animation is ON (or SYSTEM without reduced motion) and the user hasn't chosen reduced motion. It pauses while the tab is hidden.

## Contrast

Content never sits directly on the wallpaper: every text block is on a card or panel surface. Dark presets switch the surface tokens too.
