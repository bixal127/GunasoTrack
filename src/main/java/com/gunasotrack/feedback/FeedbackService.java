package com.gunasotrack.feedback;

import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.common.error.ForbiddenException;
import com.gunasotrack.complaint.ComplaintQueryService;
import com.gunasotrack.complaint.access.ComplaintAccessPolicy;
import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.complaint.workflow.Actor;
import com.gunasotrack.feedback.FeedbackDtos.FeedbackRequest;
import com.gunasotrack.feedback.FeedbackDtos.FeedbackView;
import com.gunasotrack.notification.ComplaintNotifications;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Citizen feedback (brief §12.3): the reporter rates a CLOSED complaint once, 1 to 5. A low rating (2 or less)
 * goes to the department head. A second rating is 409; the unique key on complaint_id also stops two at once.
 */
@Service
public class FeedbackService {

    public static final int LOW_RATING = 2;

    private final ComplaintQueryService queries;
    private final ComplaintAccessPolicy access;
    private final FeedbackRepository feedback;
    private final UserRepository users;
    private final ComplaintNotifications notifications;
    private final Clock clock;

    public FeedbackService(ComplaintQueryService queries, ComplaintAccessPolicy access, FeedbackRepository feedback,
                           UserRepository users, ComplaintNotifications notifications, Clock clock) {
        this.queries = queries;
        this.access = access;
        this.feedback = feedback;
        this.users = users;
        this.notifications = notifications;
        this.clock = clock;
    }

    @Transactional
    public FeedbackView give(Long complaintId, FeedbackRequest request, AppUserDetails user) {
        Complaint complaint = queries.requireVisible(complaintId, user);
        if (!access.actorsFor(user, complaint).contains(Actor.OWNER)) {
            throw new ForbiddenException("Only the citizen who filed this complaint can rate it.");
        }
        if (complaint.getStatus() != ComplaintStatus.CLOSED) {
            throw new ConflictException("You can rate the service once the complaint is closed.");
        }
        if (feedback.existsByComplaintId(complaintId)) {
            throw new ConflictException("You have already rated this complaint.");
        }
        String comment = request.comment() == null || request.comment().isBlank() ? null : request.comment().strip();
        Feedback saved = feedback.saveAndFlush(new Feedback(complaint, users.getReferenceById(user.getId()),
                request.rating(), comment, clock.instant()));
        if (saved.getRating() <= LOW_RATING) {
            notifications.lowRating(complaint, saved.getRating(), comment);
        }
        return FeedbackView.of(saved);
    }
}
