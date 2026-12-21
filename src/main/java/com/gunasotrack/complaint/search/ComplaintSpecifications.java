package com.gunasotrack.complaint.search;

import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.organisation.AssignmentRole;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.sla.SlaStatus;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The staff list as JPA Specifications (brief §12.1): one small condition per filter, joined with AND. Each is
 * plain SQL in the end, so paging and counting happen in the database.
 */
public final class ComplaintSpecifications {

    /** Statuses whose deadline is running and not paused: these can be past due. */
    private static final List<ComplaintStatus> CLOCK_RUNNING = List.of(ComplaintStatus.NEW, ComplaintStatus.ASSIGNED,
            ComplaintStatus.IN_PROGRESS, ComplaintStatus.REOPENED);

    /** Statuses with a deadline at all (running or paused), as in ComplaintSlaReader: the live readings apply. */
    private static final List<ComplaintStatus> HAS_DEADLINE = List.of(ComplaintStatus.NEW, ComplaintStatus.ASSIGNED,
            ComplaintStatus.IN_PROGRESS, ComplaintStatus.ON_HOLD, ComplaintStatus.REOPENED);

    private ComplaintSpecifications() {
    }

    public static Specification<Complaint> matching(ComplaintFilter f, AppUserDetails user, ZoneId zone,
                                                    Instant now) {
        List<Specification<Complaint>> all = new ArrayList<>();
        all.add(visibleTo(user));
        if (!f.status().isEmpty()) {
            all.add((c, q, cb) -> c.get("status").in(f.status()));
        }
        if (f.categoryId() != null) {
            all.add((c, q, cb) -> cb.equal(c.get("category").get("id"), f.categoryId()));
        }
        if (f.wardId() != null) {
            all.add((c, q, cb) -> cb.equal(c.get("ward").get("id"), f.wardId()));
        }
        if (f.departmentId() != null) {
            all.add((c, q, cb) -> cb.equal(c.get("department").get("id"), f.departmentId()));
        }
        if (f.priority() != null) {
            all.add((c, q, cb) -> cb.equal(c.get("priority"), f.priority()));
        }
        if (f.slaStatus() != null) {
            all.add(slaStatus(f.slaStatus(), now));
        }
        if (f.assignedToMe()) {
            all.add((c, q, cb) -> cb.or(cb.equal(c.get("assignedStaff").get("id"), user.getId()),
                    cb.equal(c.get("assignedOfficer").get("id"), user.getId())));
        }
        if (f.escalated()) {
            all.add((c, q, cb) -> cb.ge(c.get("escalationLevel"), 2));   // the "Escalated" badge
        }
        if (f.from() != null) {
            Instant start = f.from().atStartOfDay(zone).toInstant();
            all.add((c, q, cb) -> cb.greaterThanOrEqualTo(c.get("createdAt"), start));
        }
        if (f.to() != null) {
            Instant end = f.to().plusDays(1).atStartOfDay(zone).toInstant();
            all.add((c, q, cb) -> cb.lessThan(c.get("createdAt"), end));
        }
        if (f.q() != null) {
            all.add(keyword(f.q()));
        }
        return Specification.allOf(all);
    }

    /**
     * Only what this user may open (the same rule as ComplaintAccessPolicy.canView): admins and the auditor
     * everything, department heads their departments, ward officers their ward and department pairs, field staff
     * what is assigned to them, citizens nothing here.
     */
    static Specification<Complaint> visibleTo(AppUserDetails user) {
        return (c, q, cb) -> switch (user.getRole()) {
            case ADMIN, AUDITOR -> cb.conjunction();
            case FIELD_STAFF -> cb.equal(c.get("assignedStaff").get("id"), user.getId());
            case WARD_OFFICER -> {
                Subquery<Long> covers = q.subquery(Long.class);
                Root<StaffAssignment> a = covers.from(StaffAssignment.class);
                covers.select(a.get("id")).where(activeAssignment(cb, a, user, AssignmentRole.OFFICER),
                        cb.equal(a.get("ward"), c.get("ward")), cb.equal(a.get("department"), c.get("department")));
                yield cb.exists(covers);
            }
            case DEPARTMENT_HEAD -> {
                Subquery<Long> heads = q.subquery(Long.class);
                Root<StaffAssignment> a = heads.from(StaffAssignment.class);
                heads.select(a.get("id")).where(activeAssignment(cb, a, user, AssignmentRole.HEAD),
                        cb.equal(a.get("department"), c.get("department")));
                yield cb.exists(heads);
            }
            case CITIZEN -> cb.disjunction();
        };
    }

    private static Predicate activeAssignment(CriteriaBuilder cb, Root<StaffAssignment> a, AppUserDetails user,
                                              AssignmentRole role) {
        return cb.and(cb.equal(a.get("user").get("id"), user.getId()), cb.equal(a.get("role"), role),
                cb.isTrue(a.get("active")));
    }

    /**
     * Design D12: the stored status is refreshed every few minutes, so "overdue" also includes anything whose
     * running deadline has already passed, and "on track" / "at risk" leave those out. A stale value can't hide a
     * breach. The three live readings only apply while the complaint has a deadline: a rejected or merged one keeps
     * the last reading from before its clock stopped, which no longer means anything (ComplaintSlaReader shows none).
     */
    static Specification<Complaint> slaStatus(SlaStatus wanted, Instant now) {
        return (c, q, cb) -> {
            Predicate stored = cb.equal(c.get("slaStatus"), wanted);
            Predicate liveStored = cb.and(stored, c.get("status").in(HAS_DEADLINE));
            Predicate pastDue = cb.and(c.get("status").in(CLOCK_RUNNING), cb.or(
                    cb.and(cb.isNull(c.get("firstRespondedAt")), cb.lessThan(c.get("firstResponseDueAt"), now)),
                    cb.and(cb.isNotNull(c.get("firstRespondedAt")), cb.lessThan(c.get("resolutionDueAt"), now))));
            return switch (wanted) {
                case BREACHED -> cb.or(liveStored, pastDue);
                case ON_TRACK, AT_RISK -> cb.and(liveStored, cb.not(pastDue));
                case MET, MISSED -> stored;
            };
        };
    }

    /** The ticket number exactly, or the text anywhere in the title or description (case ignored). */
    static Specification<Complaint> keyword(String text) {
        String pattern = "%" + text.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%")
                .replace("_", "\\_") + "%";
        return (c, q, cb) -> cb.or(cb.equal(c.get("ticketNo"), text.toUpperCase(Locale.ROOT)),
                cb.like(cb.lower(c.get("title")), pattern, '\\'),
                cb.like(cb.lower(c.get("description")), pattern, '\\'));
    }

    /** Highest priority first, then newest. A CASE, because the enum is stored as text (HIGH < LOW < MEDIUM). */
    static Specification<Complaint> priorityOrder() {
        return (c, q, cb) -> {
            if (q.getResultType() != Long.class && q.getResultType() != long.class) {
                Expression<Integer> rank = cb.<Integer>selectCase()
                        .when(cb.equal(c.get("priority"), Priority.HIGH), 0)
                        .when(cb.equal(c.get("priority"), Priority.MEDIUM), 1)
                        .otherwise(2);
                q.orderBy(cb.asc(rank), cb.desc(c.get("createdAt")), cb.desc(c.get("id")));
            }
            return null;
        };
    }
}
