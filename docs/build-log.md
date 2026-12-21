# GunasoTrack: build log

What each development phase added, in the order it was built. The [README](../README.md) describes the finished
project; the [Phase 0 design](phase-0-design.md) has the requirements, diagrams and design decisions.

## Phase 1: setup and foundation

- Maven project, `mariadb` (default), `mysql` and `postgres` profiles, every setting from environment variables
- Flyway V1 schema: all 18 tables of the design plus Spring Session's 2, with foreign keys, unique and CHECK
  constraints and indexes, in a MySQL/MariaDB copy and a PostgreSQL copy
- Entities for users, wards, departments, staff assignments, categories, versioned SLA rules, office hours, holidays
- Security: form login with BCrypt, CSRF on, role rules per URL, `@EnableMethodSecurity`, 15-minute lock after
  5 wrong passwords, sign-ins stored in the database (they survive restarts)
- Errors: RFC 7807 `ProblemDetail` JSON for every `/api/**` error (401, 403, 404, 400 with field errors, 500), custom
  403/404/500 pages for everything else
- Citizen registration, sign-in page (with demo accounts in demo mode), dashboard reading `GET /api/v1/me`
- Demo data: 9 wards, 6 departments, 6 categories with SLA rules, example holidays, one account per role
- `/actuator/health` and `/actuator/info` (nothing else exposed), multi-stage Dockerfile, GitHub Actions CI

## Phase 2: setup data and administration

Administration at `/admin` (administrators; auditors may read the same data through the API):

- **Users:** search and filter, create staff accounts (citizens register themselves), edit name, phone, role and
  status. Changing a role switches off the old ward/department assignments, and a role change or deactivation
  signs the person out on every device at once. Administrators can't deactivate themselves or change their own role.
- **Assignments:** which wards and departments a field staff member, ward officer or department head covers. One
  officer per ward and department, one head per department; a head covers every ward.
- **Wards and departments:** add, rename, deactivate (never deleted, because complaints refer to them).
- **Categories and SLA rules:** each category has a department, a default priority and deadlines in hours.
  Deadlines are versioned: a change adds a new version and earlier versions are never edited.
- **Office hours and holidays:** the working week (Sunday to Friday 10:00 to 17:00 by default) and holidays, which
  office-hours deadlines skip.
- REST API under `/api/v1/admin/...` with validation (400 with field errors), 404 for missing records, 409 for
  duplicates and clashing edits.

## Phase 3: complaint filing and routing

- **Filing** (`/complaints/new`, `POST /api/v1/complaints`): category, ward, title, location, description and up to
  5 photos. An `Idempotency-Key` header makes a double submit return the first complaint instead of filing two.
- **Ticket numbers** like `GRV-2026-000123`: one counter per year, locked row by row inside the filing transaction,
  so numbers are never repeated (tested with 50 complaints filed at once).
- **Routing:** the category gives the department; the ward's officer for that department gets the complaint, or
  the department head if there is none.
- **SLA snapshot:** each complaint keeps the SLA rule version in force when it was filed, with both deadlines.
  They count office hours, or every hour for a 24/7 rule (see Phase 5).
- **Secure photos:** the type is checked from the file's first bytes (JPEG, PNG, WebP only), at most 5 MB each,
  stored under random names outside the web folder (`STORAGE_DIR`), and served only after a permission check,
  with `X-Content-Type-Options: nosniff`.
- **Who sees what:** citizens see their own complaints, officers their wards, heads their department, field staff
  what is assigned to them, admins and auditors everything. Anything else is "not found" (404).
- **My complaints** (`/complaints/mine`) and a complaint page with photos, deadlines and history.
- **Public tracking** (`/track`, `GET /api/v1/public/track/{ticketNo}`): status, category, ward, department,
  deadline and progress, with no names, contact details, title, description or location.
- **Rate limits** per IP address: 30 tracking requests and 10 sign-in attempts per minute (429 after that).

## Phase 4: state machine and history

- **Complaint lifecycle** as one table in `ComplaintStateMachine` (plain Java): New → Assigned → In progress →
  On hold → Resolved → Closed, plus Reject, Appeal, Reopen and Merge. Unit tests check every arrow of the design
  diagram and that every other move is refused.
