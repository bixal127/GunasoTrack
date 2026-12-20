package com.gunasotrack.complaint;

import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.common.web.PageResponse;
import com.gunasotrack.complaint.access.ComplaintAccessPolicy;
import com.gunasotrack.complaint.api.ComplaintDtos.ComplaintDetail;
import com.gunasotrack.complaint.api.ComplaintDtos.ComplaintSummary;
import com.gunasotrack.complaint.api.ComplaintDtos.PhotoResponse;
import com.gunasotrack.complaint.api.ComplaintDtos.SlaView;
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
import com.gunasotrack.complaint.history.ComplaintHistory;
import com.gunasotrack.complaint.history.ComplaintHistoryRepository;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.complaint.workflow.Actor;
import com.gunasotrack.feedback.FeedbackDtos.FeedbackView;
import com.gunasotrack.feedback.FeedbackRepository;
import com.gunasotrack.organisation.WardRepository;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.sla.CategoryRepository;
import com.gunasotrack.sla.SlaStatus;
import com.gunasotrack.user.User;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
    private final JsonMapper json;
    private final ComplaintSlaReader slaReader;
    private final Clock clock;
    private final FeedbackRepository feedback;

    public ComplaintQueryService(ComplaintRepository complaints, ComplaintHistoryRepository history,
                                 AttachmentRepository attachments, CategoryRepository categories,
                                 WardRepository wards, ComplaintAccessPolicy access, JsonMapper json,
                                 ComplaintSlaReader slaReader, Clock clock, FeedbackRepository feedback) {
        this.complaints = complaints;
        this.history = history;
        this.attachments = attachments;
        this.categories = categories;
        this.wards = wards;
        this.access = access;
        this.json = json;
        this.slaReader = slaReader;
        this.clock = clock;
        this.feedback = feedback;
    }

    public PageResponse<ComplaintSummary> mine(Long reporterId, int page, int size) {
        PageRequest request = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE));
        return PageResponse.of(complaints.findByReporter(reporterId, request), c -> new ComplaintSummary(
                c.getId(), c.getTicketNo(), c.getTitle(), c.getCategory().getName(), c.getWard().getWardNo(),
                c.getStatus(), c.getStatus().getLabel(), liveStatus(c), labelOf(liveStatus(c)),
                c.getCreatedAt()));
    }

    /** One complaint, or "not found" if it doesn't exist or the user may not see it (design D1). */
    public ComplaintDetail detail(Long id, AppUserDetails user) {
        Complaint c = visible(id, user);
        List<PhotoResponse> photos = attachments.findByComplaintIdOrderByIdAsc(c.getId()).stream()
                .map(ComplaintQueryService::photo).toList();
        boolean staffView = ComplaintAccessPolicy.seesStaffView(user);
        List<TimelineEntry> timeline = history.findByComplaintIdOrderByCreatedAtAscIdAsc(c.getId()).stream()
                .map(h -> new TimelineEntry(h.getCreatedAt(), h.getAction().getLabel(), h.getToStatus(),
                        h.getToStatus().getLabel(), h.getNote(), whoDid(h, c, staffView),
                        staffView ? describe(h.getDetails()) : null))
                .toList();
        StaffView staff = staffView
                ? new StaffView(c.getReporter().getFullName(), c.getReporter().getEmail(), c.getReporter().getPhone(),
                        nameOf(c.getAssignedOfficer()), nameOf(c.getAssignedStaff()))
                : null;
        // Feedback (Phase 9): the rating if given; the reporter may rate a closed complaint once.
        FeedbackView rated = feedback.findByComplaintId(c.getId()).map(FeedbackView::of).orElse(null);
        boolean canRate = rated == null && c.getStatus() == ComplaintStatus.CLOSED
                && access.actorsFor(user, c).contains(Actor.OWNER);
        return new ComplaintDetail(c.getId(), c.getTicketNo(), c.getTitle(), c.getDescription(), c.getLocationText(),
                c.getCategory().getName(), c.getDepartment().getName(), c.getWard().getWardNo(), c.getWard().getName(),
                c.getPriority(), c.getStatus(), c.getStatus().getLabel(), liveStatus(c),
                labelOf(liveStatus(c)), c.getSlaRule().getVersion(), c.getFirstResponseDueAt(),
                c.getResolutionDueAt(), c.getCreatedAt(), c.getVersion(),
                c.getParent() == null ? null : c.getParent().getTicketNo(), photos, timeline, staff, slaView(c),
                c.getEscalationLevel(), rated, canRate);
    }

    private SlaStatus liveStatus(Complaint c) {
        return slaReader.liveStatus(c, clock.instant());
    }

    private static String labelOf(SlaStatus status) {
        return status == null ? null : status.getLabel();
    }

    /** The running deadline for the countdown, or null when none is running. */
    private SlaView slaView(Complaint c) {
        return slaReader.read(c, clock.instant())
                .map(r -> new SlaView(r.deadline().getLabel(), r.dueAt(), r.percentUsed(),
                        r.workingTimeLeft().toMinutes(), r.paused(), c.getSlaRule().isUseBusinessHours()))
                .orElse(null);
    }

    /** Staff see names; a citizen (always the reporter here) sees "You" or "Municipality staff". */
    private static String whoDid(ComplaintHistory h, Complaint c, boolean staffView) {
        if (h.getActor() == null) {
            return "System";
        }
        if (staffView) {
            return h.getActor().getFullName();
        }
        return h.getActor().getId().equals(c.getReporter().getId()) ? "You" : "Municipality staff";
    }

    /** Turns a history row's details (JSON written by TransitionService) into a sentence for staff. */
    private String describe(String details) {
        if (details == null) {
            return null;
        }
        Map<String, Object> d = json.readValue(details, new TypeReference<Map<String, Object>>() { });
        List<String> parts = new ArrayList<>();
        if (d.containsKey("assignedTo")) {
            parts.add("Assigned to " + d.get("assignedTo")
                    + (d.containsKey("previouslyAssignedTo") ? " (was " + d.get("previouslyAssignedTo") + ")" : ""));
        }
        if (d.containsKey("mergedInto")) {
            parts.add("Merged into " + d.get("mergedInto"));
        }
        if (d.containsKey("sentTo")) {
            parts.add("Sent to " + d.get("sentTo"));
        }
        if (d.containsKey("deadlineMovedByMinutes")) {
            parts.add("Resolution deadline moved by " + d.get("deadlineMovedByMinutes") + " minutes");
        }
        return parts.isEmpty() ? null : String.join("; ", parts) + ".";
    }

    /** Throws "not found" unless the user may see the complaint; for page controllers and services that change it. */
    public Complaint requireVisible(Long id, AppUserDetails user) {
        return visible(id, user);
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
                liveStatus(c), labelOf(liveStatus(c)), c.getCreatedAt(), c.getResolutionDueAt(), timeline,
                photos);
    }

    /** Active categories, for the filing form. */
    public List<CategoryOption> categoryOptions() {
        return categories.findAllWithDepartment().stream().filter(c -> c.isActive())
                .map(c -> new CategoryOption(c.getId(), c.getName(), c.getDepartment().getId(),
                        c.getDepartment().getName())).toList();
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
