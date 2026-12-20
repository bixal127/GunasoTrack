package com.gunasotrack.complaint;

import com.gunasotrack.notification.ComplaintNotifications;
import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.common.error.ForbiddenException;
import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.complaint.api.ComplaintDtos.FileComplaintRequest;
import com.gunasotrack.complaint.attachment.AttachmentKind;
import com.gunasotrack.complaint.attachment.AttachmentService;
import com.gunasotrack.complaint.attachment.AttachmentService.Photo;
import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.complaint.history.ComplaintHistory;
import com.gunasotrack.complaint.history.ComplaintHistoryRepository;
import com.gunasotrack.complaint.routing.RoutingService;
import com.gunasotrack.complaint.routing.RoutingService.Route;
import com.gunasotrack.complaint.ticket.TicketNumberService;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.organisation.WardRepository;
import com.gunasotrack.sla.Category;
import com.gunasotrack.sla.CategoryRepository;
import com.gunasotrack.sla.SlaCalculator;
import com.gunasotrack.sla.SlaRule;
import com.gunasotrack.sla.SlaRuleRepository;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import com.gunasotrack.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/** Filing a complaint. Status changes after filing belong to the state machine (Phase 4). */
@Service
public class ComplaintService {

    static final Duration IDEMPOTENCY_WINDOW = Duration.ofHours(24);
    private static final int MAX_KEY_LENGTH = 100;

    private final ComplaintRepository complaints;
    private final ComplaintHistoryRepository history;
    private final IdempotencyKeyRepository idempotencyKeys;
    private final CategoryRepository categories;
    private final WardRepository wards;
    private final SlaRuleRepository slaRules;
    private final UserRepository users;
    private final RoutingService routing;
    private final TicketNumberService tickets;
    private final SlaCalculator slaCalculator;
    private final AttachmentService attachments;
    private final Clock clock;
    private final ZoneId zone;
    private final ComplaintNotifications notifications;

    public ComplaintService(ComplaintRepository complaints, ComplaintHistoryRepository history,
                            IdempotencyKeyRepository idempotencyKeys, CategoryRepository categories,
                            WardRepository wards, SlaRuleRepository slaRules, UserRepository users,
                            RoutingService routing, TicketNumberService tickets, SlaCalculator slaCalculator,
                            AttachmentService attachments, Clock clock, ZoneId zone,
                            ComplaintNotifications notifications) {
        this.complaints = complaints;
        this.history = history;
        this.idempotencyKeys = idempotencyKeys;
        this.categories = categories;
        this.wards = wards;
        this.slaRules = slaRules;
        this.users = users;
        this.routing = routing;
        this.tickets = tickets;
        this.slaCalculator = slaCalculator;
        this.attachments = attachments;
        this.clock = clock;
        this.zone = zone;
        this.notifications = notifications;
    }

    /**
     * Files a complaint in one transaction: ticket number, routing, SLA snapshot and deadlines, the first history
     * entry and the photos. If anything fails, nothing is kept (not even the ticket number or the files).
     *
     * @param idempotencyKey optional; a repeat of the same key by the same citizen within 24 hours returns the
     *                       complaint filed the first time instead of filing a second one.
     */
    @Transactional
    public Filed file(FileComplaintRequest request, List<MultipartFile> files, String idempotencyKey, Long reporterId) {
        Instant now = clock.instant();
        String key = normaliseKey(idempotencyKey);
        if (key != null) {
            Optional<Filed> earlier = earlierResult(key, reporterId, now);
            if (earlier.isPresent()) {
                return earlier.get();
            }
        }

        User reporter = users.findById(reporterId).orElseThrow(() -> new NotFoundException("Account not found."));
        if (reporter.getRole() != Role.CITIZEN) {
            throw new ForbiddenException("Only citizens file complaints.");
        }
        Category category = categories.findById(request.categoryId()).filter(Category::isActive)
                .orElseThrow(() -> new BusinessException("Choose a category from the list."));
        Ward ward = wards.findById(request.wardId()).filter(Ward::isActive)
                .orElseThrow(() -> new BusinessException("Choose a ward from the list."));
        List<Photo> photos = attachments.check(files);

        SlaRule rule = slaRules.findTopByCategoryIdOrderByVersionDesc(category.getId())
                .orElseThrow(() -> new IllegalStateException("Category " + category.getId() + " has no SLA rule"));
        Route route = routing.route(ward, category.getDepartment());
        String ticketNo = tickets.next(LocalDate.ofInstant(now, zone).getYear());

        Complaint complaint = complaints.save(Complaint.file(ticketNo, request.title().strip(),
                request.description().strip(), request.locationText().strip(), ward, category, reporter,
                route.officer(), rule, slaCalculator.deadlines(rule, now), now));
        history.save(new ComplaintHistory(complaint, reporter, ComplaintAction.FILE, null, ComplaintStatus.NEW,
                route.explanation(), now));
        attachments.store(complaint, reporter, photos, AttachmentKind.EVIDENCE, now);
        notifications.filed(complaint);
        if (key != null) {
            // saveAndFlush: if the same key is being filed at this very moment, the primary key stops the second
            // one here and its whole transaction (complaint, ticket number, files) is rolled back.
            idempotencyKeys.saveAndFlush(new IdempotencyKey(key, reporter, complaint, now));
        }
        return new Filed(complaint.getId(), complaint.getTicketNo(), false);
    }

    private Optional<Filed> earlierResult(String key, Long reporterId, Instant now) {
        Optional<IdempotencyKey> found = idempotencyKeys.findWithComplaint(key);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        IdempotencyKey earlier = found.get();
        if (earlier.getCreatedAt().isBefore(now.minus(IDEMPOTENCY_WINDOW))) {
            idempotencyKeys.delete(earlier);   // expired: the key may be used again
            idempotencyKeys.flush();
            return Optional.empty();
        }
        if (!earlier.getUser().getId().equals(reporterId)) {
            throw new ConflictException("This request key has already been used. Reload the page and try again.");
        }
        Complaint complaint = earlier.getComplaint();
        return Optional.of(new Filed(complaint.getId(), complaint.getTicketNo(), true));
    }

    private static String normaliseKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.strip();
        if (trimmed.length() > MAX_KEY_LENGTH) {
            throw new BusinessException("The Idempotency-Key header can be at most " + MAX_KEY_LENGTH + " characters.");
        }
        return trimmed;
    }

    /** {@code repeated} is true when an earlier request with the same key had already filed it. */
    public record Filed(Long id, String ticketNo, boolean repeated) {
    }
}
