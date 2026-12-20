package com.gunasotrack.complaint.search;

import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.sla.SlaStatus;

import java.time.LocalDate;
import java.util.List;

/**
 * The staff list's filters (brief §12.1). Every one is optional. {@code from} and {@code to} are dates in Nepal
 * time and both included; {@code q} matches the ticket number exactly or words in the title or description.
 */
public record ComplaintFilter(List<ComplaintStatus> status, Long categoryId, Long wardId, Long departmentId,
                              Priority priority, SlaStatus slaStatus, boolean assignedToMe, boolean escalated,
                              LocalDate from, LocalDate to, String q) {

    public ComplaintFilter {
        status = status == null ? List.of() : List.copyOf(status);
        q = q == null || q.isBlank() ? null : q.strip();
    }
}
