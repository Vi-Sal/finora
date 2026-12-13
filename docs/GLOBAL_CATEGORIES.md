# Global categories (Finora 2.1)

The administrator can add income and expense categories that every user can select when recording transactions, budgets and recurring payments.

## How it works

- The admin console has a **Global Categories** page (`/admin/categories`, permission `CATEGORY_GLOBAL_MANAGE`, menu `ADMIN_GLOBAL_CATEGORIES`).
- A global category is a template in `global_categories` (V14). Every USER account gets **its own linked copy** in `categories` (`global_category_id`). Transactions, budgets and recurring payments keep their existing `(user_id, category_id)` foreign keys, so ownership checks are unchanged.
- **Create:** a copy goes to every USER account at once. If a user already has a category with the same type and name, that category is linked instead of duplicated.
- **New users** get the copies at sign-up. `GET /categories` also adds any missing copies, so nothing is lost to timing.
- **Edit:** name, icon and colour reach every copy. The type is fixed after creation. A user who already has another category with the new name keeps the old name on their copy. Optimistic locking (`version`) returns 409 for stale edits.
- **Archive/Restore:** hides or shows every copy for selection. Nothing is ever deleted; past records keep their category.
- **Users** see a *Global* label in Settings → Categories. They can mark it as favourite, but can't rename or archive it (403).

## Built-in defaults and usage (V15)

- The 26 categories every account has been created with since 1.0 are built-in global categories: 9 income (Salary … Other income) and 17 expense (Food & dining … Other expenses). They show a **Built-in** label (`created_by` is null). V15 linked every existing account's matching category (same type and exact name). It renamed, archived and deleted nothing.
- New accounts are seeded from the **active** global categories, so a default the admin archives is no longer given to new users, and one the admin adds is.
- The console shows, for each category:
  - **Transactions:** recorded (POSTED) transactions using it, across all users, and its share of all categorised transactions.
  - **Users:** people who have used it at least once.
  - **Accounts:** accounts that have it.
- Summary cards: active, income, expense, built-in, transactions categorised, unused.
- These are counts only. No amounts are returned or shown.
- Effect for existing users: their default categories are now marked Global, so they can favourite them but no longer rename or archive them. Categories they created themselves are unchanged.

## API (admin only)

| Method | Path | Notes |
|--------|------|-------|
| GET | `/api/v1/admin/categories` | All global categories with `builtin`, `accounts`, `transactions` (POSTED) and `users_using` counts |
| POST | `/api/v1/admin/categories` | `{name, type: INCOME\|EXPENSE, color?: #RRGGBB, icon?}`; 409 on a duplicate name (case-insensitive) |
| PUT | `/api/v1/admin/categories/{id}` | `{name, color, icon, version}` |
| POST | `/api/v1/admin/categories/{id}/archive` | Hides from selection for everyone |
| POST | `/api/v1/admin/categories/{id}/restore` | Shows again |

Every change is written to the admin audit log: `GLOBAL_CATEGORY_CREATED`, `_UPDATED`, `_ARCHIVED`, `_RESTORED`.

## Boundaries

Categories carry no money. These endpoints never read or write amounts, transactions, entries or balances, and they don't use `db.lock`. The admin still can't change any financial record.

## Tests

- `AdminIT.globalCategoriesReachEveryAccountWithoutTouchingFinance`: permissions, validation, distribution to every account, linking same-named categories, the user-side lock, rename propagation, stale-version conflict, archive/restore, new-user copies, audit entries, and an unchanged transaction count.
- `e2e/global-categories.spec.ts`: the admin creates a category in the console; a user records an expense with it and sees it marked Global.
