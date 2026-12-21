# GunasoTrack

**Municipal grievance and service request tracker with SLA escalation.** "Gunaso" means complaint in Nepali.

[![CI](https://github.com/bixal127/GunasoTrack/actions/workflows/ci.yml/badge.svg)](https://github.com/bixal127/GunasoTrack/actions/workflows/ci.yml)

**Live demo:** _link added after deployment_ (free hosting: the first visit can take about a minute while the app
wakes up) · **API docs:** `/swagger-ui.html` on the live site (sign in as the
demo administrator) · **Demo accounts:** [below](#demo-accounts)

> **Scope note:** a working prototype built around a real problem in Nepal. No municipality uses it.

## The problem

Citizens report local problems (burst water pipes, broken streetlights, uncollected garbage, potholes, blocked
drains) at ward offices, by phone or on social media. Complaints get lost, nobody owns them, nobody works to a
deadline, citizens can't see progress, and the municipality has no data on which wards or departments are slow.

## The solution

A citizen files a complaint with a category, ward, location and photos, and gets a ticket number. GunasoTrack sends
it to the right department and ward officer, starts a deadline (SLA) based on the category, moves it through a
strict lifecycle, escalates it automatically when deadlines are missed, lets anyone track it publicly by ticket
number, and gives the municipality dashboards on SLA compliance, resolution time and citizen satisfaction.

## Screenshots

From the demo data. **An officer's view of an overdue, escalated complaint**: the deadline counts office time only,
internal notes are for staff, and the buttons come from the state machine.

![Officer's complaint page](docs/screenshots/officer-complaint.png)

| Admin dashboard | Staff case list |
|---|---|
| ![Admin dashboard](docs/screenshots/admin-dashboard.png) | ![Case list with filters](docs/screenshots/staff-case-list.png) |
| **Citizen: a fix waiting for confirmation** | **Public tracking, no sign-in** |
| ![Citizen's complaint page](docs/screenshots/citizen-complaint.png) | ![Public tracking](docs/screenshots/public-tracking.png) |

## Features

**For citizens**
- File a complaint with up to 5 photos and get a ticket number like `GRV-2026-000123`. While typing, the form
  shows similar open complaints nearby ("Already reported?") so the citizen can follow one instead of filing again.
- Follow progress on a timeline, get in-app (and optional email) notifications, confirm the fix or reopen it,
  appeal a rejection once, and rate the service 1 to 5 when it is closed.
- **Public tracking** by ticket number with no sign-in and no personal data.

**For staff**
- **Automatic routing:** the category decides the department; the ward's officer for that department gets it,
  or the department head if there is none.
- **A strict lifecycle** (state diagram below) with reasons required where they matter, internal notes, and an
  append-only history of who did what.
- **Deadlines in office time:** first response and resolution deadlines that skip nights, weekends and holidays,
  pause while on hold, and show a live countdown.
- **Automatic escalation** every 5 minutes: at risk (75% of the time used) to the officer, overdue to the
  department head, critically overdue (late by twice the fix time) to the auditor's list. A resolved complaint
  the citizen doesn't answer is closed after 7 days.
- **Case list** with filters (status, ward, department, category, priority, deadline status, assigned to me,
  escalated, dates, text search), sorting and paging, showing only what each person may open.
- **Duplicates:** merge a complaint into an open one; its reporter then follows the main complaint, and when 5 or
  more people report the same problem its priority goes up.

**For management**
- **Dashboards per role** (Chart.js, each chart with a table view): received vs resolved, share fixed on time per
  department and ward, time to fix, top categories, satisfaction, and the most overdue cases.
- **Reports:** on-time share and time to fix for any period, a monthly **PDF**, and the case list as **CSV**.
- **Administration:** users and roles, ward and department assignments, categories, versioned SLA rules, office
  hours and holidays. An auditor role can read everything and change nothing.

## Tech stack

Java 25 · Spring Boot 4.2 (Spring MVC, Spring Security, Spring Data JPA, Spring Session JDBC, Actuator) ·
Thymeleaf + Bootstrap 5.3 + plain JavaScript + Chart.js 4 · springdoc-openapi (Swagger UI) · Apache PDFBox ·
Flyway · MySQL/MariaDB (PostgreSQL profile) · JUnit 6, Mockito, Testcontainers · Docker · GitHub Actions

## Architecture

```mermaid
flowchart LR
    citizen([Citizen]) & staff([Staff / admin]) --> pages
    public([Anyone]) --> track

    subgraph app [Spring Boot application]
        pages["Thymeleaf pages<br/>+ plain JavaScript"] -->|"fetch, session + CSRF"| api
        track["/track page"] --> api
        api["REST API /api/v1<br/>ProblemDetail errors"] --> services
        services["Services<br/>access policy · state machine<br/>SLA engine · routing"] --> repos["Spring Data JPA"]
        scheduler["SlaScheduler<br/>every 5 min / hourly"] --> services
        services -.->|after commit| notify["Notifications<br/>in-app + async email"]
    end

    repos --> db[("MySQL / PostgreSQL<br/>Flyway migrations")]
    services --> files[("Photo storage<br/>STORAGE_DIR")]
    notify -.-> smtp[(SMTP server)]
```

The pages are rendered by Thymeleaf, but every action goes through the same REST API that Swagger documents
(API-first), so the UI could be replaced without touching the rules. The code is organised **by feature**
(`complaint`, `sla`, `notification`, `report`, `organisation`, `user`, ...), each with its controller, service,
repository and DTOs.

## Data model

18 tables (plus Spring Session's 2), created by Flyway with foreign keys, unique and CHECK constraints. The
relationships are below; the [full ER diagram with columns](docs/phase-0-design.md#3-er-diagram) is in the design.

```mermaid
erDiagram
    USERS ||--o{ STAFF_ASSIGNMENTS : "works as"
    WARDS |o--o{ STAFF_ASSIGNMENTS : covers
    DEPARTMENTS ||--o{ STAFF_ASSIGNMENTS : in
    DEPARTMENTS ||--o{ CATEGORIES : handles
    CATEGORIES ||--o{ SLA_RULES : versions
    WARDS ||--o{ COMPLAINTS : "located in"
    CATEGORIES ||--o{ COMPLAINTS : type
    DEPARTMENTS ||--o{ COMPLAINTS : "owned by"
    SLA_RULES ||--o{ COMPLAINTS : snapshot
    USERS ||--o{ COMPLAINTS : reports
    USERS |o--o{ COMPLAINTS : "officer / staff"
    COMPLAINTS |o--o{ COMPLAINTS : "parent of (merge)"
    COMPLAINTS ||--o{ COMPLAINT_HISTORY : "audit trail"
    COMPLAINTS ||--o{ COMPLAINT_COMMENTS : has
    COMPLAINTS ||--o{ ATTACHMENTS : has
    COMPLAINTS ||--o{ ESCALATIONS : escalated
    COMPLAINTS ||--o{ COMPLAINT_FOLLOWERS : "followed by"
    USERS ||--o{ COMPLAINT_FOLLOWERS : follows
    COMPLAINTS ||--o| FEEDBACK : rated
    USERS ||--o{ NOTIFICATIONS : receives
```

## Complaint lifecycle

```mermaid
stateDiagram-v2
    [*] --> NEW : citizen files (SLA cycle starts)
    NEW --> ASSIGNED : ACCEPT_AND_ASSIGN
    NEW --> REJECTED : REJECT (reason)
    NEW --> MERGED : MARK_DUPLICATE
    ASSIGNED --> IN_PROGRESS : START_WORK
    ASSIGNED --> ASSIGNED : REASSIGN (reason)
    ASSIGNED --> MERGED : MARK_DUPLICATE
    IN_PROGRESS --> ASSIGNED : REASSIGN (reason)
    IN_PROGRESS --> ON_HOLD : PUT_ON_HOLD (reason, SLA pauses)
    ON_HOLD --> IN_PROGRESS : RESUME (deadline moves)
    IN_PROGRESS --> RESOLVED : RESOLVE (note)
    RESOLVED --> CLOSED : CONFIRM (citizen)
    RESOLVED --> CLOSED : AUTO_CLOSE (after 7 days)
    RESOLVED --> REOPENED : REOPEN (max 2, new SLA cycle)
    REOPENED --> ASSIGNED : ACCEPT_AND_ASSIGN
    REJECTED --> NEW : APPEAL (once, to the department head)
    MERGED --> CLOSED : PARENT_CLOSED (system)
    CLOSED --> [*]
```

## Key engineering decisions

| Question | Answer |
|---|---|
| **Why a state machine?** | Every status change goes through one endpoint, `POST /api/v1/complaints/{id}/transitions`, and one table of allowed moves in `ComplaintStateMachine` (plain Java, unit-tested arrow by arrow). Nothing can skip a step or a rule, and every change writes an append-only history row in the same transaction. `GET .../allowed-actions` drives the buttons, so the UI never guesses. |
| **How is SLA time calculated across weekends and holidays?** | `BusinessTimeCalculator` adds and measures working time in Nepal time, counting only office hours and skipping days off and holidays (or every hour for a 24/7 rule). 25 unit tests, including 2,000 random add-then-measure round trips. Time on hold moves the deadline by the office time spent on hold. |
| **What happens when an admin changes an SLA rule?** | Rules are versioned: a change adds a new version and old versions are never edited (there is no PUT or DELETE). Each complaint keeps a **snapshot**, the rule version in force when it was filed, so its deadline never moves under it. |
| **What if two officers change the same case at once?** | Optimistic locking: each change sends the complaint's `version`, and a stale one gets **409 Conflict** instead of overwriting the other person's work. The row is also locked during the change, so simultaneous requests queue up instead of deadlocking (tested with 6 at once). |
| **How do you stop a complaint from being escalated twice?** | Three guards: the scheduler's update only succeeds from a lower level and the version it read (a conditional update), the complaint's `@Version`, and a database **unique key on (complaint, level)**. Tested with four scheduler runs at once: exactly one row per level. |
| **How do you stop a Ward 5 officer from seeing Ward 7's data?** | URL rules handle roles; `ComplaintAccessPolicy` then checks **each record** against the person's ward and department assignments. A complaint you may not see is **404** (its existence isn't revealed); one you may see but not act on is **403**. Case-list queries apply the same rule in SQL. |
| **What if the email server is down?** | Notifications are sent only **after the transaction commits**, email on another thread. A failed email never rolls back a status change, and a rolled-back change sends nothing (both tested). |
| **Why API-first?** | The pages call the same `/api/v1` the Swagger UI documents, with session sign-in and CSRF. Errors are RFC 9457 `ProblemDetail` JSON everywhere, with field errors for bad input. |

More decisions (ticket numbers without duplicates, photo checks by magic bytes, rate limits, time zones) are in
the [Phase 0 design](docs/phase-0-design.md#2-design-decisions-my-proposals-change-any-you-disagree-with).

## Demo accounts

On an empty database, demo mode (`SEED_DEMO_DATA=true`, the local default) adds 9 wards, 6 departments and categories
with SLA rules, the accounts below, and about 19 **sample complaints** from the last five months in every state:
closed on time and late, rated, reopened, merged, rejected, on hold, overdue and escalated, and just filed. They are
not inserted as rows: `DemoComplaintSeeder` files and works them through the real services while a demo-only clock
(`DemoClock`) is wound back to each step's moment, and the deadline check runs every 3 hours of that past, so
deadlines, escalations, history and notifications are exactly what the application would have produced.

Every account below uses the password `Demo@1234`:

| Role | Email | Covers |
|---|---|---|
| Citizen | citizen@gunasotrack.test | own complaints |
| Field staff | staff.ward5@gunasotrack.test | Water Supply, Ward 5 |
| Ward officer | officer.ward5@gunasotrack.test | all departments, Ward 5 |
| Ward officer | officer.ward7@gunasotrack.test | all departments, Ward 7 |
| Department head | head.water@gunasotrack.test | Water Supply, every ward |
| Administrator | admin@gunasotrack.test | setup and users |
| Auditor (Mayor's Office) | auditor@gunasotrack.test | read-only, everything |

## Run it locally

Needs Java 25 and a MySQL 8 or MariaDB 10.4+ server (XAMPP works). The database `gunasotrack` is created on first start.

```bash
./mvnw spring-boot:run          # Windows: mvnw.cmd spring-boot:run
```

Open http://localhost:8080. Settings (all optional locally):

| Variable | Default | Meaning |
|---|---|---|
| `DB_URL` | `jdbc:mysql://localhost:3306/gunasotrack?...` | JDBC URL |
| `DB_USERNAME` / `DB_PASSWORD` | `root` / empty | database account |
| `SPRING_PROFILES_ACTIVE` | `mariadb` | `mysql` for MySQL 8, `postgres` for PostgreSQL |
| `SEED_DEMO_DATA` | `true` | add demo data and show demo accounts on the sign-in page |
| `SEED_DEMO_COMPLAINTS` | `true` | with demo data, also add about 19 sample complaints (only into an empty complaints table) |
| `PORT` | `8080` | HTTP port |
| `APP_BASE_URL` | `http://localhost:8080` | used in links sent by email |
| `STORAGE_DIR` | `./data/uploads` | where photos are stored |
| `RATE_LIMIT_TRACK` / `RATE_LIMIT_LOGIN` | `30` / `10` | requests per minute per IP for tracking / sign-in attempts |
| `SCHEDULER_ENABLED` | `true` | run the background jobs (deadline checks and escalation, auto-close) |
| `ESCALATION_INTERVAL_MS` | `300000` | how often deadlines are checked, in milliseconds |
| `MAIL_ENABLED` | `false` | send notification emails as well as in-app ones |
| `MAIL_HOST` / `MAIL_PORT` | `localhost` / `1025` | SMTP server |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | empty | SMTP sign-in, if the server needs one (with `MAIL_SMTP_AUTH=true`, `MAIL_STARTTLS=true`) |
| `MAIL_FROM` | `GunasoTrack <no-reply@gunasotrack.test>` | sender address |
| `SPRING_THYMELEAF_CACHE` | `false` | set `true` in production |
| `API_DOCS_PUBLIC` | `false` | open Swagger UI to everyone (otherwise administrators only) |

### With Docker

```bash
docker build -t gunasotrack .
docker run -p 8080:8080 -e DB_URL=jdbc:mysql://host.docker.internal:3306/gunasotrack -e SPRING_PROFILES_ACTIVE=mysql gunasotrack
```

## Tests

```bash
./mvnw verify
```

- **Unit tests** always run.
- **Integration tests** start the whole application against a real database. With Docker running they use a
  throwaway MySQL 8.4 container (Testcontainers). Without Docker, point them at an empty local database instead:

  ```bash
  ./mvnw verify "-Dit.db.url=jdbc:mysql://localhost:3306/gunasotrack_it?createDatabaseIfNotExist=true" -Dit.db.platform=org.hibernate.dialect.MariaDBDialect
  ```

  (leave out the last flag on MySQL). On PostgreSQL, add
  `-Dspring.flyway.locations=classpath:db/migration-postgresql` and a `jdbc:postgresql:` URL. With neither Docker
  nor a URL, they are skipped and reported as skipped.
- GitHub Actions runs the full suite twice on every push to `main`: on MySQL 8.4 and on PostgreSQL 18, the
  database the live demo uses.


The suite has 285 tests. Besides unit tests of the state machine, the SLA calculator and the access policy, the
integration tests cover what matters most under real conditions: two officers changing the same case (one gets
409), escalation run twice at once (one row per level), 50 complaints filed in parallel (unique ticket numbers),
another ward's complaint (404), public tracking without personal data, no notification after a rollback, and
migrations on an empty database.

## API docs

Swagger UI is at `/swagger-ui.html` and the OpenAPI document at `/v3/api-docs`. They describe every `/api/v1`
operation. Both are for administrators (sign in as `admin@gunasotrack.test` first), or for everyone with
`API_DOCS_PUBLIC=true`. The API uses the session from `/login`, plus the CSRF token in an `X-CSRF-TOKEN` header
on writes.

## Deployment

The app is one Docker image (the multi-stage `Dockerfile`) plus a MySQL or PostgreSQL database, configured
entirely through environment variables. The live demo runs for free on Render (the Docker image) with Neon
(managed PostgreSQL); step-by-step instructions and the free tier's limits are in
[docs/deployment.md](docs/deployment.md).

## Known limitations

- **Built for one instance.** Rate limits are counted in memory, and the office calendar is cached in memory and
  refreshed only on the instance where an admin changed it. The scheduled jobs themselves are safe on several
  instances (escalation can't happen twice).
- **Photos on disk.** Uploads go to `STORAGE_DIR`, which must be a persistent volume in production. The free
  demo host has no persistent disk, so photos uploaded there disappear on restart. Object storage would be the
  next step.
- **The free demo sleeps.** After 15 minutes without visitors the host stops the app; the first visit wakes it
  in about a minute, and escalation checks resume within 5 minutes of waking.
- **Priority doesn't change deadlines.** A priority override or boost changes sorting and dashboards, not the
  SLA (deadlines come only from the category's rule).
- **English only**, no SMS, no maps: a plain location text field.

## Future work

Nepali/English language switch, map pins for locations, SMS notifications, AI auto-categorisation of complaints,
support for several municipalities, a public open-data API, and a mobile-friendly app (PWA) for field staff.

## Project docs

- [Phase 0 design](docs/phase-0-design.md): requirements, full ER diagram, state machine, SLA rules, API list and
  design decisions
- [Build log](docs/build-log.md): what each development phase added
- [Deployment](docs/deployment.md): deploying to Render + Neon (free), or any Docker host
- [Demo video script](docs/demo-video-script.md): a 5-minute walkthrough

---

Built by Bishal Lamichhane.
