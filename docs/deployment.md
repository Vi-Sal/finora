# Deployment

## Configuration

| Variable | Value or purpose |
| --- | --- |
| `DATABASE_URL` | `jdbc:postgresql://aws-0-ap-northeast-1.pooler.supabase.com:5432/postgres?sslmode=require` for the supplied session pooler. For production use `sslmode=verify-full` with a trusted CA and hostname-verifiable pooler certificate. |
| `DATABASE_USERNAME` | Supplied pooler user `postgres.ojqignpakzgfhcnmujlh` or an appropriately scoped database role. |
| `DATABASE_PASSWORD` | Password for that database role. |
| `DATABASE_POOL_SIZE` | Hikari maximum, default 5. Minimum idle is 1. |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Credentials of the Google OAuth **Web application** client. |
| `GOOGLE_ALLOWED_EMAILS` | Comma-separated exact addresses. Matching is case-insensitive. All profiles enforce the allowlist and verified Google email. A blank production allowlist prevents startup. |
| `APP_BASE_URL` | Public origin without a trailing slash, such as `https://finora.onrender.com`. |
| `FRONTEND_URL` | Vite origin for hot reload. Empty for the production or bundled frontend. |
| `PORT` | Hosting provider port, default 8080. |
| `SPRING_PROFILES_ACTIVE`, `COOKIE_SECURE` | Local HTTP uses `local` and `false`. Render uses `prod` and enforces secure cookies. |
| `SUPABASE_URL`, `SUPABASE_STORAGE_SERVICE_KEY`, `SUPABASE_RECEIPTS_BUCKET` | Optional server-only storage origin, service credential and private bucket name. Leave empty to disable receipt upload. |

The template contains no usable secrets. Keep actual values in your local ignored environment file or in Render’s secret environment settings. Never pass the storage credential to Vite.

## Google Cloud

1. Select or create the Google Cloud project. Under Google Auth Platform, configure Branding, Audience and Data Access. Set the application name to Finora and supply your support and contact email.
2. Use the audience appropriate to your Google organization. For an external app in testing, add each authorized personal account as a test user. Request `openid`, `profile` and `email`.
3. Create an OAuth client of type **Web application**. Add the exact authorized redirect URIs:
   - `http://localhost:8080/login/oauth2/code/google`
   - `https://<your-actual-render-host>/login/oauth2/code/google`
4. Store the client ID and secret on the backend. Set the same exact public origin in `APP_BASE_URL` and add each permitted address to `GOOGLE_ALLOWED_EMAILS`.
5. Sign in from the application. Verify the intended account reaches onboarding, refresh the page, sign out and verify that a private API then returns 401. Try an unlisted account to verify the denial screen.

Spring Security manages authorization state, OIDC nonce and ID-token validation. Finora persists the stable Google subject. [Google OpenID Connect guide](https://developers.google.com/identity/openid-connect/openid-connect)

## Supabase PostgreSQL and migrations

Use the supplied shared **session pooler** on port 5432. In Supabase Database settings obtain the applicable CA certificate. For a Render Secret File mounted at `/etc/secrets/supabase-ca.crt`, append `?sslmode=verify-full&sslrootcert=/etc/secrets/supabase-ca.crt` when the pooler supports that trust chain. Check the certificate and DNS name for the actual endpoint. [Supabase connection guidance](https://supabase.com/docs/guides/database/connecting-to-postgres)

Before first startup, back up the database and inspect its existing schemas and tables using the SQL editor:

```sql
select table_schema,table_name from information_schema.tables
where table_schema not in ('pg_catalog','information_schema') order by 1,2;
```

Finora also inspects the target schema on startup. A populated `finora` schema without Flyway history requires operator review. Flyway creates and migrates its own schema, with clean disabled and baseline-on-migrate left off. Hibernate validates mapped entities. Keep `finora` outside Supabase’s exposed Data API schemas. Grant migration privileges only for this application. A separate migration identity can be supplied with Spring’s `SPRING_FLYWAY_USER` and `SPRING_FLYWAY_PASSWORD`; grant the runtime role usage, DML and access to Finora functions, sequences and views.

With the environment loaded, start the backend with `./gradlew bootRun` or the production container. Successful startup applies the migrations. Verify in the SQL editor:

```sql
select version,description,success from finora.flyway_schema_history order by installed_rank;
select table_name from information_schema.tables where table_schema='finora' and table_type='BASE TABLE' order by 1;
select indexname from pg_indexes where schemaname='finora' order by 1;
select conname,contype from pg_constraint where connamespace='finora'::regnamespace order by 1;
```

## Private receipts

Create a **private** Supabase Storage bucket. Limit uploads to 5 MiB and JPEG, PNG, WebP or PDF. Supply the three optional storage variables. The backend checks ownership, file size, file signatures, declared media type and the bucket’s private flag before uploading. Downloads go through the same authenticated application. On account deletion, PostgreSQL queues the object keys for a retryable cleanup job. Keep storage credentials available until the deletion queue drains. [Supabase Storage access control](https://supabase.com/docs/guides/storage/security/access-control)

## Render

Push this repository to a GitHub repository you control and connect it to Render. Choose **New → Blueprint**, select the repository containing `render.yaml`, set the secret values above, then apply the blueprint. It builds one Docker web service and checks `/actuator/health`. The Java runtime runs as user `finora`. TLS terminates at Render. Keep direct upstream access restricted to the trusted proxy. Frontend and backend share the same public hostname. [Render Blueprint reference](https://render.com/docs/blueprint-spec)

The process stores sessions in memory. A restart or instance replacement requires users to sign in again. Database records and receipt objects persist. Run a single application instance for browser-session continuity. A sleeping service processes no schedules until it wakes. The scheduler catches up in bounded batches and retains pending items that lack sufficient funds. Database uniqueness, user-level locking and transaction boundaries prevent duplicate postings during retries.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| OAuth redirect mismatch | Exact scheme, host, port and callback path in both Google Cloud and `APP_BASE_URL`. |
| OAuth access denied | Google test-user audience, verified email and Finora allowlist. |
| API returns 401 or 403 | Reauthenticate after session expiry. Retrieve a fresh CSRF token before a write. Use one hostname consistently in development. |
| Database connection or migration failure | Pooler host, username suffix, password, certificate trust, schema ownership and existing Flyway history. Inspect before changing anything. |
| Conversion unavailable | Enter an effective rate before posting cross-currency activity. Historical transaction rates are immutable. |
| Recurring item remains pending | Check the due date in the profile timezone, available wallet funds, category status and automatic-post setting. |
| Dashboard opens on the wrong local port | Set `FRONTEND_URL` for Vite and clear it when serving the bundled frontend. |
| Browser tests cannot find Docker or Chrome | Start Docker Desktop. Use a reachable Docker context and install Playwright Chromium or set `CHROME_PATH`. |

