package com.gunasotrack.complaint.search;

import com.gunasotrack.common.web.PageResponse;
import com.gunasotrack.complaint.ComplaintRepository;
import com.gunasotrack.complaint.ComplaintSlaReader;
import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.sla.SlaStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.function.Consumer;

/** The staff list and its CSV export: the same filters, limited to what the user may open. */
@Service
public class ComplaintSearchService {

    public static final int MAX_PAGE_SIZE = 100;
    /** The CSV export stops here; narrow the filters for more. */
    public static final int MAX_EXPORT_ROWS = 10_000;

    private final ComplaintRepository complaints;
    private final ComplaintSlaReader slaReader;
    private final ZoneId zone;
    private final Clock clock;

    public ComplaintSearchService(ComplaintRepository complaints, ComplaintSlaReader slaReader, ZoneId zone,
                                  Clock clock) {
        this.complaints = complaints;
        this.slaReader = slaReader;
        this.zone = zone;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<StaffComplaintRow> search(ComplaintFilter filter, ComplaintSort sort, int page, int size,
                                                  AppUserDetails user) {
        Instant now = clock.instant();
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE), sortFor(sort));
        Page<Complaint> found = complaints.findAll(specification(filter, sort, user, now), pageable);
        return PageResponse.of(found, c -> row(c, now));
    }

    /** How many complaints match: an SQL COUNT, for the dashboard figures. */
    @Transactional(readOnly = true)
    public long count(ComplaintFilter filter, AppUserDetails user) {
        return complaints.count(ComplaintSpecifications.matching(filter, user, zone, clock.instant()));
    }

    /** Hands every matching row to {@code sink}, page by page, up to {@link #MAX_EXPORT_ROWS}. */
    @Transactional(readOnly = true)
    public void forEach(ComplaintFilter filter, ComplaintSort sort, AppUserDetails user,
                        Consumer<StaffComplaintRow> sink) {
        Instant now = clock.instant();
        Specification<Complaint> spec = specification(filter, sort, user, now);
        int pageSize = 500;
        for (int page = 0; page * pageSize < MAX_EXPORT_ROWS; page++) {
            Page<Complaint> found = complaints.findAll(spec, PageRequest.of(page, pageSize, sortFor(sort)));
            found.forEach(c -> sink.accept(row(c, now)));
            if (!found.hasNext()) {
                return;
            }
        }
    }

    private Specification<Complaint> specification(ComplaintFilter filter, ComplaintSort sort, AppUserDetails user,
                                                   Instant now) {
        Specification<Complaint> spec = ComplaintSpecifications.matching(filter, user, zone, now);
        return sort == ComplaintSort.PRIORITY ? spec.and(ComplaintSpecifications.priorityOrder()) : spec;
    }

    /** PRIORITY is ordered inside the query (see priorityOrder); the others are plain columns. */
    private static Sort sortFor(ComplaintSort sort) {
        return switch (sort == null ? ComplaintSort.NEWEST : sort) {
            case NEWEST -> Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
            case OLDEST -> Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id"));
            case DUE_SOONEST -> Sort.by(Sort.Order.asc("resolutionDueAt"), Sort.Order.asc("id"));
            case PRIORITY -> Sort.unsorted();
        };
    }

    private StaffComplaintRow row(Complaint c, Instant now) {
        SlaStatus sla = slaReader.liveStatus(c, now);
        Instant due = c.getFirstRespondedAt() == null ? c.getFirstResponseDueAt() : c.getResolutionDueAt();
        return new StaffComplaintRow(c.getId(), c.getTicketNo(), c.getTitle(), c.getCategory().getName(),
                c.getDepartment().getName(), c.getWard().getWardNo(), c.getPriority(), c.getStatus(),
                c.getStatus().getLabel(), sla, sla == null ? null : sla.getLabel(), c.getEscalationLevel(), due,
                c.getAssignedStaff() == null ? null : c.getAssignedStaff().getFullName(), c.getCreatedAt());
    }
}
