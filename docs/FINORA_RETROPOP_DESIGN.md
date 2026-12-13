# RetroPop

RetroPop (internal id `RETRO_ARCADE`) is a playful, high-contrast alternative to Glacier, inspired by 1930s rubber-hose cartoons and modern "retro web" design.

It is **original work**. It uses:

- no game characters, logos, sprites or sounds;
- no copied artwork from any reference site;
- a self-hosted, OFL-licensed font.

## Look

- **Solid surfaces:** no glass and no blur. Glass intensity is disabled in the Studio with a note.
- **Ink outlines:** 2 px (`--retro-outline`), with hard offset shadows (`4px 4px 0`). Dark mode uses blue shadows (`#49a5d8`) so edges stay visible on near-black.
- **Palette:**

  | Token | Value |
  |-------|-------|
  | `--retro-blue` | `#2986b8` (dark `#49a5d8`) |
  | `--retro-blue-ink` | `#1e6a93` (used behind white text; meets AA) |
  | `--retro-red` | `#ff304f` (dark `#ff6478`) |
  | `--retro-yellow` | `#ffd43b` |
  | `--retro-mint` | `#78cbb4` |

- **Sidebar:** blue ink with white labels; the active item is yellow with ink text.
- **Brick strip:** a red band with ink mortar lines tops the welcome hero, the balance card and the auth scene.
- **Quick actions:** Add expense is red, Add income mint, Transfer yellow.
- **Metric cards:** a coloured bottom edge by meaning (mint income, red expense, yellow savings).
- **Financial Health hero:** a mint card with an ink gauge. The score and labels are unchanged.
- **Buttons:** tactile, with a shadow that presses in on `:active` (no movement when reduced motion is on).
- **Focus:** a 3 px yellow outline.
- **Type:** Plus Jakarta Sans Variable.

## Mascots

The mascots are Wallet Buddy, Penny, Budget Buddy and Healthy Heart; see `FINORA_ILLUSTRATION_SYSTEM.md`. They appear on:

- the dashboard hero (Wallet Buddy);
- page headers for Wallets, Budgets, Savings and Financial Health;
- empty states;
- the login and registration scene.

They are hidden in Glacier, and when illustrations are set to *None*.

## Wallpapers

Retro Classic (default), Blue Sky, Comic Paper, Retro Midnight, Minimal Pop and Solid. See `FINORA_BACKGROUND_SYSTEM.md`.
