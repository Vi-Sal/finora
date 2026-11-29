# Dynamic menus

`GET /api/v1/auth/me` returns, alongside the profile:

```json
{
  "role": "USER",
  "status": "ACTIVE",
  "permissions": ["PERSONAL_DASHBOARD_VIEW", "..."],
  "default_route": "/dashboard",
  "telegram_connected": true,
  "menus": [
    { "code": "DASHBOARD", "label": "Dashboard", "label_key": "menu.dashboard", "icon": "house", "path": "/dashboard", "group": "PERSONAL", "order": 1, "children": [] }
  ]
}
```

## Where the menus come from

`security/Menus.forRole` returns menus that meet all of these conditions:
- assigned to the role in `role_menus`
- active (`status`) and visible
- the role holds the menu's `required_permission`

They're ordered by `display_order`, with children nested under `parent_id`. Paths must start with `/`, which a database check enforces. The ADMIN default route is `/admin/dashboard`; for USER it's `/dashboard`.

## In the browser (`app/navigation.tsx`)

- **Icons:** icon names map to bundled Lucide components through a fixed registry. Unknown names fall back to a neutral icon, and nothing sent by the server is executed.
- **Allowed routes:** each shell has a list of the routes it implements (`USER_ROUTES` in `App.tsx`, `ADMIN_ROUTES` in `AdminShell.tsx`). A menu is shown only if its path is in that list.
- **Routing:** routes are mounted only for allowed menus. Any other path, including `/admin/*` for a USER, redirects to the role's home.
- **Shell choice:** `Session` picks the shell by `role`.
  - ADMIN uses the lazy-loaded `AdminShell` and never sees personal onboarding.
  - An account with no valid role sees a "no access" screen.
- **Mobile:** the bottom bar only shows links that the account's menus include.

## Seeded menus

- **USER:** Dashboard, Transactions, Wallets, Budgets, Savings, Recurring, Calendar, Analytics, Settings.
- **ADMIN:**
  - Management: Dashboard, User Management, Financial Analytics
  - Monitoring: Activity Logs, Telegram, System Health
  - Account: Settings, Security
  - Sign out is a console action.
