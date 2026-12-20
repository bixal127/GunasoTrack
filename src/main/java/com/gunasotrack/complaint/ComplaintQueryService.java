package com.gunasotrack.complaint;

import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.common.web.PageResponse;
import com.gunasotrack.complaint.access.ComplaintAccessPolicy;
import com.gunasotrack.complaint.api.ComplaintDtos.ComplaintDetail;
import com.gunasotrack.complaint.api.ComplaintDtos.ComplaintSummary;
import com.gunasotrack.complaint.api.ComplaintDtos.PhotoResponse;
import com.gunasotrack.complaint.api.ComplaintDtos.StaffView;
import com.gunasotrack.complaint.api.ComplaintDtos.TimelineEntry;
import com.gunasotrack.complaint.api.PublicDtos.CategoryOption;
import com.gunasotrack.complaint.api.PublicDtos.PublicTimelineEntry;
import com.gunasotrack.complaint.api.PublicDtos.TrackResponse;
import com.gunasotrack.complaint.api.PublicDtos.WardOption;
import com.gunasotrack.complaint.attachment.Attachment;
import com.gunasotrack.complaint.attachment.AttachmentRepository;
import com.gunasotrack.complaint.attachment.AttachmentService;
import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.history.ComplaintHistoryRepository;
import com.gunasotrack.organisation.WardRepository;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.sla.CategoryRepository;
import com.gunasotrack.user.User;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Reading complaints. Every method that returns a complaint checks the caller may see it. */
@Service
@Transactional(readOnly = true)
public class ComplaintQueryService {

    private static final Pattern TICKET = Pattern.compile("GRV-\\d{4}-\\d{6}");
    private static final int MAX_PAGE_SIZE = 50;

    private final ComplaintRepository complaints;
    private final ComplaintHistoryRepository history;
    private final AttachmentRepository attachments;
    private final CategoryRepository categories;
    private final WardRepository wards;
    private final ComplaintAccessPolicy access;

    public ComplaintQueryService(ComplaintRepository complaints, ComplaintHistoryRepository history,
                                 AttachmentRepository attachments, CategoryRepository categories,
                                 WardRepository wards, ComplaintAccessPolicy access) {
        this.complaints = complaints;
        this.history = history;
        this.attachments = attachments;
        this.categories = categories;
        this.wards = wards;
        this.access = access;
    }

    public PageResponse<ComplaintSummary> mine(Long reporterId, int page, int size) {
        PageRequest request = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE));
        return PageResponse.of(complaints.findByReporter(reporterId, request), c -> new ComplaintSummary(
                c.getId(), c.getTicketNo(), c.getTitle(), c.getCategory().getName(), c.getWard().getWardNo(),
                c.getStatus(), c.getStatus().getLabel(), c.getSlaStatus(), c.getSlaStatus().getLabel(),
                c.getCreatedAt()));
    }

    /** One complaint, or "not found" if it doesn't exist or the user may not see it (design D1). */
    public ComplaintDetail detail(Long id, AppUserDetails user) {
        Complaint c = visible(id, user);
        List<PhotoResponse> photos = attachments.findByComplaintIdOrderByIdAsc(c.getId()).stream()
                .map(ComplaintQueryService::photo).toList();
        List<TimelineEntry> timeline = history.findByComplaintIdOrderByCreatedAtAscIdAsc(c.getId()).stream()
                .map(h -> new TimelineEntry(h.getCreatedAt(), h.getAction().getLabel(), h.getToStatus(),
                        h.getToStatus().getLabel(), h.getNote()))
                .toList();
        StaffView staff = ComplaintAccessPolicy.seesStaffView(user)
                ? new StaffView(c.getReporter().getFullName(), c.getReporter().getEmail(), c.getReporter().getPhone(),
                        nameOf(c.getAssignedOfficer()), nameOf(c.getAssignedStaff()))
                : null;
        return new ComplaintDetail(c.getId(), c.getTicketNo(), c.getTitle(), c.getDescription(), c.getLocationText(),
                c.getCategory().getName(), c.getDepartment().getName(), c.getWard().getWardNo(), c.getWard().getName(),
                c.getPriority(), c.getStatus(), c.getStatus().getLabel(), c.getSlaStatus(),
                c.getSlaStatus().getLabel(), c.getSlaRule().getVersion(), c.getFirstResponseDueAt(),
                c.getResolutionDueAt(), c.getCreatedAt(), c.getVersion(), photos, timeline, staff);
    }

    /** For page controllers: throws "not found" unless the user may see the complaint. */
    public void requireVisible(Long id, AppUserDetails user) {
        visible(id, user);
    }

    /**
     * Public tracking by ticket number: no personal data (see {@link TrackResponse}). Anything that isn't a
     * well-formed, existing ticket number gives the same "not found".
     */
    public TrackResponse track(String ticketNo) {
        String normalised = ticketNo == null ? "" : ticketNo.strip().toUpperCase(Locale.ROOT);
        Optional<Complaint> found = TICKET.matcher(normalised).matches()
                ? complaints.findByTicketNo(normalised) : Optional.empty();
        Complaint c = found.orElseThrow(() -> new NotFoundException("No complaint has this ticket number."));
        List<PublicTimelineEntry> timeline = history.findByComplaintIdOrderByCreatedAtAscIdAsc(c.getId()).stream()
                .map(h -> new PublicTimelineEntry(h.getCreatedAt(), h.getAction().getLabel(), h.getToStatus().getLabel()))
                .toList();
        List<PhotoResponse> photos = attachments.findByComplaintIdOrderByIdAsc(c.getId()).stream()
                .filter(AttachmentService::isPublic)
                .map(ComplaintQueryService::photo).toList();
        return new TrackResponse(c.getTicketNo(), c.getCategory().getName(), c.getDepartment().getName(),
                c.getWard().getWardNo(), c.getWard().getName(), c.getStatus(), c.getStatus().getLabel(),
                c.getSlaStatus(), c.getSlaStatus().getLabel(), c.getCreatedAt(), c.getResolutionDueAt(), timeline,
                photos);
    }

    /** Active categories, for the filing form. */
    public List<CategoryOption> categoryOptions() {
        return categories.findAllWithDepartment().stream().filter(c -> c.isActive())
                .map(c -> new CategoryOption(c.getId(), c.getName(), c.getDepartment().getName())).toList();
    }

    /** Active wards, for the filing form. */
    public List<WardOption> wardOptions() {
        return wards.findAllByOrderByWardNoAsc().stream().filter(w -> w.isActive())
                .map(w -> new WardOption(w.getId(), w.getWardNo(), w.getName())).toList();
    }

    private Complaint visible(Long id, AppUserDetails user) {
        return complaints.findDetail(id).filter(c -> access.canView(user, c))
                .orElseThrow(() -> new NotFoundException("Complaint not found."));
    }

    private static PhotoResponse photo(Attachment a) {
        return new PhotoResponse(a.getId(), a.getKind(), a.getOriginalName(), "/api/v1/attachments/" + a.getId());
    }

    private static String nameOf(User user) {
        return user == null ? null : user.getFullName();
    }
}
