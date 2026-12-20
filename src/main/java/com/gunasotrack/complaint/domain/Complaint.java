package com.gunasotrack.complaint.domain;

import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.sla.Category;
import com.gunasotrack.sla.SlaCalculator.Deadlines;
import com.gunasotrack.sla.SlaRule;
import com.gunasotrack.sla.SlaStatus;
import com.gunasotrack.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

/**
 * A citizen's complaint. Status changes go through the state machine (Phase 4); this class only offers the
 * operations that keep its fields consistent.
 */
@Entity
@Table(name = "complaints")
public class Complaint {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20)
    private String ticketNo;

    @Column(nullable = false, length = 150)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false)
    private String locationText;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ward_id")
    private Ward ward;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id")
    private Category category;

    /** Copied from the category when filed, so moving a category later doesn't move old complaints. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "department_id")
    private Department department;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Priority priority;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ComplaintStatus status;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reporter_id")
    private User reporter;

    /** The ward officer (or department head) responsible for the complaint. Null if nobody could be found. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_officer_id")
    private User assignedOfficer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_staff_id")
    private User assignedStaff;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id")
    private Complaint parent;

    /** Snapshot: the SLA rule version in force when the complaint was filed. Later rule changes don't affect it. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sla_rule_id")
    private SlaRule slaRule;

    @Column(nullable = false)
    private Instant slaCycleStartedAt;

    @Column(nullable = false)
    private Instant firstResponseDueAt;

    @Column(nullable = false)
    private Instant resolutionDueAt;

    private Instant firstRespondedAt;
    private Instant resolutionRequestedAt;
    private Instant resolvedAt;
    private Instant closedAt;
    private Instant pausedAt;

    @Column(nullable = false)
    private int pausedTotalMinutes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private SlaStatus slaStatus;

    @Column(nullable = false)
    private int escalationLevel;

    @Column(nullable = false)
    private int reopenCount;

    @Column(nullable = false)
    private boolean appealed;

    /** Optimistic locking: a write based on an old version fails instead of overwriting someone else's change. */
    @Version
    private long version;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected Complaint() {
    }

    /** A newly filed complaint: status NEW, its SLA cycle starting now. */
    public static Complaint file(String ticketNo, String title, String description, String locationText, Ward ward,
                                 Category category, User reporter, User assignedOfficer, SlaRule slaRule,
                                 Deadlines deadlines, Instant now) {
        Complaint c = new Complaint();
        c.ticketNo = ticketNo;
        c.title = title;
        c.description = description;
        c.locationText = locationText;
        c.ward = ward;
        c.category = category;
        c.department = category.getDepartment();
        c.priority = category.getDefaultPriority();
        c.status = ComplaintStatus.NEW;
        c.reporter = reporter;
        c.assignedOfficer = assignedOfficer;
        c.slaRule = slaRule;
        c.slaCycleStartedAt = now;
        c.firstResponseDueAt = deadlines.firstResponseDue();
        c.resolutionDueAt = deadlines.resolutionDue();
        c.slaStatus = SlaStatus.ON_TRACK;
        c.createdAt = now;
        c.updatedAt = now;
        return c;
    }

    public Long getId() { return id; }
    public String getTicketNo() { return ticketNo; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getLocationText() { return locationText; }
    public Ward getWard() { return ward; }
    public Category getCategory() { return category; }
    public Department getDepartment() { return department; }
    public Priority getPriority() { return priority; }
    public ComplaintStatus getStatus() { return status; }
    public User getReporter() { return reporter; }
    public User getAssignedOfficer() { return assignedOfficer; }
    public User getAssignedStaff() { return assignedStaff; }
    public Complaint getParent() { return parent; }
    public SlaRule getSlaRule() { return slaRule; }
    public Instant getSlaCycleStartedAt() { return slaCycleStartedAt; }
    public Instant getFirstResponseDueAt() { return firstResponseDueAt; }
    public Instant getResolutionDueAt() { return resolutionDueAt; }
    public Instant getFirstRespondedAt() { return firstRespondedAt; }
    public Instant getResolutionRequestedAt() { return resolutionRequestedAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public Instant getClosedAt() { return closedAt; }
    public Instant getPausedAt() { return pausedAt; }
    public int getPausedTotalMinutes() { return pausedTotalMinutes; }
    public SlaStatus getSlaStatus() { return slaStatus; }
    public int getEscalationLevel() { return escalationLevel; }
    public int getReopenCount() { return reopenCount; }
    public boolean isAppealed() { return appealed; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
