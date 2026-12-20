package com.gunasotrack.complaint.escalation;

import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * One escalation of a complaint to a level (1 = at risk, 2 = overdue, 3 = critical). The table's
 * unique(complaint_id, level) is the last guard against escalating twice: a second insert for the same level fails.
 */
@Entity
@Immutable
@Table(name = "escalations")
public class Escalation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complaint_id")
    private Complaint complaint;

    @Column(nullable = false)
    private int level;

    @Column(nullable = false)
    private String reason;

    /** Who it was escalated to: the officer (level 1), the department head (level 2); null for level 3. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "escalated_to_id")
    private User escalatedTo;

    @Column(nullable = false)
    private Instant createdAt;

    protected Escalation() {
    }

    public Escalation(Complaint complaint, int level, String reason, User escalatedTo, Instant createdAt) {
        this.complaint = complaint;
        this.level = level;
        this.reason = reason;
        this.escalatedTo = escalatedTo;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public Complaint getComplaint() { return complaint; }
    public int getLevel() { return level; }
    public String getReason() { return reason; }
    public User getEscalatedTo() { return escalatedTo; }
    public Instant getCreatedAt() { return createdAt; }
}