- **Who may do what** comes from the complaint itself: the citizen who filed it, the field staff assigned to it,
  the ward's officer, the department head. Admins and the auditor can look but not act.
  Answers: 404 if you may not see it, 403 if you may see it but not do that, 409 if the status doesn't allow it.
- **Rules:** reasons are required to reject, reassign, hold, reopen and appeal; resolving needs a note of what was
  done; field staff can't resolve but can ask their officer to; at most 2 reopens (the second goes to the
  department head); one appeal; a duplicate must be in the same category and its main complaint still open,
  and it closes when the main one closes.
- **Deadlines:** time on hold moves the resolution deadline; a reopen or appeal starts a new SLA cycle; resolving
  records whether the deadline was met.
- **`POST /api/v1/complaints/{id}/transitions`** with the complaint's `version`: if someone changed it in the
  meantime you get 409 instead of overwriting their change. The row is locked during the change, so people acting
  at the same moment are handled one after the other (tested with 6 at once).
- **`GET .../allowed-actions`** drives the buttons on the complaint page.
- **History** that can only be added to, with who did what. Citizens see "Municipality staff" instead of names.
- **Comments and internal notes:** internal notes are for staff only and never reach citizens or the public page.

## Phase 5: SLA engine

- **`BusinessTimeCalculator`** (plain Java): adds working time to a moment and measures working time between two
  moments, counting only office hours and skipping days off and holidays, in Nepal time. 25 unit tests cover
  weekends, holidays, before and after hours, midnight, month and year ends, 24/7 rules, and 2,000 random
  add-then-measure round trips.
- **Deadlines** are set in office time (or around the clock for a 24/7 rule) when a complaint is filed, reopened
  or appealed. Time on hold is counted in office time too, and moves the fix deadline by that much.
- **SLA status** read live: on track below 75% of the time used, at risk from 75%, overdue when the time is up or
  the due time has passed; met or missed once resolved. The clock stands still while a complaint is on hold.
- **Countdown** on the complaint page: which deadline is running, a progress bar, and the office time left (or
  how late it is), refreshed every minute.
- **Office calendar** kept in memory and refreshed as soon as an admin changes office hours or holidays.

## Phase 6: escalation and auto-close

- **Background job every 5 minutes** checks every complaint with a running deadline:
  - **level 1, at risk** (75% of the time used): recorded for the responsible officer;
  - **level 2, overdue**: escalated to the department head, with an "Escalated" badge on the complaint;
  - **level 3, critical** (the fix overdue by twice the fix time): for the auditor's list.
  Each escalation adds an `escalations` row and a history entry. Between escalations it keeps the stored SLA
  status current.
- **Never escalated twice**, even when two runs overlap or an officer acts at the same moment: a conditional
  update (only from a lower level and the version that was read) plus a unique key per complaint and level.
  Tested with four runs at once.
- **Auto-close**: a resolved complaint the citizen hasn't confirmed or reopened within 7 days is closed by the
  system every hour, together with any complaints merged into it.
- Notifications for these events come in Phase 7.

## Phase 7: notifications

- **In-app notifications** with a bell in the navbar (unread count) and a notifications page: unread only,
  mark one or all as read, open the complaint.
- **Who hears what:** the citizen gets a receipt with the ticket number, and hears when the complaint is
  assigned, started, put on hold (with the reason), resumed, fixed (asked to confirm or reopen), closed,
  rejected (with the reason), merged, escalated, about to auto-close, and when staff reply. Staff hear about new
  complaints, assignments, "fixed" reports, reopens, appeals, escalations and citizens' comments. Citizens never
  see staff names, nobody is told about their own action, and internal notes notify nobody.
- **Merged complaints:** their reporters hear about the main complaint from then on.
- **Email** (off unless `MAIL_ENABLED=true`): an HTML email from a Thymeleaf template, sent on another thread
  only after the change has been saved. A change that fails sends nothing; a mail server that is down never
  undoes a change.
- **API:** `GET /api/v1/notifications?unreadOnly=`, `GET /api/v1/notifications/unread-count`,
  `POST /api/v1/notifications/{id}/read`, `POST /api/v1/notifications/read-all`. Other people's notifications
  give 404.

## Phase 8: duplicates and followers

- **"Already reported?"** while filing: once a category and ward are chosen, the form lists open complaints there
  from the last 48 hours whose titles share keywords with the one being typed (best match first), with how many
  people reported each. No personal data is shown.
