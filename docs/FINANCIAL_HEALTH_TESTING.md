# Financial Health verification

Use Java 21, Node 22, Chrome and disposable PostgreSQL through Testcontainers. Run `./gradlew test bootJar` in backend and `npm test` and `npm run build` in frontend. The browser fixture uses an isolated Postgres database and simulated Telegram.

The new policy tests cover threshold inclusivity, weighted calculations, missing data and normalization. The HTTP integration test covers configuration ownership, score calculation on posted records, history, reporting and simulation isolation. Existing admin tests cover dynamic menu and role constraints. See the release verification report for run results.
