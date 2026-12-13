# Appearance settings

## Appearance Studio

Appearance Studio, titled "Make Finora Yours", is at `/settings/appearance` for users and `/admin/settings/appearance` for the administrator. It is linked from:

- the palette button in the topbar;
- the Appearance card in Settings.

Every change applies instantly, without a reload. The status line shows *Saving…*, *Saved to your account on every device*, or *Saved on this device* (when signed out).

| Section | Setting | Values (default **bold**) |
|---------|---------|---------------------------|
| Theme | Theme | **Glacier Liquid Glass**, RetroPop. Each card shows a live mini dashboard in light and dark. |
| Theme | Appearance | Light, Dark, **System** |
| Background | Wallpaper (per theme) | See `FINORA_BACKGROUND_SYSTEM.md` |
| Glass intensity | Glass (Glacier only) | Off, Subtle, **Balanced**, Immersive |
| Illustrations and motion | Decorative illustrations | **Full**, Minimal, None |
| Illustrations and motion | Background animation | On, Off, **System** |
| Illustrations and motion | Motion | Standard, Reduced, **System** |
| Layout | Density | **Comfortable**, Compact |
| Layout | Sidebar | Expanded, Collapsed, **Remember last** |
| Financial privacy | Hide balances by default | **Off**, On |
| Reset | Reset appearance (with confirmation) | Restores all of the above |

The topbar keeps quick controls:

- **Light/dark:** writes `appearance_mode`.
- **Eye (privacy):** writes `hide_balances_by_default`. As in 1.x, the choice is remembered for the account.
- **Palette:** opens the Studio.

## API

All endpoints are authenticated, CSRF-protected and scoped to the signed-in account. Both USER and ADMIN can use them.

`GET /api/v1/account/appearance` returns:

```json
{
  "theme": "GLACIER",
  "appearance_mode": "SYSTEM",
  "glass_intensity": "BALANCED",
  "backgrounds": { "GLACIER": "GLACIER_FLOW", "RETRO_ARCADE": "RETRO_CLASSIC" },
  "illustration_mode": "FULL",
  "background_animation": "SYSTEM",
  "motion_preference": "SYSTEM",
  "interface_density": "COMFORTABLE",
  "sidebar_mode": "REMEMBER",
  "sidebar_collapsed": false,
  "hide_balances_by_default": false,
  "version": 0
}
```

`PATCH /api/v1/account/appearance` takes any subset of the keys above, except `version`. `backgrounds` may contain one theme. It returns the full object.

- An unknown key, or a value outside the allowed set, returns **422**. Nothing is written.
- `version` increases on every saved change.
- The change also publishes a live `APPEARANCE_UPDATED` signal, so the user's other open tabs refresh.

`POST /api/v1/account/appearance/reset` deletes the stored row and resets the display columns in `user_preferences`.

The same object is included in `/auth/me` as `appearance`, so the first render after sign-in needs no extra request.

## Storage

- Migration `V13__appearance.sql` creates `user_appearance`: one row per user, check constraints on every enum, and `ON DELETE CASCADE` from `users`. It is additive only. A missing row means the defaults.
- These settings live in existing `user_preferences` columns, so 1.x clients keep working:

  | Setting | Column |
  |---------|--------|
  | `appearance_mode` | `theme` (light/dark/system) |
  | `interface_density` | `dashboard_layout` |
  | `hide_balances_by_default` | `privacy` |
  | `motion_preference = REDUCED` | `reduced_motion` |

- In the browser, `localStorage["finora-appearance"]` holds the same display settings for the pre-paint script. `finora-theme` is still written for 1.x compatibility.

## Production

V13 has **not** been applied to production. It runs automatically through Flyway on the next deploy of this branch, which needs the owner's approval.
