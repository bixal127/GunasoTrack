package com.gunasotrack.complaint.search;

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

    public ComplaintFilter filter() {
        return new ComplaintFilter(status, categoryId, wardId, departmentId, priority, slaStatus,
                Boolean.TRUE.equals(assignedToMe), Boolean.TRUE.equals(escalated), from, to, q);
    }

    public ComplaintSort sortOrDefault() {
        return sort == null ? ComplaintSort.NEWEST : sort;
    }
}
