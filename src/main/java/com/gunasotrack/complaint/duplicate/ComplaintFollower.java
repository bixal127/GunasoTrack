package com.gunasotrack.complaint.duplicate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;

/**
 * A citizen who chose "This is my problem too" on someone else's complaint (brief §9). They get the complaint's
 * updates like its reporter, but see it only through the public tracking page. The primary key
 * (complaint_id, user_id) means following twice is the same as following once.
 */
@Entity
@Table(name = "complaint_followers")
@IdClass(ComplaintFollower.Key.class)
public class ComplaintFollower {

    @Id
    @Column(name = "complaint_id")
    private Long complaintId;

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(nullable = false)
    private Instant createdAt;

    protected ComplaintFollower() {
    }

    public ComplaintFollower(Long complaintId, Long userId, Instant createdAt) {
        this.complaintId = complaintId;
        this.userId = userId;
        this.createdAt = createdAt;
    }

    public Long getComplaintId() { return complaintId; }
    public Long getUserId() { return userId; }
    public Instant getCreatedAt() { return createdAt; }

    /** The composite primary key. */
    public record Key(Long complaintId, Long userId) implements Serializable {
    }
}
