package com.gunasotrack.complaint.duplicate;

import com.gunasotrack.complaint.domain.ComplaintStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/** Request and response shapes for duplicates and followers. No personal data: these show other people's cases. */
public final class DuplicateDtos {

    private DuplicateDtos() {
    }

    /**
     * A recent open complaint that may be the same problem. {@code people} = its reporter, followers and merged
     * complaints' reporters; {@code yours} if this citizen filed it, {@code following} if they already follow it.
     */
    public record SimilarComplaint(Long id, String ticketNo, String title, ComplaintStatus status, String statusLabel,
                                   Instant createdAt, int people, boolean yours, boolean following) {
    }

    public record FollowResponse(String ticketNo, int people, boolean priorityRaised) {
    }

    /** A complaint this citizen follows, as the "My complaints" page lists it (it opens the public page). */
    public record FollowedComplaint(Long id, String ticketNo, String title, ComplaintStatus status,
                                    String statusLabel, String categoryName, int wardNo, Instant createdAt) {
    }

    /** The shortcut for MARK_DUPLICATE (design §API): same rules, same 409 for a stale version. */
    public record MergeRequest(
            @NotNull(message = "Give the ticket number of the main complaint.") @Size(max = 20) String parentTicketNo,
            @Size(max = 1000, message = "Use at most 1000 characters.") String note,
            @NotNull(message = "The complaint's version is missing.") Long version) {
    }
}
