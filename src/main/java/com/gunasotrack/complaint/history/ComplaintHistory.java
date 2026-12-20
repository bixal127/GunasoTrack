package com.gunasotrack.complaint.history;

import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.domain.ComplaintStatus;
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
import org.hibernate.annotations.Immutable;

import java.time.Instant;

/**
 * One entry in a complaint's history. Append-only: there are no setters, {@code @Immutable} makes Hibernate ignore
 * changes to a loaded row, and no endpoint updates or deletes history.
 */
@Entity
@Immutable
@Table(name = "complaint_history")
public class ComplaintHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complaint_id")
    private Complaint complaint;

    /** Null when the system did it (for example the scheduler). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id")
    private User actor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ComplaintAction action;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private ComplaintStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ComplaintStatus toStatus;

    @Column(length = 1000)
    private String note;

    @Column(columnDefinition = "TEXT")
    private String details;

    @Column(nullable = false)
    private Instant createdAt;

    protected ComplaintHistory() {
    }

    public ComplaintHistory(Complaint complaint, User actor, ComplaintAction action, ComplaintStatus fromStatus,
                            ComplaintStatus toStatus, String note, Instant createdAt) {
        this(complaint, actor, action, fromStatus, toStatus, note, null, createdAt);
    }

    /**
     * @param details what else changed, as a small JSON object for staff, for example the new assignee. Never
     *                shown to citizens or the public.
     */
    public ComplaintHistory(Complaint complaint, User actor, ComplaintAction action, ComplaintStatus fromStatus,
                            ComplaintStatus toStatus, String note, String details, Instant createdAt) {
        this.details = details;
        this.complaint = complaint;
        this.actor = actor;
        this.action = action;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.note = note;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public Complaint getComplaint() { return complaint; }
    public User getActor() { return actor; }
    public ComplaintAction getAction() { return action; }
    public ComplaintStatus getFromStatus() { return fromStatus; }
    public ComplaintStatus getToStatus() { return toStatus; }
    public String getNote() { return note; }
    public String getDetails() { return details; }
    public Instant getCreatedAt() { return createdAt; }
}
