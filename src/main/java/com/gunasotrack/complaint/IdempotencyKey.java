package com.gunasotrack.complaint;

import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

/** "This key already filed that complaint": lets a repeated submit return the first result (design D19). */
@Entity
@Table(name = "idempotency_keys")
public class IdempotencyKey {

    @Id
    @Column(name = "idem_key", length = 100)
    private String key;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complaint_id")
    private Complaint complaint;

    @Column(nullable = false)
    private Instant createdAt;

    protected IdempotencyKey() {
    }

    public IdempotencyKey(String key, User user, Complaint complaint, Instant createdAt) {
        this.key = key;
        this.user = user;
        this.complaint = complaint;
        this.createdAt = createdAt;
    }

    public String getKey() { return key; }
    public User getUser() { return user; }
    public Complaint getComplaint() { return complaint; }
    public Instant getCreatedAt() { return createdAt; }
}
