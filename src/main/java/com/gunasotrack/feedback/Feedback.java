package com.gunasotrack.feedback;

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

/** The citizen's rating of a closed complaint (brief §12.3): 1 to 5, once (unique complaint_id). */
@Entity
@Immutable
@Table(name = "feedback")
public class Feedback {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complaint_id")
    private Complaint complaint;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "citizen_id")
    private User citizen;

    @Column(nullable = false)
    private int rating;

    private String comment;

    @Column(nullable = false)
    private Instant createdAt;

    protected Feedback() {
    }

    public Feedback(Complaint complaint, User citizen, int rating, String comment, Instant createdAt) {
        this.complaint = complaint;
        this.citizen = citizen;
        this.rating = rating;
        this.comment = comment;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public Complaint getComplaint() { return complaint; }
    public User getCitizen() { return citizen; }
    public int getRating() { return rating; }
    public String getComment() { return comment; }
    public Instant getCreatedAt() { return createdAt; }
}
