# Deployment

## Configuration

| Variable | Value or purpose |
| --- | --- |
| `DATABASE_URL` | `jdbc:postgresql://aws-0-ap-northeast-1.pooler.supabase.com:5432/postgres?sslmode=require` for the supplied session pooler. For production use `sslmode=verify-full` with a trusted CA and hostname-verifiable pooler certificate. |
| `DATABASE_USERNAME` | Supplied pooler user `postgres.ojqignpakzgfhcnmujlh` or an appropriately scoped database role. |
| `DATABASE_PASSWORD` | Password for that database role. |
| `DATABASE_POOL_SIZE` | Hikari maximum, default 5. Minimum idle is 1. |
| `APP_BASE_URL` | Public origin without a trailing slash, such as `https://finora.onrender.com`. |
| `FRONTEND_URL` | Vite origin for hot reload. Empty for the production or bundled frontend. |
| `PORT` | Hosting provider port, default 8080. |
| `SPRING_PROFILES_ACTIVE`, `COOKIE_SECURE` | Local HTTP uses `local` and `false`. Render uses `prod` and enforces secure cookies. |
| `JWT_SECRET` | Session-cookie signing key, at least 32 random bytes, different per environment. |
| `AUTH_OTP_HMAC_SECRET` | Key (≥32 random bytes) for hashing one-time codes, Telegram links, and browser bindings. Required in prod; `render.yaml` generates it. Other `AUTH_*` tuning values are listed in `.env.example`. |
| `TELEGRAM_*` | Finora Bot; see `TELEGRAM_SETUP.md` and `TELEGRAM_DEPLOYMENT.md`. In production `TELEGRAM_MODE=webhook` and `TELEGRAM_WEBHOOK_AUTO_REGISTER=true`. |
| `KEEP_AWAKE_ENABLED` | Self-ping to keep the free instance awake (below). |

`.env.example` lists exactly these. A feature that is built but switched off is configured only when needed and isn't in the template:

| Optional variable | Purpose |
| --- | --- |
| `SUPABASE_URL`, `SUPABASE_STORAGE_SERVICE_KEY`, `SUPABASE_RECEIPTS_BUCKET` | Optional receipt uploads to a private Supabase Storage bucket. Leave unset to disable. |

The template contains no usable secrets. Keep actual values in your local ignored environment file or in Render’s secret environment settings. Never pass the storage credential to Vite.

## Administration (Finora 1.8)

Administration needs no extra configuration. To create the single administrator, follow `ADMIN_PROVISIONING.md`: set `FINORA_ADMIN_BOOTSTRAP_ENABLED=true` and `FINORA_ADMIN_BOOTSTRAP_USER_ID=<uuid>`, deploy, then turn the flag off. The optional tuning variables are listed in `.env.example`.

## Sign-in

Finora 1.7 uses native usernames and passwords, verified through Telegram. Google sign-in and email delivery were removed, so no Google Cloud project or SMTP account is needed. Finora Bot must be configured (`TELEGRAM_*`), because registration, password reset and account upgrades all send their codes through it. See `AUTHENTICATION_ARCHITECTURE.md`.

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

Sign-ins are stateless JWT cookies backed by the `auth_sessions` table, so a restart or redeploy keeps users signed in. Live-update sockets reconnect by themselves after a restart. Run a single application instance (live updates are tracked in memory).

### Region (speed)

Every dashboard request makes about 15 database queries, run one after another. Render's default region is Oregon, while the Supabase project is in Tokyo (`ap-northeast-1`), so each query crosses the Pacific (roughly 120–150 ms). Put the web service and the database in the same or a nearby region. For Cambodia, use Render **Singapore** with Supabase **Singapore (ap-southeast-1)** or Tokyo. Render can't move an existing service between regions, so create a new service in the right region from the same repository, copy the environment, then delete the old one. `Db` also remembers the account, timezone and exchange-rate lookups for the length of a request (`common/RequestMemo.java`). Dashboard and analytics results are cached per user for up to 60 seconds (`dashboard/ReportCache.java`), and any committed change to that user's data clears them at once. The dashboard shows each card as soon as its own data arrives.

### Keeping the free instance awake

Render stops a free web service after 15 minutes without inbound traffic, and a sleeping service runs no schedules (recurring postings, Telegram summaries) and answers its first request slowly. `config/KeepAwake.java` therefore calls the service's own public URL, `RENDER_EXTERNAL_URL` + `/api/v1/ping`, every minute (`KEEP_AWAKE_INTERVAL_MS`, default 60000). Render sets `RENDER_EXTERNAL_URL` automatically, so nothing needs configuring; set `KEEP_AWAKE_URL` to override it or `KEEP_AWAKE_ENABLED=false` to turn it off. The request goes out through Render's public proxy, which is what counts as traffic.

`GET /api/v1/ping` is public, uses no database and returns `{"status":"ok","time":...}` with `Cache-Control: no-store`. Failures are logged once per outage, not every minute.

Limits: the self-ping only keeps an instance awake that is already running. After a deploy or restart the app starts pinging again by itself, but if Render ever does put it to sleep, nothing inside it can wake it; an external monitor (for example a free uptime checker hitting the same `/api/v1/ping` URL) covers that case. Running 24/7 uses about 744 instance hours a month, inside the free plan's 750 hours only if this is the workspace's only free service.

The scheduler catches up in bounded batches and retains pending items that lack sufficient funds. Database uniqueness, user-level locking and transaction boundaries prevent duplicate postings during retries.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| API returns 401 or 403 | Reauthenticate after session expiry. Retrieve a fresh CSRF token before a write. Use one hostname consistently in development. |
| Database connection or migration failure | Pooler host, username suffix, password, certificate trust, schema ownership and existing Flyway history. Inspect before changing anything. |
| Conversion unavailable | Enter an effective rate before posting cross-currency activity. Historical transaction rates are immutable. |
| Recurring item remains pending | Check the due date in the profile timezone, available wallet funds, category status and automatic-post setting. |
| Dashboard opens on the wrong local port | Set `FRONTEND_URL` for Vite and clear it when serving the bundled frontend. |
| Browser tests cannot find Docker or Chrome | Start Docker Desktop. Use a reachable Docker context and install Playwright Chromium or set `CHROME_PATH`. |

