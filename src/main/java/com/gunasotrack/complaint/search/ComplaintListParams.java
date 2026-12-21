package com.gunasotrack.complaint.search;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.sla.SlaStatus;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.List;

/**
 * The list's query string, bound by Spring ({@code ?status=NEW&status=ASSIGNED&wardId=3&sort=PRIORITY...}).
 * Shared by the list and the CSV export so both read the filters the same way. Booleans are boxed: absent means
 * false.
 */
public record ComplaintListParams(List<ComplaintStatus> status, Long categoryId, Long wardId, Long departmentId,
                                  Priority priority, SlaStatus slaStatus, Boolean assignedToMe, Boolean escalated,
                                  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, String q,
                                  ComplaintSort sort) {

    /** Longest search text accepted: enough for a ticket number or a few words, not a pasted document. */
    static final int MAX_QUERY_LENGTH = 100;

    /** The filters, after the checks the list and the CSV share (400 with the same messages as the reports). */
    public ComplaintFilter filter() {
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException("The start date must be on or before the end date.");
        }
        if (q != null && q.length() > MAX_QUERY_LENGTH) {
            throw new BusinessException("Search with at most " + MAX_QUERY_LENGTH + " characters.");
        }
        return new ComplaintFilter(status, categoryId, wardId, departmentId, priority, slaStatus,
                Boolean.TRUE.equals(assignedToMe), Boolean.TRUE.equals(escalated), from, to, q);
    }

    public ComplaintSort sortOrDefault() {
        return sort == null ? ComplaintSort.NEWEST : sort;
    }
}