- **"This is my problem too"** (follow): the citizen gets that complaint's updates instead of filing it again.
  Following twice is the same as once. Followed complaints are listed on My complaints and open on the public
  tracking page.
- **Priority boost:** when 5 or more people report the same problem (reporter, followers, and merged
  complaints' reporters), its priority goes up one level, once, with a history entry and a notice to the staff.
  Tested with six people following at the same moment.
- **Merge shortcut** `POST /api/v1/complaints/{id}/merge` for officers, with the same rules as "Mark as duplicate".
- **API:** `GET /api/v1/complaints/similar?categoryId=&wardId=&q=`, `POST /api/v1/complaints/{id}/follow`,
  `GET /api/v1/complaints/following`.

## Phase 9: search, dashboards and reports

- **Case list for staff** (`/staff/complaints`): filter by status, category, ward, department, priority, deadline
  status, "assigned to me", "escalated only", date filed and a search on the ticket number, title or description;
  sort by newest, oldest, due soonest or priority; 20 per page. Built with JPA Specifications, so filtering, paging
  and counting happen in SQL. Everyone sees only what they may open: field staff their assignments, ward officers
  their wards, department heads their departments, admins and the auditor everything. "Overdue" also catches
  cases whose deadline has passed since the scheduler last ran.
- **Citizen rating:** once a complaint is closed, its reporter rates the service 1 to 5 with an optional comment,
  once. A rating of 2 or less goes to the department head.
- **Dashboards** for every role, from SQL counts and GROUP BY queries only:
  - citizen: open, waiting for them, closed, following;
  - field staff: their open, at-risk and overdue cases, due soonest first;
  - ward officer: open, unassigned, at risk, overdue, and the unassigned queue;
  - department head: open, overdue, escalated, share fixed on time, the escalated queue, open cases per field
    staff member and on-time share per ward;
  - admin and auditor: received vs resolved over 6 months (line), share fixed on time per department, average
    time to fix per ward, top categories this month, average rating per department and ward (bars), and the most
    overdue open cases.

  Charts use Chart.js 4, each with a "Show as a table" view. Every figure with a link opens the filtered case list.
- **Reports** (`/staff/reports`; department heads for their department, admins and the auditor): on-time share
  and time to fix by department or ward, and top categories, for any period up to a year; a **monthly PDF**
  (Apache PDFBox) with totals, deadlines met, time to fix, top categories and ratings, for all wards or one; and
  the case list as **CSV** with the same filters (cells that could run as Excel formulas are made plain text; no
  reporter contact details).
- **API:** `GET /api/v1/complaints?status=&wardId=&departmentId=&categoryId=&priority=&slaStatus=&assignedToMe=&escalated=&from=&to=&q=&page=&size=&sort=`,
  `POST /api/v1/complaints/{id}/feedback`, `GET /api/v1/dashboard/summary`,
  `GET /api/v1/reports/{sla-compliance,resolution-time,categories}?from=&to=&groupBy=`,
  `GET /api/v1/reports/monthly.pdf?month=&wardId=`, `GET /api/v1/reports/complaints.csv` (same filters as the list).

## Phase 10: hardening and tests

- **API docs:** Swagger UI at `/swagger-ui.html` and the OpenAPI document at `/v3/api-docs` (springdoc 3.3.0).
  Every `/api/v1` operation has a tag and a summary; the pages are left out. Administrators only, unless
  `API_DOCS_PUBLIC=true`. The API uses the session from `/login`, plus the CSRF token in `X-CSRF-TOKEN` on writes.
- **Clearer bad-input errors:** a filter value that can't be read (`?status=FOO`, `?from=yesterday`) gets a 400 that
  names the field without Java details; a start date after the end date and a search over 100 characters are
  refused instead of quietly giving an empty list, in the case list and the CSV alike.
- **Index review:** the list, report and scheduler queries are covered by V1's indexes on MySQL, which also
  indexes every foreign key by itself. PostgreSQL doesn't, so V3 adds the two it needs (`complaints.parent_id`,
  `complaint_followers.user_id`).
- **Tests:** 283, all passing, including every integration test the brief asks for (two officers at once: one
  409; escalation run twice: one row per level; 50 parallel filings: unique ticket numbers; another ward's
  complaint: 404; public tracking without personal data; no notification after a rollback; migrations on an
  empty database).

