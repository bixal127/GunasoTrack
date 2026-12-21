# Deploying GunasoTrack

GunasoTrack is one Docker image plus a database. Every setting comes from environment variables (see the table in
the [README](../README.md#run-it-locally)), and `GET /actuator/health` tells the platform when the app is ready.

## Why Railway

The app needs three things a free "sleeping" tier can't give it:

1. **An always-on process.** The escalation job runs every 5 minutes and auto-close every hour. A host that puts
   the app to sleep when nobody visits would stop escalating, which is the main feature.
2. **A database that doesn't expire.** MySQL is what the app is developed and tested on (Testcontainers MySQL 8.4).
3. **A persistent disk for photos** (`STORAGE_DIR`), so uploads survive redeploys.

Railway's Hobby plan (about USD 5 a month, usage-based) runs the existing Dockerfile from GitHub, offers managed
MySQL in the same project on a private network, and supports a volume. Check
[railway.com/pricing](https://railway.com/pricing) for the current price before signing up.

## Steps

### 1. Create the project

1. Sign in at [railway.com](https://railway.com) with GitHub and choose the Hobby plan.
2. **New Project → Deploy from GitHub repo → `bixal127/GunasoTrack`.** Railway finds the `Dockerfile` and builds
   it. The first deploy will fail until the database settings below exist; that's expected.
3. Rename the service to `gunasotrack` (Settings → Service name).

### 2. Add MySQL

**+ New → Database → MySQL** in the same project. Keep the service name `MySQL`: the variables below refer to it
by that name. It is private by default; don't turn on public access.

### 3. Attach a volume for photos

Right-click the project canvas (or press `Ctrl+K`) → **Volume** → connect it to `gunasotrack`, mount path
**`/data/uploads`** (the image's `STORAGE_DIR`).

Railway mounts volumes as `root`, and the image runs as an unprivileged user (uid 10001), so that user could not
write to the volume. Set `RAILWAY_RUN_UID=0` (below) so the app can save photos. The image stays non-root
everywhere else.

### 4. Set the variables

On the `gunasotrack` service → **Variables → Raw editor**, paste and adjust:

```env
SPRING_PROFILES_ACTIVE=mysql
DB_URL=jdbc:mysql://${{MySQL.MYSQLHOST}}:${{MySQL.MYSQLPORT}}/${{MySQL.MYSQLDATABASE}}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
DB_USERNAME=${{MySQL.MYSQLUSER}}
DB_PASSWORD=${{MySQL.MYSQLPASSWORD}}
PORT=8080
APP_BASE_URL=https://<your-domain>.up.railway.app
SEED_DEMO_DATA=true
RAILWAY_RUN_UID=0
MAIL_ENABLED=false
```

Optional:

| Variable | Why |
|---|---|
| `API_DOCS_PUBLIC=true` | let visitors open Swagger UI without signing in as the admin |
| `MAIL_ENABLED=true` + `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_AUTH=true`, `MAIL_STARTTLS=true` | send notification emails through an SMTP provider |

The image already sets `STORAGE_DIR=/data/uploads`, `SPRING_THYMELEAF_CACHE=true` and JSON (ECS) logs.
`useSSL=false` is acceptable here because the app reaches MySQL over Railway's private network, never the internet.

### 5. Domain and health check

1. **Settings → Networking → Generate Domain**, target port **8080**. Put that address in `APP_BASE_URL`.
2. **Settings → Deploy → Healthcheck Path: `/actuator/health`.** A new version only receives traffic once this
   answers `UP` (first start takes about 30 seconds: Flyway creates the schema and the demo data is added).
3. Redeploy.

### 6. Check it

- `https://<domain>/actuator/health` answers `{"status":"UP",...}`.
- The sign-in page lists the demo accounts (demo mode), and the dashboards show the sample complaints (the head of
  Water Supply sees escalated cases).
- Sign in as the citizen, file a complaint with a photo, and track its ticket number at `/track` in a private window.
- Sign in as the ward officer for that ward and move the complaint along.
- **Redeploy, then open the complaint again: the photo must still be there** (proves the volume works).
- Sign in as the admin and open `/swagger-ui.html`.

## Running somewhere else

Any host that runs a Docker image works the same way: give it the image (`docker build -t gunasotrack .`), the
variables above with your own database address, a persistent volume at `/data/uploads`, and `/actuator/health` as
the health check. On PostgreSQL use `SPRING_PROFILES_ACTIVE=postgres` and a `jdbc:postgresql://...` URL.

If the host's disk is temporary and no volume is available, uploaded photos are lost on every redeploy; say so on
the demo, or add a database- or object-storage-backed `FileStorage` (the interface is already separate).

## Operations

- **Logs:** one JSON object per line (Elastic Common Schema), with no passwords or personal data. Escalations,
  failed emails and failed scheduled jobs are logged.
- **Backups:** enable backups on the MySQL service if the data matters; demo data can always be recreated by
  starting with an empty database and `SEED_DEMO_DATA=true`.
- **One instance:** keep the service at one replica (rate limits and the office calendar cache are in memory,
  and Railway volumes can't be shared by replicas anyway).
