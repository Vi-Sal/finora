# Accessibility (Finora 2.0)

## What was done

- **Contrast.** White on RetroPop blue `#2986b8` is below 4.5:1, so surfaces that carry white text use `--retro-blue-ink #1e6a93`: the sidebar, primary buttons, the balance card and the auth scene.
- **Focus.** Visible `:focus-visible` rings in both themes; RetroPop uses a 3 px yellow outline.
- **Semantics.** Appearance Studio choices are `role="radiogroup"` / `role="radio"` with `aria-checked` and labelled groups. The privacy button has `aria-pressed`. Theme buttons are labelled "light theme", "dark theme" and "system theme". The palette link is labelled "Appearance Studio". The mobile *More* button has `aria-expanded`.
- **Decoration.** Mascots, the ambient layer and stars are `aria-hidden` and `pointer-events: none`. No information is conveyed only by a mascot or wallpaper, and income or expense is shown by sign and label as well as colour.
- **Motion.** `motion_preference` (Standard, Reduced, System) sets `data-reduce`. With reduced motion, mascot entrance and wave, button press movement and ambient animation are all disabled, and System follows `prefers-reduced-motion`.
- **Transparency.** `prefers-reduced-transparency: reduce` makes Glacier surfaces near-opaque with no blur.
- **Glass off.** Users can turn glass off entirely for legibility.
- **Privacy.** "Hide balances by default" is applied before first paint, so amounts never flash.

## Not verified

- No automated audit (axe-core or Lighthouse accessibility) was run in this cycle.
- No screen reader pass (VoiceOver or TalkBack).
- Contrast was checked for the token pairs listed above, not exhaustively for every component and preset. In particular, the RetroPop dark Financial Health mint card and the Crystal Bloom wallpaper behind dense surfaces should be measured.
- Khmer text rendering in Plus Jakarta Sans fallback was not visually reviewed.
