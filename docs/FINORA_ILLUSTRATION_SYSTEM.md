# Illustration system: Finora mascots

`src/components/theme/Illustrations.tsx` contains four original mascots, drawn as inline React SVG in a 1930s rubber-hose cartoon style. They were made for Finora: they don't copy any existing character, game or site, and use no external assets.

| Name (`<Mascot name>`) | Character | Used on |
|------------------------|-----------|---------|
| `wallet` | **Wallet Buddy**: a blue wallet with stitching, a cash tab and a clasp | Dashboard hero, Wallets, auth scene, empty states |
| `penny` | **Penny**: a gold coin with a rim | Savings, auth scene |
| `budget` | **Budget Buddy**: a red calculator | Budgets, Transactions empty state |
| `heart` | **Healthy Heart**: a mint heart with a pulse line | Financial Health |

## Construction

The mascots share parts:

- `Eye`: a pie-cut pupil, the classic rubber-hose eye.
- `Face`: moods `happy`, `worried`, `cheer`.
- `Hose`: limbs.
- `Glove`: four-finger white gloves; `wave` is a peace-sign hand.
- `Shoe`, `Ground` (shadow) and `Sparkle`.

Outlines use `--mascot-ink`. Fills are fixed brand colours so the mascots read the same in light and dark.

## API

```tsx
<Mascot name="wallet" mood="happy" size={120} decor />
```

- `aria-hidden="true"`, always. Mascots are decoration and never the only way to convey anything.
- `decor` marks a mascot as optional decoration, hidden when illustrations are set to *Minimal*. Without `decor` (for example, in empty states), a mascot shows in *Minimal* and hides in *None*.
- The mascot class is `mascot mascot-<name>`.

## Visibility

| Theme / setting | Full | Minimal | None |
|-----------------|------|---------|------|
| Glacier | hidden | hidden | hidden |
| RetroPop | all | non-`decor` only | hidden |

## Motion

A short entrance (320 ms) and a wave on hover. Both are disabled when `data-reduce="true"`.

## Safety

The SVGs are JSX with no scripts, no event handlers, no `<image>` or `<use href>` pointing outside the document, and no `foreignObject`. `Cloud` and `Stars` are exported for the ambient layer and the auth scene.
