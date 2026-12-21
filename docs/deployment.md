# Deploying GunasoTrack

GunasoTrack is one Docker image plus a database. Every setting comes from environment variables (see the table in
the [README](../README.md#run-it-locally)), and `GET /actuator/health` tells the platform when the app is ready.

The live demo runs for free on **Render** (the app, from the `Dockerfile`) with **Neon** (managed PostgreSQL).

## Why Render + Neon

The goal for the demo is **free, simple and honest about its limits**.

- **Render** builds the existing `Dockerfile` straight from GitHub, and its settings are plain forms. Its free
  web service has 512 MB of memory, enough for this app (measured: about 180 MB in use after start-up with the
  sample data, and healthy under load with a 300 MB heap).
- **Neon** is free managed PostgreSQL that doesn't expire (Render's own free database is deleted after 30 days).
  The app has supported PostgreSQL from the start: its own Flyway migrations in `db/migration-postgresql`, and CI
  runs the full test suite on PostgreSQL 18 as well as MySQL 8.4.
- No free MySQL is left among the usual hosts (Aiven's free MySQL closed in December 2026), so PostgreSQL is
  the free option.

### What the free tier costs in behaviour

| Limit | Effect on GunasoTrack |
|---|---|
| Render **sleeps the app after 15 minutes** without visitors; the next visit wakes it in about a minute | The first page is slow. While asleep, the escalation and auto-close jobs don't run; on waking, the next check (within 5 minutes) catches up, because deadlines are compared with the real time |
| Render's free disk is **temporary**: lost on every restart, redeploy or sleep | Uploaded photos disappear. The sample complaints have no photos, so the demo stays complete. With a paid instance and a disk mounted at `/data/uploads`, photos are kept |
| Neon **pauses the database after 5 minutes** without queries; it wakes in well under a second | Not noticeable |
| Neon free: 1 GB of storage per project, 100 compute-hours a month | Far more than the demo needs |

Check [render.com/docs/free](https://render.com/docs/free) and [neon.com/pricing](https://neon.com/pricing)
for the current limits.

## Steps

### 1. Create the database on Neon

1. Sign in at [neon.com](https://neon.com) (GitHub sign-in works) and **create a project**: name `gunasotrack`,
   the newest PostgreSQL offered, and a region close to the one you'll pick on Render (for example AWS
   Singapore).
2. Open **Connect** on the project dashboard. Turn **Connection pooling off** (the app has its own pool, and
   Flyway prefers a direct connection), and note from the connection details:
   - the **host**, like `ep-cool-name-123456.ap-southeast-1.aws.neon.tech`
   - the **database** name (default `neondb`) and the **role** (user) name
   - the **password**

The connection string Neon shows (`postgresql://user:password@host/neondb?sslmode=require`) is not a JDBC URL.
The app needs it split into three variables (step 3).

### 2. Create the web service on Render

1. Sign in at [render.com](https://render.com) with GitHub.
2. **New → Web Service → Git provider → `bixal127/GunasoTrack`.** If the repository isn't listed, give Render's
   GitHub app access to it.
3. Render detects the `Dockerfile` (**Language: Docker**). Settings:
   - **Name:** `gunasotrack` (the address becomes `https://gunasotrack.onrender.com`, or with a suffix if taken)
   - **Region:** the one closest to the Neon region (for example Singapore)
   - **Branch:** `main`
   - **Instance type:** **Free**

### 3. Set the environment variables

In the same form under **Environment Variables** (or later in the service's **Environment** tab), add:

```env
SPRING_PROFILES_ACTIVE=postgres
DB_URL=jdbc:postgresql://<neon-host>/neondb?sslmode=require
DB_USERNAME=<neon-role>
DB_PASSWORD=<neon-password>
SEED_DEMO_DATA=true
MAIL_ENABLED=false
JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=60 -XX:+ExitOnOutOfMemoryError
```

- **`PORT` is not needed:** Render sets it, and the app listens on whatever `PORT` says.
- **`JAVA_TOOL_OPTIONS`** gives the JVM heap 60% of the 512 MB and leaves the rest for the JVM's own memory. If
  the JVM still runs out, it exits cleanly and Render restarts it, instead of hanging.
- `sslmode=require`: Neon only accepts encrypted connections, which is right for a database reached over the
  internet.

Optional:

| Variable | Why |
|---|---|
| `API_DOCS_PUBLIC=true` | let visitors open Swagger UI without signing in as the admin |
| `MAIL_ENABLED=true` + `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_AUTH=true`, `MAIL_STARTTLS=true` | send notification emails through an SMTP provider |

The image already sets `STORAGE_DIR=/data/uploads`, `SPRING_THYMELEAF_CACHE=true` and JSON (ECS) logs.

### 4. Health check, then deploy

1. Under **Advanced → Health Check Path**, enter **`/actuator/health`**. Render sends traffic to a new version
   only once this answers `UP`.
2. Click **Deploy Web Service**. The first build takes several minutes (Maven downloads the dependencies inside
   the Docker build); the first start creates the schema with Flyway and adds the demo data.
3. When the status shows **Live**, copy the address at the top of the page and add one more variable:
   `APP_BASE_URL=https://<your-service>.onrender.com`. Render redeploys by itself.

If a deploy fails, the **Logs** tab shows why; the last lines containing `ERROR` or `Caused by` matter most.

### 5. Check it

- `https://<address>/actuator/health` answers `{"status":"UP",...}`.
- The sign-in page lists the demo accounts (demo mode), and the dashboards show the sample complaints (the head of
  Water Supply sees escalated cases).
- Sign in as the citizen, file a complaint, and track its ticket number at `/track` in a private window.
- Sign in as the ward officer for that ward and move the complaint along.
- Sign in as the admin and open `/swagger-ui.html`.

## Running somewhere else

Any host that runs a Docker image works the same way: give it the image (`docker build -t gunasotrack .`), the
database variables, and `/actuator/health` as the health check.

- **MySQL instead of PostgreSQL:** `SPRING_PROFILES_ACTIVE=mysql` and
  `DB_URL=jdbc:mysql://<host>:3306/<db>?serverTimezone=UTC` (add `sslMode=REQUIRED` if the database is reached
  over the internet).
- **Keeping photos:** mount a persistent volume at `/data/uploads`. If the volume is owned by `root`, the image's
  unprivileged user (uid 10001) can't write to it; either change the volume's owner or run the container as root
  on that host.
- **More memory:** without `JAVA_TOOL_OPTIONS`, the image gives the heap 75% of the container's memory.

## Operations

- **Logs:** one JSON object per line (Elastic Common Schema), with no passwords or personal data. Escalations,
  failed emails and failed scheduled jobs are logged.
- **Backups:** Neon keeps a short restore window on the free plan; demo data can always be recreated by emptying
  the database and starting with `SEED_DEMO_DATA=true` (the sample complaints are added only to an empty
  database).
- **One instance:** keep the service at one instance (rate limits and the office calendar cache are in memory).
