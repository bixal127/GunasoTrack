# GunasoTrack — Phase 0 design

Status: **approved** (2026-12-20). Section numbers in brackets, such as [§6], refer to sections of the original project brief.

---

## 1. Requirements summary

**Problem.** Citizens report local problems (burst water pipes, broken streetlights, uncollected garbage, potholes, blocked drains) at ward offices, by phone or on social media. Complaints get lost, nobody owns them, nobody works to a deadline, citizens can't see progress, and the municipality has no data on which wards or departments are slow.

**Product.** A citizen files a complaint (category, ward, location text, up to 5 photos) and gets a ticket number like `GRV-2026-000123`. The system:

1. **routes it**: category → department, ward → ward officer (or the department head if there's no officer),
2. **starts two SLA clocks** (first response and resolution) in working time, from a versioned rule,
3. moves it through a **strict state machine**, with every change audited in an append-only history,
4. **escalates automatically** (3 levels) when deadlines are at risk or missed, and never escalates twice,
5. lets **anyone track it** by ticket number without personal data,
6. spots **likely duplicates** while filing and lets officers merge them,
7. **notifies** reporters and followers (in-app and optional email) after each change commits,
8. gives each role a **dashboard**, plus PDF and CSV **reports** on SLA compliance, resolution time and satisfaction.

**Roles** [§4]: `CITIZEN`, `FIELD_STAFF`, `WARD_OFFICER`, `DEPARTMENT_HEAD`, `ADMIN`, `AUDITOR`. Each user has exactly one role. A staff member's scope (which wards and departments) comes from `staff_assignments`.

**What makes it more than a portal** [§1.3]: an API-first REST backend (`/api/v1`), record-level access control, a state machine, the SLA engine, idempotent escalation, optimistic locking, JPA Specifications search, Testcontainers integration tests, OpenAPI docs, `ProblemDetail` errors, and a live deployment with health checks.

**Scope note.** This is a prototype built around a real problem in Nepal. No municipality uses it.

---

## 2. Design decisions (my proposals; change any you disagree with)

These either fill a gap in the brief or choose between options it leaves open.

| # | Topic | Decision | Why |
|---|---|---|---|
| D1 | Access to a record you may not see | **404 Not Found** everywhere (API and pages). A record you *can* see but may not act on gives **403**. A transition that isn't allowed from the current state gives **409**. | 404 doesn't reveal that the record exists, for example another ward's ticket IDs. |
| D2 | Field staff "request resolved" [§4] | A **non-state action `REQUEST_RESOLUTION`** (IN_PROGRESS only, assigned staff only). It writes a history row (from = to = IN_PROGRESS), sets `resolution_requested_at` and notifies the officer. The officer then uses `RESOLVE`. | The transition table has no staff action for this. Adding a state would complicate the SLA. |
| D3 | Reopen limit [§5.2] | Reopen 1 goes back to the ward officer. **Reopen 2 is routed to the department head.** A third reopen is refused (the guard returns 409 with a message), but the citizen can still comment. | My reading of "maximum 2 reopens, after which it goes to the Dept Head". |
| D4 | SLA after REOPEN or APPEAL | A **new SLA cycle starts at the moment of the reopen or appeal**. Both due times are recalculated from that moment using the complaint's snapshot rule (same priority). | Otherwise a REOPENED or appealed case would have no deadline at all until someone accepts it. |
| D5 | Which deadline drives SLA status | Before the first response (NEW, REOPENED, appealed NEW), status is measured against `first_response_due_at`. After that it's measured against `resolution_due_at`. Final outcome: `MET` if resolved by the resolution deadline, otherwise `MISSED`. | One `sla_status` column stays meaningful for filtering and escalation. |
| D6 | Both deadlines start at filing time | `first_response_due_at` and `resolution_due_at` are both measured from the cycle start (filing, reopen or appeal), not from assignment. | The usual SLA meaning: the citizen waits from the moment they report. |
| D7 | Level 3 escalation threshold | "Overdue by more than 2× the resolution time" means the **overdue amount ≥ 2 × the resolution budget**, in working time. It's configurable (`app.escalation.critical-multiplier=2.0`). Levels 1–2 apply to whichever deadline is active (D5). Level 3 applies only to the resolution deadline. | The literal reading, and it can be tuned. |
| D8 | MERGED children | Children stay `MERGED`. Their reporters and followers get every parent update. When the parent becomes `CLOSED`, a **system action `PARENT_CLOSED`** moves each child MERGED → CLOSED in the same transaction. A closed child keeps its `parent_id` (migration V2 relaxed the V1 check that allowed a parent only while MERGED). | The brief says children close with the parent, but the table has no MERGED → CLOSED row. |
| D9 | Priority vs deadlines | Deadlines come from the category's SLA rule. A priority override (department head) or a follower boost changes **sorting and dashboards only**, not deadlines in v1. | Keeps snapshots simple. Can be changed later. |
| D10 | Ticket numbers | A `ticket_sequences` row per year, read with `SELECT … FOR UPDATE` (`@Lock(PESSIMISTIC_WRITE)`) in the filing transaction. A missing year row is created with insert-then-retry on duplicate key. The row is checked with a plain read before the locking read: on InnoDB, `FOR UPDATE` on a missing row locks the gap, which would block the insert. Rows for this year and next are created at startup. | Per-year numbering, never duplicated, and works on MySQL and PostgreSQL. |
| D11 | Time types | Entities use `Instant` (stored in UTC). `BusinessCalendar` converts to `ZonedDateTime` in `Asia/Kathmandu` (configurable `app.time-zone`). An injected `Clock` makes time testable (as in DriveWise). | Clear, and no time-zone bugs. |
| D12 | SLA status freshness | Stored in `complaints.sla_status` (indexed for filters). Recalculated on every transition and by the scheduler every 5 minutes. Queries for "breached" also check `due_at < now`, so a stale value can't hide a breach. | Fast filters without loading rows into Java. |
| D13 | Sessions | **Use Spring Session JDBC** (as in CampusEvents). | Sign-ins survive restarts and redeploys. DriveWise's in-memory sessions sign users out on every restart. |
| D14 | Uploads | A `FileStorage` interface with one implementation that writes to disk under `STORAGE_DIR`. File type is checked by magic bytes (JPEG `FF D8 FF`, PNG `89 50 4E 47`, WebP `RIFF…WEBP`), with no library. Files are served only by a permission-checked controller. | Follows the brief. If the chosen host's disk is temporary, a database-backed implementation can be swapped in (the DriveWise lesson) without touching callers. |
| D15 | Rate limiting | A small fixed-window in-memory filter: 30 requests per minute per IP on `/api/v1/public/track/**` and `/track`, and 10 per minute on `POST /login`. It returns 429 `ProblemDetail`. The client IP is resolved with `server.forward-headers-strategy=framework` behind a proxy. | Simple and explainable. Limits are per instance (documented). |
| D16 | Login lockout | 5 failed logins → `locked_until = now + 15 min`. The counter resets on success. Handled by authentication event listeners. | Matches "keep it simple". |
| D17 | Reserved words | Renamed columns: `notifications.is_read` (READ is reserved in MySQL), `holidays.holiday_date`, `wards.ward_no`, `ticket_sequences.seq_year`, `idempotency_keys.idem_key`. | Avoids quoting problems on both databases. |
| D18 | Package structure | **Package by feature**, with layers inside each feature (see §6). | At about 100 classes, one folder per feature is easier to navigate and explain than five huge layer folders. Each feature still has controller → service → repository → DTO. |
| D19 | Idempotency key | Included (optional table) for `POST /complaints` only, kept for 24 hours. | A double tap on "Submit" on a slow phone connection is realistic. |

---

## 3. ER diagram

```mermaid
erDiagram
    USERS {
        bigint id PK
        varchar full_name
        varchar email UK
        varchar phone
        varchar password_hash
        varchar role "CITIZEN, FIELD_STAFF, WARD_OFFICER, DEPARTMENT_HEAD, ADMIN, AUDITOR"
        boolean active
        int failed_logins
        timestamp locked_until
        timestamp created_at
    }
    WARDS {
        bigint id PK
        int ward_no UK
        varchar name
        boolean active
    }
    DEPARTMENTS {
        bigint id PK
        varchar name UK
        boolean active
    }
    STAFF_ASSIGNMENTS {
        bigint id PK
        bigint user_id FK
        bigint ward_id FK "null for department head"
        bigint department_id FK
        varchar role_in_assignment "OFFICER, FIELD_STAFF, HEAD"
        boolean active
    }
    CATEGORIES {
        bigint id PK
        varchar name UK
        bigint department_id FK
        varchar default_priority "LOW, MEDIUM, HIGH"
        boolean active
    }
    SLA_RULES {
        bigint id PK
        bigint category_id FK
        int version "unique with category_id"
        varchar priority
        int first_response_minutes
        int resolution_minutes
        boolean use_business_hours
        timestamp effective_from
        bigint created_by FK
        timestamp created_at
    }
    OFFICE_HOURS {
        bigint id PK
        int day_of_week UK "1 = Monday ... 7 = Sunday"
        time open_time
        time close_time
        boolean working
    }
    HOLIDAYS {
        bigint id PK
        date holiday_date UK
        varchar name
    }
    COMPLAINTS {
        bigint id PK
        varchar ticket_no UK "GRV-2026-000123"
        varchar title
        text description
        varchar location_text
        bigint ward_id FK
        bigint category_id FK
        bigint department_id FK "copied from category at filing"
        varchar priority
        varchar status
        bigint reporter_id FK
        bigint assigned_officer_id FK
        bigint assigned_staff_id FK
        bigint parent_id FK "set when MERGED, kept after it closes"
        bigint sla_rule_id FK "snapshot: immutable rule version"
        timestamp sla_cycle_started_at
        timestamp first_response_due_at
        timestamp resolution_due_at
        timestamp first_responded_at
        timestamp resolution_requested_at
        timestamp resolved_at
        timestamp closed_at
        timestamp paused_at
        int paused_total_minutes
        varchar sla_status "ON_TRACK, AT_RISK, BREACHED, MET, MISSED"
        int escalation_level "0 to 3"
        int reopen_count
        boolean appealed
        bigint version "optimistic lock"
        timestamp created_at
        timestamp updated_at
    }
    COMPLAINT_HISTORY {
        bigint id PK
        bigint complaint_id FK
        bigint actor_id FK "null = system"
        varchar action
        varchar from_status
        varchar to_status
        varchar note
        text details "changed fields as JSON text"
        timestamp created_at
    }
    COMPLAINT_COMMENTS {
        bigint id PK
        bigint complaint_id FK
        bigint author_id FK
        text body
        boolean internal "staff-only note"
        timestamp created_at
    }
    ATTACHMENTS {
        bigint id PK
        bigint complaint_id FK
        bigint comment_id FK "optional"
        bigint history_id FK "optional: before/after photo of a transition"
        bigint uploader_id FK
        varchar original_name
        varchar stored_name UK
        varchar content_type
        bigint size_bytes
        varchar kind "EVIDENCE, BEFORE, AFTER"
        timestamp created_at
    }
    ESCALATIONS {
        bigint id PK
        bigint complaint_id FK "unique with level"
        int level "1, 2, 3"
        varchar reason
        bigint escalated_to_id FK
        timestamp created_at
    }
    COMPLAINT_FOLLOWERS {
        bigint complaint_id PK, FK
        bigint user_id PK, FK
        timestamp created_at
    }
    FEEDBACK {
        bigint id PK
        bigint complaint_id FK, UK
        bigint citizen_id FK
        int rating "CHECK 1 to 5"
        varchar comment
        timestamp created_at
    }
    NOTIFICATIONS {
        bigint id PK
        bigint user_id FK
        bigint complaint_id FK
        varchar type
        varchar message
        boolean is_read
        timestamp created_at
    }
    TICKET_SEQUENCES {
        int seq_year PK
        int last_value
    }
    IDEMPOTENCY_KEYS {
        varchar idem_key PK
        bigint user_id FK
        bigint complaint_id FK "the result"
        timestamp created_at
    }

    USERS ||--o{ STAFF_ASSIGNMENTS : "works as"
    WARDS |o--o{ STAFF_ASSIGNMENTS : "covers"
    DEPARTMENTS ||--o{ STAFF_ASSIGNMENTS : "in"
    DEPARTMENTS ||--o{ CATEGORIES : "handles"
    CATEGORIES ||--o{ SLA_RULES : "versions"
    USERS ||--o{ SLA_RULES : "created by"
    WARDS ||--o{ COMPLAINTS : "located in"
    CATEGORIES ||--o{ COMPLAINTS : "type"
    DEPARTMENTS ||--o{ COMPLAINTS : "owned by"
    SLA_RULES ||--o{ COMPLAINTS : "snapshot"
    USERS ||--o{ COMPLAINTS : "reports"
    USERS |o--o{ COMPLAINTS : "officer / staff"
    COMPLAINTS |o--o{ COMPLAINTS : "parent of (merge)"
    COMPLAINTS ||--o{ COMPLAINT_HISTORY : "audit trail"
    USERS |o--o{ COMPLAINT_HISTORY : "actor"
    COMPLAINTS ||--o{ COMPLAINT_COMMENTS : "has"
    USERS ||--o{ COMPLAINT_COMMENTS : "writes"
    COMPLAINTS ||--o{ ATTACHMENTS : "has"
    COMPLAINT_COMMENTS |o--o{ ATTACHMENTS : "attached to"
    COMPLAINT_HISTORY |o--o{ ATTACHMENTS : "photo of step"
    COMPLAINTS ||--o{ ESCALATIONS : "escalated"
    COMPLAINTS ||--o{ COMPLAINT_FOLLOWERS : "followed by"
    USERS ||--o{ COMPLAINT_FOLLOWERS : "follows"
    COMPLAINTS ||--o| FEEDBACK : "rated"
    USERS ||--o{ NOTIFICATIONS : "receives"
    COMPLAINTS |o--o{ NOTIFICATIONS : "about"
    USERS ||--o{ IDEMPOTENCY_KEYS : "sent"
```

17 tables, plus the 2 Spring Session JDBC tables (D13).

**Constraints enforced in the database, not only in Java:**
- `unique(sla_rules.category_id, version)`
- `unique(escalations.complaint_id, level)`: the last guard against double escalation
- `unique(staff_assignments.user_id, ward_id, department_id)`
- `unique(feedback.complaint_id)`
- `CHECK rating BETWEEN 1 AND 5`
- `CHECK escalation_level BETWEEN 0 AND 3`
- `CHECK reopen_count BETWEEN 0 AND 2`
- `CHECK` on every enum column (role, status, priority, sla_status, kind)
- `CHECK paused_total_minutes >= 0`
- `CHECK close_time > open_time OR working = false`

**Indexes:**
- `complaints(status)`
- `complaints(ward_id, status)`
- `complaints(department_id, status)`
- `complaints(category_id)`
- `complaints(resolution_due_at)`
- `complaints(created_at)`
- `complaints(reporter_id)`
- `complaints(assigned_staff_id)`
- `complaints(assigned_officer_id)`
- `complaints(sla_status, status)` for the scheduler
- `complaint_history(complaint_id, created_at)`
- `notifications(user_id, is_read)`

**Append-only history:** no repository method updates or deletes `complaint_history`. The JPA entity is `@Immutable`, and no endpoint exists for it.

---

## 4. Complaint state machine

```mermaid
stateDiagram-v2
    [*] --> NEW : citizen files (SLA cycle starts)

    NEW --> ASSIGNED : ACCEPT_AND_ASSIGN (officer / head)
    NEW --> REJECTED : REJECT (reason)
    NEW --> MERGED : MARK_DUPLICATE (parent)

    ASSIGNED --> IN_PROGRESS : START_WORK (assigned staff / officer)
    ASSIGNED --> ASSIGNED : REASSIGN (reason)
    ASSIGNED --> MERGED : MARK_DUPLICATE (parent)

    IN_PROGRESS --> ASSIGNED : REASSIGN (reason)
    IN_PROGRESS --> ON_HOLD : PUT_ON_HOLD (reason, SLA pauses)
    ON_HOLD --> IN_PROGRESS : RESUME (SLA resumes, due dates move)
    IN_PROGRESS --> IN_PROGRESS : REQUEST_RESOLUTION (staff, no state change, D2)
    IN_PROGRESS --> RESOLVED : RESOLVE (note, after photo recommended)

    RESOLVED --> CLOSED : CONFIRM (owner)
    RESOLVED --> CLOSED : AUTO_CLOSE (system, 7 days)
    RESOLVED --> REOPENED : REOPEN (owner, reason, max 2, new SLA cycle)
    REOPENED --> ASSIGNED : ACCEPT_AND_ASSIGN

    REJECTED --> NEW : APPEAL (owner, once, to department head, new SLA cycle)
    MERGED --> CLOSED : PARENT_CLOSED (system, D8)

    CLOSED --> [*]
```

**Implementation shape** (pure Java, no Spring, fully unit-tested):

```
enum ComplaintStatus  { NEW, ASSIGNED, IN_PROGRESS, ON_HOLD, RESOLVED, CLOSED, REOPENED, REJECTED, MERGED }
enum ComplaintAction  { ACCEPT_AND_ASSIGN, REJECT, MARK_DUPLICATE, START_WORK, REASSIGN, PUT_ON_HOLD,
                        RESUME, REQUEST_RESOLUTION, RESOLVE, CONFIRM, REOPEN, APPEAL,
                        AUTO_CLOSE, PARENT_CLOSED }          // last two: system only
record   Transition(ComplaintStatus from, ComplaintAction action, ComplaintStatus to, Set<Actor> who)
class    ComplaintStateMachine   // static transition table + guard per action
         Optional<ComplaintStatus> next(status, action)
         void check(TransitionRequest req, ComplaintSnapshot c, ActorContext a)   // throws InvalidTransition / GuardFailed
         Set<ComplaintAction> allowedActions(ComplaintSnapshot c, ActorContext a) // feeds /allowed-actions
```

**Guards:** reason required (REJECT, REASSIGN, PUT_ON_HOLD, REOPEN, APPEAL), resolution note required (RESOLVE), assignee in the same ward and department, parent of the same category and still open (MARK_DUPLICATE), `reopen_count < 2`, `!appealed`, and the actor must be the owner, the assignee or in scope.

**One transition = one transaction:**
1. Load the complaint, **locking its row** (`SELECT ... FOR UPDATE`), and check its `version`. (Phase 4: without the lock, two people acting at once deadlocked, because inserting the history row takes a shared lock on the complaint through its foreign key. With it, the second waits and then gets 409.)
2. Check the access policy.
3. Run the state machine guard.
4. Apply the change and update the SLA fields.
5. Insert a history row.
6. (On CLOSED) close the MERGED children.
7. Register notifications to send **after commit**.

---

## 5. SLA clock (Phase 5 detail, agreed now because the schema depends on it)

- `BusinessCalendar` holds the office hours per weekday and the holiday dates, loaded from the database and cached. It's refreshed when an admin edits them.
- `BusinessTimeCalculator` (pure):
  - `addWorkingDuration(Instant start, Duration d, BusinessCalendar cal)`
  - `workingDurationBetween(Instant a, Instant b, BusinessCalendar cal)`
  - A 24/7 rule passes `BusinessCalendar.ALWAYS_OPEN`.
- **On filing, reopen or appeal:**
  - `sla_cycle_started_at = now`
  - `first_response_due_at = add(now, rule.firstResponse)`
  - `resolution_due_at = add(now, rule.resolution)`
- **On PUT_ON_HOLD:** `paused_at = now`.
- **On RESUME:**
  - `pausedWorking = workingDurationBetween(paused_at, now)`
  - `paused_total_minutes += pausedWorking`
  - `resolution_due_at = add(resolution_due_at, pausedWorking)`
  - `paused_at = null`
- **Percent used** = `workingDurationBetween(cycleStart, now) − paused` ÷ the budget of the active deadline (D5). Below 75% is `ON_TRACK`, 75% or more is `AT_RISK`, and past the due time is `BREACHED`.
- **Phase 5 decisions:**
  - The status shown on pages and in the API is read live (`ComplaintSlaReader`), so "at risk" appears the moment the 75% mark passes. The stored `sla_status` is updated on every transition; the Phase 6 scheduler keeps it current in between (escalation and filters need it).
  - While on hold the clock stands still: the status compares time used with the budget, not "now" with the due time. Outside a hold, passing the stored due time always counts as overdue, even if a holiday was added after the deadline was set (the citizen was told that time).
  - A change to office hours or holidays applies to deadlines set from then on; deadlines already set are not recalculated. The calendar is cached in memory and refreshed after each admin change commits (and every 10 minutes, for a second instance).
  - On RESUME the resolution deadline is moved by the working time spent on hold, counted on from the old deadline, so it lands inside office hours.
- **Phase 6 decisions (escalation and auto-close):**
  - One job (`SlaScheduler`) every 5 minutes checks each complaint with a running deadline in its own transaction (`EscalationService.check`). It escalates when needed, otherwise it only refreshes the stored `sla_status`; that refresh doesn't raise `version`, so open pages don't get 409 just because the clock moved.
  - Never twice: a conditional update `set escalation_level = :target, version = version + 1 where id = ? and version = :read and escalation_level < :target`. If it changes 0 rows, another run or a person got there first, and this run does nothing; the next run looks again. `unique(complaint_id, level)` is the last guard. Tested with 4 runs at once on the same complaints.
  - If a complaint skips a level (the job was down when it passed 75%), every level in between is recorded, so the escalations table always reads 1, 2, 3.
  - The level never goes down, also after a reopen or appeal: each level happens at most once per complaint (as the unique key implies). The badge shows "Escalated" from level 2.
  - Who: level 1 the responsible officer, level 2 the department head (null if there is none), level 3 nobody in particular: it is for the auditor's critical list (Phase 9). Notifications are sent in Phase 7, from these rows.
  - Auto-close runs hourly: RESOLVED with `resolved_at` more than 7 days ago becomes CLOSED (AUTO_CLOSE, actor SYSTEM). It locks the row and checks again, so a citizen confirming or reopening at the same moment wins or loses cleanly. Complaints merged into it close too (D8).
  - `SCHEDULER_ENABLED=false` turns the jobs off (tests do, and call them directly).
- **Phase 7 decisions (notifications):**
  - In-app notifications are saved in the same transaction as the change (`Notifier`), so a change that rolls back leaves none behind. Emails are sent after commit (`AfterCommit`) on another thread (`@Async`); a failed email is logged with the ticket number only and never undoes anything.
  - `ComplaintNotifications` decides who hears what. The citizen side of a complaint is its reporter and followers, plus those of complaints merged into it. Citizens' messages never name staff. The person who acted is never notified of their own action. Internal notes notify nobody.
  - Escalation: level 1 officer and field staff, level 2 department head and citizens, level 3 every active admin.
  - The reminder before auto-close goes out once per resolution, 1 day before (`app.auto-close.reminder-before-days`); the row is locked so overlapping runs send it once.
  - A notification links to the complaint page for its reporter and staff, and to the public tracking page for anyone else (followers, Phase 8).
  - Email is off unless `MAIL_ENABLED=true`; with it off, the mail health check is off too, so `/actuator/health` stays UP.
  - No per-user email opt-out yet: the `users` table has no column for it (to confirm with Bishal).
- **Phase 8 decisions (duplicates and followers):**
  - Similar complaints: SQL narrows to open complaints (NEW to REOPENED, not RESOLVED) of the same category and ward filed in the last 48 hours; `Keywords` (plain Java) keeps those whose titles share a word, best match first, at most 5. Words: 3+ letters, minus common filler, simple English plurals made singular; Nepali works too. An empty title shows all of them. Results carry no personal data.
  - Follow: citizens only, on any complaint that isn't closed, rejected or merged (a resolved one can still be reopened), and not their own. It locks the complaint row, so following twice (or six people at once) gives one row each and a correct count. A merged complaint answers 409 naming the one to follow instead.
  - Followers see the complaint through the public tracking page (their notifications link there) and in a "Complaints you follow" list on My complaints (`GET /api/v1/complaints/following`, added for this). They can't open the staff/reporter page. No unfollow in v1.
  - Priority boost (the optional item, included): at 5 or more people (reporter, followers, and the reporters and followers of merged complaints) the priority goes up one level once, with a `PRIORITY_BOOST` history entry and a notice to the officer and field staff. Both follow and merge apply it with the main complaint locked. Deadlines don't change (D9).
  - `POST /complaints/{id}/merge` is a shortcut that runs the `MARK_DUPLICATE` transition: same checks, history, notifications and 409 for a stale version.
- **Phase 9 decisions (search, dashboards and reports):**
  - The case list is one `Specification` per filter, joined with AND, plus a visibility rule that matches `ComplaintAccessPolicy.canView` (officers: an active OFFICER assignment for the ward and department; heads: an active HEAD assignment for the department; field staff: assigned to them; admin and auditor: all). Citizens get 403 and use My complaints.
  - `slaStatus=BREACHED` also matches open cases whose running deadline (first response until someone responded, then the fix) is already past, and ON_TRACK / AT_RISK leave those out (D12). Rows show the live reading.
  - Keyword: exact ticket number, or the text anywhere in the title or description, case ignored; `%` and `_` are literal. Sort by priority uses a CASE (the enum is stored as text). Page size at most 100.
  - "Escalated only" means level 2 or higher, the same as the Escalated badge.
  - Feedback: reporter only (403 for others who can see it, 404 for those who can't), CLOSED only, once (409; the unique key on `complaint_id` is the last guard). Low rating = 2 or less, sent in-app (and by email if on) to the department head.
  - Dashboard and report periods use Nepal dates: the last 30 days by default, "this month" for the received/resolved figures and top categories, 6 months for the trend line. "Fixed on time" = MET ÷ (MET + MISSED) over complaints resolved in the period; overall figures add the groups up rather than averaging their percentages. Time to fix is calendar time from filing to resolved (`avg((resolvedAt - createdAt) by minute)` in HQL). Ratings count by when they were given.
  - The critical list is open cases (not on hold) whose running deadline has passed, most overdue first, 10 at most.
  - Reports: department heads for their own departments (403 for another one), admins and the auditor for everything. Period at most a year. The monthly PDF defaults to last month; it compares wards when it covers one department, otherwise departments. Helvetica can't print Devanagari, so such characters show as "?" in the PDF.
  - CSV: the list's filters and visibility, at most 10,000 rows, UTF-8 with a BOM for Excel, every cell quoted, and a leading apostrophe on cells starting with = + - @ tab or carriage return. No reporter contact details.
  - Chart.js 4.4.7 from jsDelivr with an integrity hash, loaded only on dashboards that have charts. Colours: one blue for single series, blue and orange for the trend line (a colour-blind-safe pair).

---

## 6. Package and folder plan

```
GunasoTrack/
├── pom.xml, mvnw, mvnw.cmd, .mvn/
├── Dockerfile, .dockerignore
├── README.md
├── docs/                          design notes, diagrams, screenshots
└── src/
    ├── main/java/com/gunasotrack/
    │   ├── GunasoTrackApplication.java
    │   ├── config/                SecurityConfig, MethodSecurityConfig, OpenApiConfig, AsyncConfig,
    │   │                          SchedulingConfig, TimeConfig (Clock, ZoneId), WebConfig, DemoDataSeeder
    │   ├── common/
    │   │   ├── error/             BusinessException, NotFoundException, ForbiddenException, ConflictException,
    │   │   │                      ApiExceptionHandler (ProblemDetail, /api/**), PageExceptionHandler (HTML)
    │   │   ├── web/               PageResponse<T> (page metadata DTO), CurrentUser resolver
    │   │   └── tx/                AfterCommit
    │   ├── security/              AppUserDetails, AppUserDetailsService, LoginAttemptService,
    │   │                          RateLimitFilter, ComplaintAccess (@PreAuthorize bean)
    │   ├── user/                  User, Role, UserRepository, UserService, RegistrationController(page),
    │   │                          MeApiController, dto/
    │   ├── organisation/          Ward, Department, StaffAssignment (+ repositories, services,
    │   │                          admin API controllers, dto/)
    │   ├── sla/                   Category, SlaRule, OfficeHours, Holiday, BusinessCalendar,
    │   │                          BusinessTimeCalculator, SlaCalculator, SlaStatus, admin API, dto/
    │   ├── complaint/
    │   │   ├── domain/            Complaint, ComplaintStatus, ComplaintAction, Priority
    │   │   ├── workflow/          ComplaintStateMachine, Transition, guards, TransitionService
    │   │   ├── access/            ComplaintAccessPolicy
    │   │   ├── routing/           RoutingService
    │   │   ├── ticket/            TicketSequence, TicketNumberService
    │   │   ├── search/            ComplaintSpecifications, ComplaintFilter
    │   │   ├── history/           ComplaintHistory (@Immutable), HistoryService
    │   │   ├── comment/           ComplaintComment, CommentService
    │   │   ├── attachment/        Attachment, FileStorage, DiskFileStorage, ImageTypeDetector
    │   │   ├── duplicate/         SimilarComplaintFinder, ComplaintFollower, MergeService
    │   │   ├── api/               ComplaintApiController, PublicTrackingApiController, dto/
    │   │   └── ComplaintService, ComplaintQueryService, ComplaintRepository
    │   ├── escalation/            Escalation, EscalationScheduler, EscalationService, AutoCloseService
    │   ├── notification/          Notification, NotificationService, NotificationEvent,
    │   │                          AfterCommitNotificationListener, MailNotifier, api/
    │   ├── feedback/              Feedback, FeedbackService
    │   ├── report/                DashboardService, ReportService (aggregation queries),
    │   │                          MonthlyPdfReport (PDFBox), CsvExporter, api/
    │   └── web/                   page controllers only (HomeController, TrackPageController,
    │                              CitizenPageController, StaffPageController, AdminPageController,
    │                              ErrorPageController); pages fetch data from /api/v1
    ├── main/resources/
    │   ├── application.properties, application-mariadb.properties, application-postgres.properties
    │   ├── db/migration/              V1__schema.sql …   (MySQL/MariaDB)
    │   ├── db/migration-postgresql/   V1__schema.sql …   (PostgreSQL, same tables)
    │   ├── templates/  fragments/ public/ auth/ citizen/ staff/ admin/ error/ mail/
    │   └── static/     css/app.css, js/api.js (fetch + CSRF + ProblemDetail), js/pages/*.js
    └── test/java/com/gunasotrack/
        ├── unit/          state machine, BusinessTimeCalculator, access policy, routing, SLA status, …
        └── integration/   Testcontainers MySQL: filing, concurrency 409, double escalation,
                           50 parallel tickets, ward isolation, public privacy, after-commit, Flyway
```

**Rules that hold across features:**
- Controllers never return entities.
- Services own transactions and access checks.
- `open-in-view=false`, so services load everything a DTO needs.

---

## 7. API

All endpoints are under `/api/v1`, JSON, session cookie and `X-CSRF-TOKEN` on writes. Errors are always `ProblemDetail` [§13.2]. **Scope** means the D1 rule: out of scope → 404.

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | `/me` | signed in | role, wards, departments |
| POST | `/complaints` | CITIZEN | multipart: `complaint` (JSON) + `photos[]` (≤5, ≤5 MB, image types). Optional `Idempotency-Key`. → 201 + `Location` |
| GET | `/complaints/mine` | CITIZEN | paged |
| GET | `/complaints/similar` | CITIZEN | `categoryId, wardId, q`. Open, same category and ward, last 48 h, shared keywords |
| POST | `/complaints/{id}/follow` | CITIZEN | idempotent (PK on followers) |
| POST | `/complaints/{id}/feedback` | CITIZEN (owner) | CLOSED only, once (409 if repeated) |
| GET | `/complaints` | staff, ADMIN, AUDITOR | Specifications filters [§12.1] + `page, size, sort`. Results limited to the caller's scope |
| GET | `/complaints/{id}` | in scope | staff DTO or citizen DTO depending on role |
| GET | `/complaints/{id}/history` | in scope | citizens see the cleaned-up timeline (no internal notes or staff names) |
| POST | `/complaints/{id}/transitions` | in scope | `{action, note, assigneeId?, parentTicketNo?, version}`. 409 for a bad transition or stale `version`. (Phase 4: the main complaint is given by ticket number, which staff know, not by database id.) |
| GET | `/complaints/{id}/allowed-actions` | in scope | drives the buttons on the page |
| GET / POST | `/complaints/{id}/comments` | in scope | `internal=true` is staff only, never shown to citizens or the public |
| POST | `/complaints/{id}/attachments` | in scope | `kind=EVIDENCE/BEFORE/AFTER` |
| GET | `/attachments/{id}` | in scope; public only for AFTER photos of a resolved ticket | streamed, `nosniff` |
| POST | `/complaints/{id}/merge` | WARD_OFFICER, DEPARTMENT_HEAD | shortcut for the `MARK_DUPLICATE` transition |
| GET | `/notifications?unreadOnly=` | signed in | paged |
| POST | `/notifications/{id}/read`, `/notifications/read-all` | owner | idempotent |
| GET | `/public/track/{ticketNo}` | everyone (rate limited) | public DTO: no personal data |
| GET | `/public/categories`, `/public/wards`, `/public/stats/wards` | everyone | |
| GET | `/dashboard/summary` | signed in | role-specific numbers |
| GET | `/reports/sla-compliance`, `/reports/resolution-time`, `/reports/categories` | DEPARTMENT_HEAD (own department), ADMIN, AUDITOR | `from, to, groupBy`. Aggregation queries only |
| GET | `/reports/monthly.pdf`, `/reports/complaints.csv` | same | CSV uses the same filters as the list. Formula-injection safe (as in DriveWise) |
| CRUD | `/admin/wards`, `/departments`, `/categories`, `/holidays`, `/users`, `/staff-assignments` | ADMIN | "delete" deactivates rows that complaints refer to |
| POST / GET | `/admin/sla-rules` | ADMIN (GET: AUDITOR too) | POST creates a **new version**. No PUT or DELETE exists |
| GET / PUT | `/admin/office-hours` | ADMIN | |

**Status codes used:**
- 200 / 201 / 204
- 400 (validation, with an `errors` field list)
- 401, 403, 404
- 409 (transition, version, duplicate feedback)
- 413 (file too large)
- 415 (not an image)
- 429 (rate limit)
- 500 (generic message only)

**Pages** [§13.3]: Thymeleaf renders the layout. Page JavaScript (`js/api.js`) calls the API above. Swagger UI is at `/swagger-ui.html`, for ADMIN only (and open to everyone in a `dev` profile).

---

## 8. Libraries and versions (all checked against Spring Boot 4.2.0 / Java 25)

| Library | Version | Source / check |
|---|---|---|
| Spring Boot (parent / BOM) | **4.2.0** | same as DriveWise and CampusEvents |
| Spring Security | 7.2.0 | Boot BOM |
| Hibernate ORM | 7.4.15.Final | Boot BOM |
| Spring Session JDBC | 4.2.0 | Boot BOM (`spring-boot-starter-session-jdbc`) |
| Flyway (+ `flyway-mysql`, `flyway-database-postgresql`) | 12.11.0 | Boot BOM |
| MySQL Connector/J | 26.10.0 | Boot BOM |
| PostgreSQL JDBC | 42.7.14 | Boot BOM |
| thymeleaf-extras-springsecurity6 | 3.1.7.RELEASE | Boot BOM. Already works with Boot 4.2 in DriveWise |
| JUnit Jupiter | 6.1.3 | Boot BOM (Boot 4 ships JUnit 6). Mockito via `spring-boot-starter-test` |
| Apache PDFBox | 3.0.8 | same version as DriveWise |
| **springdoc-openapi-starter-webmvc-ui** | **3.3.0** | pre-approved. Maven Central: built on `spring-boot-starter-parent` **4.2.0** |
| **Testcontainers** (`testcontainers-mysql`, `testcontainers-junit-jupiter`), test scope | **2.0.5** | pre-approved. Managed by the Boot 4.2 BOM. Note: Testcontainers 2 renamed its modules; the old `org.testcontainers:mysql` stops at 1.21.x |
| spring-boot-starter-actuator | Boot BOM | pre-approved. Exposes `health` and `info` only |
| Bootstrap 5.3.3, Bootstrap Icons 1.11.3, Chart.js 4 | CDN | same as previous projects |

**No other libraries.** Also no Lombok, MapStruct or JWT. JSON details use Jackson, which comes with Spring Boot.

---

## 9. Blocker and open questions

**Blocker: Docker is not installed on this computer.** Testcontainers needs a running Docker engine, and I won't install anything [§0.6]. Options:
- **A.** You install Docker Desktop yourself. Then `./mvnw verify` runs every test locally.
- **B.** Integration tests are marked `@Testcontainers(disabledWithoutDocker = true)`, so local builds still pass but **skip** them. A GitHub Actions workflow (`.github/workflows/ci.yml`, which has Docker) runs the full `./mvnw verify` on every push. That adds CI configuration (YAML), not a new language or framework, but it's new tooling, so it needs your approval.
- **Recommended: A + B.** Without Docker, "`./mvnw verify` must pass" would otherwise mean "integration tests silently skipped".

**Questions:**
1. "The user name should be Bishal Lamichhane": I take this to mean **Git commits in this repo use the author name "Bishal Lamichhane"** (repo-local config, your existing email), and the README and footer name you as the author. Correct?
2. Decisions D1–D19 above: approve as written, or tell me which to change.
3. GitHub repository: create **`bixal127/GunasoTrack`** at the start of Phase 1? (`gh` isn't installed, so you'd create the empty repo on github.com and I push to it.)
