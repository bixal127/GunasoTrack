package com.gunasotrack.sla;

import com.gunasotrack.complaint.domain.Priority;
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

import java.time.Duration;
import java.time.Instant;

/**
 * One version of a category's deadlines. Rules are never edited: a change inserts the next version, and every
 * complaint keeps a reference to the version that was in force when it was filed (its SLA snapshot).
 * {@code @Immutable} makes Hibernate ignore any attempt to update a loaded rule.
 */
@Entity
@Immutable
@Table(name = "sla_rules")
public class SlaRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id")
    private Category category;

    @Column(nullable = false)
    private int version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Priority priority;

    @Column(nullable = false)
    private int firstResponseMinutes;

    @Column(nullable = false)
    private int resolutionMinutes;

    /** True: count only office hours outside holidays. False: count every minute (24/7). */
    @Column(nullable = false)
    private boolean useBusinessHours;

    @Column(nullable = false)
    private Instant effectiveFrom;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    private User createdBy;

    @Column(nullable = false)
    private Instant createdAt;

    protected SlaRule() {
    }

    public SlaRule(Category category, int version, Priority priority, Duration firstResponse, Duration resolution,
                   boolean useBusinessHours, Instant effectiveFrom, User createdBy, Instant createdAt) {
        this.category = category;
        this.version = version;
        this.priority = priority;
        this.firstResponseMinutes = Math.toIntExact(firstResponse.toMinutes());
        this.resolutionMinutes = Math.toIntExact(resolution.toMinutes());
        this.useBusinessHours = useBusinessHours;
        this.effectiveFrom = effectiveFrom;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public Category getCategory() { return category; }
    public int getVersion() { return version; }
    public Priority getPriority() { return priority; }
    public Duration getFirstResponse() { return Duration.ofMinutes(firstResponseMinutes); }
    public Duration getResolution() { return Duration.ofMinutes(resolutionMinutes); }
    public boolean isUseBusinessHours() { return useBusinessHours; }
    public Instant getEffectiveFrom() { return effectiveFrom; }
    public User getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
