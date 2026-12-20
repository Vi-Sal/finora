# English and Khmer in Finora

The flag menu is available on the sign-in screens, during onboarding, in the demo and in both account shells. English is the default. The device stores the last display language in `finora-language` for signed-out and offline pages. After sign-in the saved account preference takes precedence. The Telegram bot keeps its own language.

## Account preference

- `GET /api/v1/preferences` includes the existing `user_preferences.language`.
- `PATCH /api/v1/account/language` accepts `{"language":"km"}` or `{"language":"en"}`. The authenticated owner is taken from the session. Both roles can update their own language. The picker reverts on a failed save.
- No schema change is required. No financial amounts, user-entered names, transaction records or API enum values are translated.

## Adding copy

Use `tr("English phrase")` at render time for application copy and add a matching entry to `frontend/src/i18n/km.json`. The original phrase is the English fallback. Set an explicit option value when translating select labels. Keep query keys, dates used for filters, route paths and request payloads stable. The bundled Khmer font and date-fns Khmer locale provide consistent display across browsers.

Use `categoryName` only with the built-in flag returned by the API. Use `localMessage` and `insight` for supported server messages with variable parts. New server messages and unrecognized codes can fall back to English. Preserve technical identifiers, raw audit data and CSV field names.

## Monthly reports

The English PDF is served by the existing endpoint. Khmer downloads request `GET /api/v1/financial-health/reports/{period}/khmer-lines` under the same export permission, ownership check and rate limit. The server computes the lines using the same snapshot and decimal calculations. The browser renders the Khmer glyphs to a canvas with bundled Noto Sans Khmer and embeds the image in a PDF. Khmer report text is currently not searchable or selectable.

## Verification

Run the frontend unit tests, production build, backend tests and browser fixture as described in the project guide. The language tests cover form state, persistence, Khmer dates, phone layouts, category IDs and PDF downloads. The browser report test supplies sample monthly responses for a new account. FinanceIT checks the authenticated report endpoint against disposable PostgreSQL.

[Glacier desktop](screenshots/localization/glacier-km.png) · [RetroPop mobile](screenshots/localization/retropop-km.png)
