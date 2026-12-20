-- GunasoTrack schema, version 1 (MySQL 8.0.16+ / MariaDB 10.4+).
-- The PostgreSQL copy lives in db/migration-postgresql and must stay in step with this file.
-- Times are DATETIME(6) holding UTC (hibernate.jdbc.time_zone=UTC).
-- Rules are enforced here as well as in Java: foreign keys, NOT NULL, UNIQUE and CHECK constraints.

-- ---------------------------------------------------------------- people and organisation

CREATE TABLE users (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    full_name     VARCHAR(120) NOT NULL,
    email         VARCHAR(190) NOT NULL,          -- stored in lower case
    phone         VARCHAR(20),
    password_hash VARCHAR(100) NOT NULL,          -- BCrypt
    role          VARCHAR(20)  NOT NULL,
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    failed_logins INT          NOT NULL DEFAULT 0,
    locked_until  DATETIME(6),
    created_at    DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT ck_users_role CHECK (role IN ('CITIZEN', 'FIELD_STAFF', 'WARD_OFFICER', 'DEPARTMENT_HEAD', 'ADMIN', 'AUDITOR')),
    CONSTRAINT ck_users_failed_logins CHECK (failed_logins >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE wards (
    id      BIGINT       NOT NULL AUTO_INCREMENT,
    ward_no INT          NOT NULL,
    name    VARCHAR(100) NOT NULL,
    active  BOOLEAN      NOT NULL DEFAULT TRUE,
    PRIMARY KEY (id),
    CONSTRAINT uk_wards_ward_no UNIQUE (ward_no),
    CONSTRAINT ck_wards_ward_no CHECK (ward_no > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE departments (
    id     BIGINT       NOT NULL AUTO_INCREMENT,
    name   VARCHAR(100) NOT NULL,
    active BOOLEAN      NOT NULL DEFAULT TRUE,
    PRIMARY KEY (id),
    CONSTRAINT uk_departments_name UNIQUE (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- Which wards and departments a staff member covers. A department head covers every ward (ward_id is NULL).
CREATE TABLE staff_assignments (
    id                 BIGINT      NOT NULL AUTO_INCREMENT,
    user_id            BIGINT      NOT NULL,
    ward_id            BIGINT,
    department_id      BIGINT      NOT NULL,
    role_in_assignment VARCHAR(20) NOT NULL,
    active             BOOLEAN     NOT NULL DEFAULT TRUE,
    PRIMARY KEY (id),
    CONSTRAINT uk_staff_assignments UNIQUE (user_id, ward_id, department_id),
    CONSTRAINT fk_staff_assignments_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_staff_assignments_ward FOREIGN KEY (ward_id) REFERENCES wards (id),
    CONSTRAINT fk_staff_assignments_department FOREIGN KEY (department_id) REFERENCES departments (id),
    CONSTRAINT ck_staff_assignments_role CHECK (role_in_assignment IN ('OFFICER', 'FIELD_STAFF', 'HEAD')),
    CONSTRAINT ck_staff_assignments_ward CHECK ((role_in_assignment = 'HEAD' AND ward_id IS NULL)
                                             OR (role_in_assignment <> 'HEAD' AND ward_id IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---------------------------------------------------------------- categories and SLA

CREATE TABLE categories (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    name             VARCHAR(100) NOT NULL,
    department_id    BIGINT       NOT NULL,
    default_priority VARCHAR(10)  NOT NULL,
    active           BOOLEAN      NOT NULL DEFAULT TRUE,
    PRIMARY KEY (id),
    CONSTRAINT uk_categories_name UNIQUE (name),
    CONSTRAINT fk_categories_department FOREIGN KEY (department_id) REFERENCES departments (id),
    CONSTRAINT ck_categories_priority CHECK (default_priority IN ('LOW', 'MEDIUM', 'HIGH'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- Never updated: a change to a category's SLA inserts the next version.
-- Durations are working minutes when use_business_hours is TRUE, otherwise calendar minutes.
CREATE TABLE sla_rules (
    id                     BIGINT      NOT NULL AUTO_INCREMENT,
    category_id            BIGINT      NOT NULL,
    version                INT         NOT NULL,
    priority               VARCHAR(10) NOT NULL,
    first_response_minutes INT         NOT NULL,
    resolution_minutes     INT         NOT NULL,
    use_business_hours     BOOLEAN     NOT NULL DEFAULT TRUE,
    effective_from         DATETIME(6) NOT NULL,
    created_by             BIGINT,                -- NULL when created by the system (seed data)
    created_at             DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_sla_rules_version UNIQUE (category_id, version),
    CONSTRAINT fk_sla_rules_category FOREIGN KEY (category_id) REFERENCES categories (id),
    CONSTRAINT fk_sla_rules_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT ck_sla_rules_version CHECK (version > 0),
    CONSTRAINT ck_sla_rules_priority CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH')),
    CONSTRAINT ck_sla_rules_minutes CHECK (first_response_minutes > 0 AND resolution_minutes >= first_response_minutes)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- One row per weekday, ISO numbering: 1 = Monday ... 7 = Sunday. Times are in app.time-zone.
CREATE TABLE office_hours (
    id          BIGINT  NOT NULL AUTO_INCREMENT,
    day_of_week INT     NOT NULL,
    open_time   TIME,
    close_time  TIME,
    working     BOOLEAN NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_office_hours_day UNIQUE (day_of_week),
    CONSTRAINT ck_office_hours_day CHECK (day_of_week BETWEEN 1 AND 7),
    CONSTRAINT ck_office_hours_times CHECK (working = FALSE
                                         OR (open_time IS NOT NULL AND close_time IS NOT NULL AND close_time > open_time))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE holidays (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    holiday_date DATE         NOT NULL,
    name         VARCHAR(100) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_holidays_date UNIQUE (holiday_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---------------------------------------------------------------- complaints

CREATE TABLE complaints (
    id                      BIGINT        NOT NULL AUTO_INCREMENT,
    ticket_no               VARCHAR(20)   NOT NULL,     -- GRV-2026-000123
    title                   VARCHAR(150)  NOT NULL,
    description             TEXT          NOT NULL,
    location_text           VARCHAR(255)  NOT NULL,
    ward_id                 BIGINT        NOT NULL,
    category_id             BIGINT        NOT NULL,
    department_id           BIGINT        NOT NULL,     -- copied from the category when filed
    priority                VARCHAR(10)   NOT NULL,
    status                  VARCHAR(20)   NOT NULL,
    reporter_id             BIGINT        NOT NULL,
    assigned_officer_id     BIGINT,
    assigned_staff_id       BIGINT,
    parent_id               BIGINT,                     -- set when MERGED into another complaint
    sla_rule_id             BIGINT        NOT NULL,     -- snapshot: the rule version in force when filed
    sla_cycle_started_at    DATETIME(6)   NOT NULL,
    first_response_due_at   DATETIME(6)   NOT NULL,
    resolution_due_at       DATETIME(6)   NOT NULL,
    first_responded_at      DATETIME(6),
    resolution_requested_at DATETIME(6),
    resolved_at             DATETIME(6),
    closed_at               DATETIME(6),
    paused_at               DATETIME(6),
    paused_total_minutes    INT           NOT NULL DEFAULT 0,
    sla_status              VARCHAR(10)   NOT NULL,
    escalation_level        INT           NOT NULL DEFAULT 0,
    reopen_count            INT           NOT NULL DEFAULT 0,
    appealed                BOOLEAN       NOT NULL DEFAULT FALSE,
    version                 BIGINT        NOT NULL DEFAULT 0,   -- optimistic locking (@Version)
    created_at              DATETIME(6)   NOT NULL,
    updated_at              DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_complaints_ticket_no UNIQUE (ticket_no),
    CONSTRAINT fk_complaints_ward FOREIGN KEY (ward_id) REFERENCES wards (id),
    CONSTRAINT fk_complaints_category FOREIGN KEY (category_id) REFERENCES categories (id),
    CONSTRAINT fk_complaints_department FOREIGN KEY (department_id) REFERENCES departments (id),
    CONSTRAINT fk_complaints_reporter FOREIGN KEY (reporter_id) REFERENCES users (id),
    CONSTRAINT fk_complaints_officer FOREIGN KEY (assigned_officer_id) REFERENCES users (id),
    CONSTRAINT fk_complaints_staff FOREIGN KEY (assigned_staff_id) REFERENCES users (id),
    CONSTRAINT fk_complaints_parent FOREIGN KEY (parent_id) REFERENCES complaints (id),
    CONSTRAINT fk_complaints_sla_rule FOREIGN KEY (sla_rule_id) REFERENCES sla_rules (id),
    CONSTRAINT ck_complaints_priority CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH')),
    CONSTRAINT ck_complaints_status CHECK (status IN ('NEW', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD', 'RESOLVED',
                                                      'CLOSED', 'REOPENED', 'REJECTED', 'MERGED')),
    CONSTRAINT ck_complaints_sla_status CHECK (sla_status IN ('ON_TRACK', 'AT_RISK', 'BREACHED', 'MET', 'MISSED')),
    CONSTRAINT ck_complaints_escalation CHECK (escalation_level BETWEEN 0 AND 3),
    CONSTRAINT ck_complaints_reopens CHECK (reopen_count BETWEEN 0 AND 2),
    CONSTRAINT ck_complaints_paused CHECK (paused_total_minutes >= 0),
    CONSTRAINT ck_complaints_merged CHECK ((status = 'MERGED') = (parent_id IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE INDEX ix_complaints_status ON complaints (status);
CREATE INDEX ix_complaints_ward_status ON complaints (ward_id, status);
CREATE INDEX ix_complaints_department_status ON complaints (department_id, status);
CREATE INDEX ix_complaints_category ON complaints (category_id);
CREATE INDEX ix_complaints_resolution_due ON complaints (resolution_due_at);
CREATE INDEX ix_complaints_created ON complaints (created_at);
CREATE INDEX ix_complaints_reporter ON complaints (reporter_id);
CREATE INDEX ix_complaints_staff ON complaints (assigned_staff_id);
CREATE INDEX ix_complaints_officer ON complaints (assigned_officer_id);
CREATE INDEX ix_complaints_sla_status ON complaints (sla_status, status);

-- Append-only audit trail: the application never updates or deletes these rows.
CREATE TABLE complaint_history (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    complaint_id BIGINT        NOT NULL,
    actor_id     BIGINT,                              -- NULL = the system (scheduler)
    action       VARCHAR(30)   NOT NULL,
    from_status  VARCHAR(20),                         -- NULL for the first row (filing)
    to_status    VARCHAR(20)   NOT NULL,
    note         VARCHAR(1000),
    details      TEXT,                                -- changed fields as JSON text
    created_at   DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_history_complaint FOREIGN KEY (complaint_id) REFERENCES complaints (id),
    CONSTRAINT fk_history_actor FOREIGN KEY (actor_id) REFERENCES users (id),
    CONSTRAINT ck_history_from CHECK (from_status IS NULL OR from_status IN ('NEW', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD',
                                      'RESOLVED', 'CLOSED', 'REOPENED', 'REJECTED', 'MERGED')),
    CONSTRAINT ck_history_to CHECK (to_status IN ('NEW', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD', 'RESOLVED',
                                                  'CLOSED', 'REOPENED', 'REJECTED', 'MERGED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE INDEX ix_history_complaint ON complaint_history (complaint_id, created_at);

CREATE TABLE complaint_comments (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    complaint_id BIGINT      NOT NULL,
    author_id    BIGINT      NOT NULL,
    body         TEXT        NOT NULL,
    internal     BOOLEAN     NOT NULL DEFAULT FALSE,  -- staff-only note, never shown to citizens or the public
    created_at   DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_comments_complaint FOREIGN KEY (complaint_id) REFERENCES complaints (id),
    CONSTRAINT fk_comments_author FOREIGN KEY (author_id) REFERENCES users (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE INDEX ix_comments_complaint ON complaint_comments (complaint_id, created_at);

CREATE TABLE attachments (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    complaint_id  BIGINT       NOT NULL,
    comment_id    BIGINT,
    history_id    BIGINT,                            -- before/after photo of a transition
    uploader_id   BIGINT       NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    stored_name   VARCHAR(100) NOT NULL,             -- random name on disk
    content_type  VARCHAR(50)  NOT NULL,
    size_bytes    BIGINT       NOT NULL,
    kind          VARCHAR(10)  NOT NULL,
    created_at    DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_attachments_stored_name UNIQUE (stored_name),
    CONSTRAINT fk_attachments_complaint FOREIGN KEY (complaint_id) REFERENCES complaints (id),
    CONSTRAINT fk_attachments_comment FOREIGN KEY (comment_id) REFERENCES complaint_comments (id),
    CONSTRAINT fk_attachments_history FOREIGN KEY (history_id) REFERENCES complaint_history (id),
    CONSTRAINT fk_attachments_uploader FOREIGN KEY (uploader_id) REFERENCES users (id),
    CONSTRAINT ck_attachments_kind CHECK (kind IN ('EVIDENCE', 'BEFORE', 'AFTER')),
    CONSTRAINT ck_attachments_size CHECK (size_bytes > 0),
    CONSTRAINT ck_attachments_type CHECK (content_type IN ('image/jpeg', 'image/png', 'image/webp'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE INDEX ix_attachments_complaint ON attachments (complaint_id);

-- unique(complaint_id, level) is the database's last guard against escalating twice.
CREATE TABLE escalations (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    complaint_id    BIGINT       NOT NULL,
    level           INT          NOT NULL,
    reason          VARCHAR(255) NOT NULL,
    escalated_to_id BIGINT,
    created_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_escalations_level UNIQUE (complaint_id, level),
    CONSTRAINT fk_escalations_complaint FOREIGN KEY (complaint_id) REFERENCES complaints (id),
    CONSTRAINT fk_escalations_to FOREIGN KEY (escalated_to_id) REFERENCES users (id),
    CONSTRAINT ck_escalations_level CHECK (level BETWEEN 1 AND 3)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE complaint_followers (
    complaint_id BIGINT      NOT NULL,
    user_id      BIGINT      NOT NULL,
    created_at   DATETIME(6) NOT NULL,
    PRIMARY KEY (complaint_id, user_id),
    CONSTRAINT fk_followers_complaint FOREIGN KEY (complaint_id) REFERENCES complaints (id),
    CONSTRAINT fk_followers_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE feedback (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    complaint_id BIGINT       NOT NULL,
    citizen_id   BIGINT       NOT NULL,
    rating       INT          NOT NULL,
    comment      VARCHAR(1000),
    created_at   DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_feedback_complaint UNIQUE (complaint_id),
    CONSTRAINT fk_feedback_complaint FOREIGN KEY (complaint_id) REFERENCES complaints (id),
    CONSTRAINT fk_feedback_citizen FOREIGN KEY (citizen_id) REFERENCES users (id),
    CONSTRAINT ck_feedback_rating CHECK (rating BETWEEN 1 AND 5)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE notifications (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    user_id      BIGINT       NOT NULL,
    complaint_id BIGINT,
    type         VARCHAR(40)  NOT NULL,
    message      VARCHAR(500) NOT NULL,
    is_read      BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at   DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_notifications_complaint FOREIGN KEY (complaint_id) REFERENCES complaints (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE INDEX ix_notifications_user_read ON notifications (user_id, is_read);

-- One row per year; read with SELECT ... FOR UPDATE so ticket numbers are never duplicated.
CREATE TABLE ticket_sequences (
    seq_year    INT NOT NULL,
    last_number INT NOT NULL,
    PRIMARY KEY (seq_year),
    CONSTRAINT ck_ticket_sequences_number CHECK (last_number >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- Idempotency-Key header on POST /api/v1/complaints: the same key returns the first result (kept 24 hours).
CREATE TABLE idempotency_keys (
    idem_key     VARCHAR(100) NOT NULL,
    user_id      BIGINT       NOT NULL,
    complaint_id BIGINT       NOT NULL,
    created_at   DATETIME(6)  NOT NULL,
    PRIMARY KEY (idem_key),
    CONSTRAINT fk_idempotency_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_idempotency_complaint FOREIGN KEY (complaint_id) REFERENCES complaints (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---------------------------------------------------------------- sign-in sessions (Spring Session JDBC)
-- Copied from spring-session-jdbc's schema-mysql.sql.

CREATE TABLE SPRING_SESSION (
    PRIMARY_ID            CHAR(36) NOT NULL,
    SESSION_ID            CHAR(36) NOT NULL,
    CREATION_TIME         BIGINT   NOT NULL,
    LAST_ACCESS_TIME      BIGINT   NOT NULL,
    MAX_INACTIVE_INTERVAL INT      NOT NULL,
    EXPIRY_TIME           BIGINT   NOT NULL,
    PRINCIPAL_NAME        VARCHAR(100),
    PRIMARY KEY (PRIMARY_ID)
) ENGINE = InnoDB ROW_FORMAT = DYNAMIC;

CREATE UNIQUE INDEX SPRING_SESSION_IX1 ON SPRING_SESSION (SESSION_ID);
CREATE INDEX SPRING_SESSION_IX2 ON SPRING_SESSION (EXPIRY_TIME);
CREATE INDEX SPRING_SESSION_IX3 ON SPRING_SESSION (PRINCIPAL_NAME);

CREATE TABLE SPRING_SESSION_ATTRIBUTES (
    SESSION_PRIMARY_ID CHAR(36)     NOT NULL,
    ATTRIBUTE_NAME     VARCHAR(200) NOT NULL,
    ATTRIBUTE_BYTES    BLOB         NOT NULL,
    PRIMARY KEY (SESSION_PRIMARY_ID, ATTRIBUTE_NAME),
    CONSTRAINT SPRING_SESSION_ATTRIBUTES_FK FOREIGN KEY (SESSION_PRIMARY_ID) REFERENCES SPRING_SESSION (PRIMARY_ID) ON DELETE CASCADE
) ENGINE = InnoDB ROW_FORMAT = DYNAMIC;

-- ---------------------------------------------------------------- reference data
-- Default office hours: Sunday to Friday 10:00-17:00, Saturday off. Admins can change them.

INSERT INTO office_hours (day_of_week, open_time, close_time, working) VALUES
    (1, '10:00:00', '17:00:00', TRUE),
    (2, '10:00:00', '17:00:00', TRUE),
    (3, '10:00:00', '17:00:00', TRUE),
    (4, '10:00:00', '17:00:00', TRUE),
    (5, '10:00:00', '17:00:00', TRUE),
    (6, NULL, NULL, FALSE),
    (7, '10:00:00', '17:00:00', TRUE);
