# Finora design system (2.0)

Finora has two complete visual identities that share one component set:

- **Glacier Liquid Glass** (default): calm translucent surfaces over soft ambient light. See `FINORA_GLACIER_DESIGN.md`.
- **RetroPop** (internal id `RETRO_ARCADE`): solid surfaces, ink outlines, hard offset shadows, primary colours and original rubber-hose mascots. See `FINORA_RETROPOP_DESIGN.md`.

Each has light, dark and system modes. Users choose in Appearance Studio (`FINORA_APPEARANCE_SETTINGS.md`).

## Principles

1. **Money first.** The balance is the first card on the dashboard. Amounts use tabular figures and the theme's ink colour, never a decorative colour.
2. **Decoration never carries meaning.** Mascots, ribbons and stars are `aria-hidden`. Income and expense are shown by sign and label as well as colour.
3. **One markup, two looks.** Components don't branch on theme for styling; CSS selects on `data-theme` and `data-appearance`.
4. **Calm by default.** Ambient motion is slow, pauses when the tab is hidden, and is off when reduced motion is requested.

## Shared tokens (`themes.css`)

| Group | Tokens |
|-------|--------|
| Surfaces | `--app-bg`, `--surface`, `--paper`, `--panel`, `--side`, `--wash`, `--line`, `--shadow`, `--radius` |
| Text | `--ink`, `--muted` |
| Semantic | `--blue` (primary), `--green` (income/positive), `--coral` (expense/negative), `--violet` (savings) |
| Charts | `--chart-income`, `--chart-income-soft`, `--chart-expense`, `--chart-saving`, `--chart-transfer`, `--chart-grid`, `--chart-1` … `--chart-5` |
| Glass (Glacier) | `--surface-alpha`, `--glass-blur`, `--glass-saturation`, `--glass-border`, `--glass-inner`, `--glass-sheen` |
| Ambient | `--rib-a/b/c`, `--orb-a/b/c`, `--ribbon-opacity` |
| RetroPop | `--retro-blue`, `--retro-blue-ink`, `--retro-red`, `--retro-yellow`, `--retro-mint`, `--retro-outline`, `--retro-shadow` |
| Motion | `--t-fast` 140 ms, `--t-standard` 220 ms, `--t-dialog` 260 ms |
| Mascots | `--mascot-ink` |

The 1.x brand tokens at the end of `app.css` are kept. Components that used them still work.

## Typography

- Glacier uses the system UI stack (SF Pro / Segoe UI / Inter fallback) with Noto Sans Khmer for Khmer.
- RetroPop uses **Plus Jakarta Sans Variable** (`@fontsource-variable/plus-jakarta-sans`, SIL OFL 1.1, self-hosted; no external font CDN), with the same Khmer fallbacks.
- Large headings use tight tracking (−0.03 em). Amounts use `font-variant-numeric: tabular-nums`.

## Components touched in 2.0

- **Cards:** glass with a sheen in Glacier; a 2 px ink outline with a hard shadow in RetroPop. Metric cards get a coloured bottom edge in RetroPop.
- **Buttons:** RetroPop's tactile style (offset shadow that presses in on `:active`) is opt-in by class, so table rows and legends are never affected.
- **Inputs and selects:** a 2 px outline in RetroPop with a custom chevron and a 3 px yellow focus ring.
- **Sidebar:** frosted glass in Glacier; in RetroPop, blue ink with a yellow active item.
- **Topbar:** a floating, sticky glass bar in Glacier (full-bleed on phones); flat in RetroPop.
- **Dashboard welcome hero:** greeting, quick actions, period filter and a mascot.
- **Empty states:** `Empty` accepts `mascot`.
- **Financial Health hero:** tinted glass with a glowing gauge in Glacier; a mint card with an ink gauge in RetroPop. This is visual only; the score is unchanged.
