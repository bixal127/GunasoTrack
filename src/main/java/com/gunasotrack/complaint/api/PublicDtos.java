package com.gunasotrack.complaint.api;

import com.gunasotrack.complaint.api.ComplaintDtos.PhotoResponse;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.sla.SlaStatus;

import java.time.Instant;
import java.util.List;

/**
 * What anyone may see without signing in. Deliberately no title, description, location or names: those are
 * written by the citizen and may identify them.
 */
public final class PublicDtos {

    private PublicDtos() {
    }

    public record TrackResponse(String ticketNo, String categoryName, String departmentName, int wardNo,
                                String wardName, ComplaintStatus status, String statusLabel, SlaStatus slaStatus,
                                String slaStatusLabel, Instant filedAt, Instant resolutionDueAt,
                                List<PublicTimelineEntry> timeline, List<PhotoResponse> photos) {
    }

    /** A status change and when it happened: no notes and no names. */
    public record PublicTimelineEntry(Instant at, String actionLabel, String statusLabel) {
    }

    public record CategoryOption(Long id, String name, Long departmentId, String departmentName) {
    }

    public record WardOption(Long id, int wardNo, String name) {
    }
}
