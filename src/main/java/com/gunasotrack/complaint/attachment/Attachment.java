package com.gunasotrack.complaint.attachment;

import com.gunasotrack.complaint.domain.Complaint;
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

import java.time.Instant;

/** A photo attached to a complaint. The file itself is in {@link FileStorage} under {@code storedName}. */
@Entity
@Table(name = "attachments")
public class Attachment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complaint_id")
    private Complaint complaint;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploader_id")
    private User uploader;

    @Column(nullable = false)
    private String originalName;

    @Column(nullable = false, unique = true, length = 100)
    private String storedName;

    @Column(nullable = false, length = 50)
    private String contentType;

    @Column(nullable = false)
    private long sizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private AttachmentKind kind;

    @Column(nullable = false)
    private Instant createdAt;

    protected Attachment() {
    }

    public Attachment(Complaint complaint, User uploader, String originalName, String storedName, ImageType type,
                      long sizeBytes, AttachmentKind kind, Instant createdAt) {
        this.complaint = complaint;
        this.uploader = uploader;
        this.originalName = originalName;
        this.storedName = storedName;
        this.contentType = type.contentType();
        this.sizeBytes = sizeBytes;
        this.kind = kind;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public Complaint getComplaint() { return complaint; }
    public User getUploader() { return uploader; }
    public String getOriginalName() { return originalName; }
    public String getStoredName() { return storedName; }
    public String getContentType() { return contentType; }
    public long getSizeBytes() { return sizeBytes; }
    public AttachmentKind getKind() { return kind; }
    public Instant getCreatedAt() { return createdAt; }
}
