package com.gunasotrack.complaint.comment;

import com.gunasotrack.notification.ComplaintNotifications;
import com.gunasotrack.common.error.ForbiddenException;
import com.gunasotrack.complaint.ComplaintQueryService;
import com.gunasotrack.complaint.access.ComplaintAccessPolicy;
import com.gunasotrack.complaint.api.WorkflowDtos.CommentRequest;
import com.gunasotrack.complaint.api.WorkflowDtos.CommentResponse;
import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

/**
 * Comments on a complaint. Anyone who may see the complaint may read its comments, except internal notes, which
 * only staff see. Only people taking part may write: the citizen who filed it and the staff in charge of it.
 * Admins and the auditor read but don't write.
 */
@Service
public class CommentService {

    private final ComplaintQueryService queries;
    private final ComplaintCommentRepository comments;
    private final ComplaintAccessPolicy access;
    private final UserRepository users;
    private final Clock clock;
    private final ComplaintNotifications notifications;

    public CommentService(ComplaintQueryService queries, ComplaintCommentRepository comments,
                          ComplaintAccessPolicy access, UserRepository users, Clock clock,
                          ComplaintNotifications notifications) {
        this.queries = queries;
        this.comments = comments;
        this.access = access;
        this.users = users;
        this.clock = clock;
        this.notifications = notifications;
    }

    @Transactional(readOnly = true)
    public List<CommentResponse> list(Long complaintId, AppUserDetails user) {
        Complaint complaint = queries.requireVisible(complaintId, user);
        boolean staffView = ComplaintAccessPolicy.seesStaffView(user);
        return comments.findForComplaint(complaint.getId()).stream()
                .filter(c -> staffView || !c.isInternal())
                .map(c -> toResponse(c, user, staffView))
                .toList();
    }

    @Transactional
    public CommentResponse add(Long complaintId, CommentRequest request, AppUserDetails user) {
        Complaint complaint = queries.requireVisible(complaintId, user);
        if (access.actorsFor(user, complaint).isEmpty()) {
            throw new ForbiddenException("Only the citizen who filed this complaint and the staff working on it "
                    + "can comment.");
        }
        if (request.isInternalNote() && user.getRole() == Role.CITIZEN) {
            throw new ForbiddenException("Only staff can write internal notes.");
        }
        ComplaintComment saved = comments.save(new ComplaintComment(complaint, users.getReferenceById(user.getId()),
                request.body().strip(), request.isInternalNote(), clock.instant()));
        notifications.commented(complaint, user.getId(), user.getRole() == Role.CITIZEN, saved.isInternal(),
                saved.getBody());
        return toResponse(saved, user, ComplaintAccessPolicy.seesStaffView(user));
    }

    private CommentResponse toResponse(ComplaintComment c, AppUserDetails viewer, boolean staffView) {
        String author;
        if (staffView) {
            author = c.getAuthor().getFullName();
        } else {
            author = c.getAuthor().getId().equals(viewer.getId()) ? "You" : "Municipality staff";
        }
        return new CommentResponse(c.getId(), author, c.getBody(), c.isInternal(), c.getCreatedAt());
    }
}
