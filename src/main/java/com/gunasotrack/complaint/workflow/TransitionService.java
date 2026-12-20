package com.gunasotrack.complaint.workflow;

import com.gunasotrack.complaint.duplicate.PriorityBoost;
import com.gunasotrack.notification.ComplaintNotifications;
import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.complaint.ComplaintQueryService;
import com.gunasotrack.complaint.ComplaintRepository;
import com.gunasotrack.complaint.ComplaintSlaReader;
import com.gunasotrack.complaint.access.ComplaintAccessPolicy;
import com.gunasotrack.complaint.api.WorkflowDtos.ActionOption;
import com.gunasotrack.complaint.api.WorkflowDtos.AllowedActions;
import com.gunasotrack.complaint.api.WorkflowDtos.AssigneeOption;
import com.gunasotrack.complaint.api.WorkflowDtos.TransitionRequest;
import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.complaint.history.ComplaintHistory;
import com.gunasotrack.complaint.history.ComplaintHistoryRepository;
import com.gunasotrack.complaint.workflow.ComplaintStateMachine.Rule;
import com.gunasotrack.organisation.AssignmentRole;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.sla.SlaCalculator;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import com.gunasotrack.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Changes a complaint's status. One transition is one transaction (design §4):
 * <ol>
 *   <li>load and lock the complaint the user may see (otherwise 404), and check it hasn't changed since they
 *       looked ({@code version}, otherwise 409);</li>
 *   <li>ask the access policy how the user relates to it, and the state machine whether that allows the action
 *       now (403, 409 or 400 if not);</li>
 *   <li>check the rules that need the database (assignee, main complaint);</li>
 *   <li>apply the change, write a history row, and close merged complaints when their main one closes.</li>
 * </ol>
 * Notifications (Phase 7) will be sent after commit from here too.
 */
@Service
public class TransitionService {

    private final ComplaintRepository complaints;
    private final ComplaintQueryService queries;
    private final ComplaintHistoryRepository history;
    private final UserRepository users;
    private final StaffAssignmentRepository assignments;
    private final ComplaintAccessPolicy access;
    private final SlaCalculator sla;
    private final ComplaintSlaReader slaReader;
    private final JsonMapper json;
    private final Clock clock;
    private final ComplaintNotifications notifications;
    private final PriorityBoost priorityBoost;

    public TransitionService(ComplaintRepository complaints, ComplaintQueryService queries,
                             ComplaintHistoryRepository history, UserRepository users,
                             StaffAssignmentRepository assignments, ComplaintAccessPolicy access, SlaCalculator sla,
                             ComplaintSlaReader slaReader, JsonMapper json, Clock clock,
                             ComplaintNotifications notifications, PriorityBoost priorityBoost) {
        this.complaints = complaints;
        this.queries = queries;
        this.history = history;
        this.users = users;
        this.assignments = assignments;
        this.access = access;
        this.sla = sla;
        this.slaReader = slaReader;
        this.json = json;
        this.clock = clock;
        this.notifications = notifications;
        this.priorityBoost = priorityBoost;
    }

    @Transactional
    public void apply(Long complaintId, TransitionRequest request, AppUserDetails user) {
        // Locked until the transaction ends, so two people acting at once are handled one after the other.
        Complaint complaint = complaints.findForUpdate(complaintId).filter(c -> access.canView(user, c))
                .orElseThrow(() -> new NotFoundException("Complaint not found."));
        if (request.version() != complaint.getVersion()) {
            throw new ConflictException("Someone else changed this complaint while you were looking at it. "
                    + "Reload the page to see what changed, then try again.");
        }
        ComplaintAction action = request.action();
        Set<Actor> actors = access.actorsFor(user, complaint);
        Rule rule = ComplaintStateMachine.check(action, ComplaintSnapshot.of(complaint), actors, request.note());

        Instant now = clock.instant();
        ComplaintStatus from = complaint.getStatus();
        Map<String, Object> details = new LinkedHashMap<>();
        switch (action) {
            case ACCEPT_AND_ASSIGN -> {
                User staff = fieldStaffFor(complaint, request.assigneeId());
                complaint.assignTo(staff, null, now);
                details.put("assignedTo", staff.getFullName());
            }
            case REASSIGN -> {
                User staff = fieldStaffFor(complaint, request.assigneeId());
                User previous = complaint.getAssignedStaff();
                if (previous != null && previous.getId().equals(staff.getId())) {
                    throw new BusinessException(staff.getFullName() + " is already assigned. Choose someone else.");
                }
                complaint.assignTo(staff, null, now);
                details.put("assignedTo", staff.getFullName());
                if (previous != null) {
                    details.put("previouslyAssignedTo", previous.getFullName());
                }
            }
            case REJECT -> complaint.reject(now);
            case MARK_DUPLICATE -> {
                Complaint parent = mainComplaintFor(complaint, request.parentTicketNo(), user);
                complaint.mergeInto(parent, now);
                details.put("mergedInto", parent.getTicketNo());
            }
            case START_WORK -> complaint.startWork(now);
            case PUT_ON_HOLD -> complaint.putOnHold(now);
            case RESUME -> {
                Duration onHold = sla.timeOnHold(complaint.getSlaRule(), complaint.getPausedAt(), now);
                complaint.resume(onHold, sla.extend(complaint.getSlaRule(), complaint.getResolutionDueAt(), onHold), now);
                if (onHold.toMinutes() > 0) {
                    details.put("deadlineMovedByMinutes", onHold.toMinutes());
                }
            }
            case REQUEST_RESOLUTION -> complaint.requestResolution(now);
            case RESOLVE -> complaint.resolve(now);
            case CONFIRM -> complaint.close(now);
            case REOPEN -> {
                // Design D3: the first reopen goes back to the ward officer, the second to the department head.
                boolean lastReopen = complaint.getReopenCount() + 1 == ComplaintStateMachine.MAX_REOPENS;
                User head = lastReopen ? headOf(complaint) : null;
                complaint.reopen(sla.deadlines(complaint.getSlaRule(), now), head, now);
                if (head != null) {
                    details.put("sentTo", head.getFullName());
                }
            }
            case APPEAL -> {
                // Design D4: an appeal goes to the department head, with a new SLA cycle.
                User head = headOf(complaint);
                complaint.appeal(sla.deadlines(complaint.getSlaRule(), now), head, now);
                if (head != null) {
                    details.put("sentTo", head.getFullName());
                }
            }
            // FILE, ESCALATE and PRIORITY_BOOST aren't transitions; the system's own actions fail the check above.
            case FILE, AUTO_CLOSE, PARENT_CLOSED, ESCALATE, PRIORITY_BOOST ->
                    throw new IllegalStateException(action + " reached apply()");
        }

        // Keep the stored SLA status in step with the clock (for example back to "on track" in a new cycle).
        slaReader.read(complaint, now).ifPresent(reading -> complaint.recordSlaStatus(reading.status()));

        User actor = users.getReferenceById(user.getId());
        history.save(new ComplaintHistory(complaint, actor, action, from, rule.to(), blankToNull(request.note()),
                details.isEmpty() ? null : json.writeValueAsString(details), now));
        notifications.transition(complaint, action, blankToNull(request.note()), user.getId());
        if (action == ComplaintAction.MARK_DUPLICATE) {
            // One more person now reports the main complaint (brief §9). Lock it, as following does.
            complaints.findForUpdate(complaint.getParent().getId())
                    .ifPresent(parent -> priorityBoost.applyIfDue(parent, now));
        }
        if (complaint.getStatus() == ComplaintStatus.CLOSED) {
            closeMergedInto(complaint, now);
        }
    }

    /**
     * The system's AUTO_CLOSE (brief §7): a resolved complaint the citizen neither confirmed nor reopened before
     * {@code resolvedBefore}. Its own transaction, with the row locked and the condition checked again, so a
     * citizen confirming at the same moment and a second run of the job are both harmless.
     *
     * @return false if there was nothing to do (already closed, reopened, or not old enough)
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean autoClose(Long complaintId, Instant resolvedBefore, String note) {
        Complaint complaint = complaints.findForUpdate(complaintId).orElse(null);
        if (complaint == null || complaint.getStatus() != ComplaintStatus.RESOLVED
                || !complaint.getResolvedAt().isBefore(resolvedBefore)) {
            return false;
        }
        Rule rule = ComplaintStateMachine.check(ComplaintAction.AUTO_CLOSE, ComplaintSnapshot.of(complaint),
                Set.of(Actor.SYSTEM), null);
        Instant now = clock.instant();
        complaint.close(now);
        history.save(new ComplaintHistory(complaint, null, ComplaintAction.AUTO_CLOSE, ComplaintStatus.RESOLVED,
                rule.to(), note, now));
        notifications.transition(complaint, ComplaintAction.AUTO_CLOSE, null, null);
        closeMergedInto(complaint, now);
        return true;
    }

    /** The buttons for the complaint page: what this user may do now, and who a complaint can be assigned to. */
    @Transactional(readOnly = true)
    public AllowedActions allowedActions(Long complaintId, AppUserDetails user) {
        Complaint complaint = queries.requireVisible(complaintId, user);
        Set<Actor> actors = access.actorsFor(user, complaint);
        List<ActionOption> actions = ComplaintStateMachine.allowed(ComplaintSnapshot.of(complaint), actors).stream()
                .map(rule -> new ActionOption(rule.action(), rule.action().getButtonLabel(), rule.note(),
                        needsAssignee(rule.action()), rule.action() == ComplaintAction.MARK_DUPLICATE))
                .toList();
        List<AssigneeOption> assignees = actions.stream().anyMatch(ActionOption::needsAssignee)
                ? assignments.findActiveFieldStaff(complaint.getWard().getId(), complaint.getDepartment().getId())
                        .stream().map(a -> new AssigneeOption(a.getUser().getId(), a.getUser().getFullName()))
                        .toList()
                : List.of();
        boolean canComment = !actors.isEmpty();
        return new AllowedActions(complaint.getVersion(), actions, assignees, canComment,
                canComment && user.getRole() != Role.CITIZEN);
    }

    /**
     * Design D8: complaints merged into this one close with it, in the same transaction. The state machine
     * checks this too, with the SYSTEM actor.
     */
    private void closeMergedInto(Complaint parent, Instant now) {
        for (Complaint child : complaints.findMergedInto(parent.getId())) {
            Rule rule = ComplaintStateMachine.check(ComplaintAction.PARENT_CLOSED, ComplaintSnapshot.of(child),
                    Set.of(Actor.SYSTEM), null);
            child.close(now);
            history.save(new ComplaintHistory(child, null, ComplaintAction.PARENT_CLOSED, ComplaintStatus.MERGED,
                    rule.to(), "Closed together with " + parent.getTicketNo() + ".", now));
        }
    }

    /** The assignee must be active field staff of the complaint's ward and department. */
    private User fieldStaffFor(Complaint complaint, Long assigneeId) {
        if (assigneeId == null) {
            throw new BusinessException("Choose who will do the work.");
        }
        return users.findById(assigneeId)
                .filter(u -> u.isActive() && u.getRole() == Role.FIELD_STAFF)
                .filter(u -> assignments.existsByUserIdAndWardIdAndDepartmentIdAndRoleAndActiveTrue(u.getId(),
                        complaint.getWard().getId(), complaint.getDepartment().getId(), AssignmentRole.FIELD_STAFF))
                .orElseThrow(() -> new BusinessException(
                        "Choose a field staff member who works for this department in this ward."));
    }

    /**
     * The complaint this one duplicates: one the user can see, not itself, in the same category, and still open
     * (not closed, rejected, or itself merged into another).
     */
    private Complaint mainComplaintFor(Complaint complaint, String ticketNo, AppUserDetails user) {
        if (ticketNo == null || ticketNo.isBlank()) {
            throw new BusinessException("Give the ticket number of the main complaint.");
        }
        Complaint parent = complaints.findByTicketNo(ticketNo.strip().toUpperCase(Locale.ROOT))
                .filter(p -> access.canView(user, p))
                .orElseThrow(() -> new NotFoundException("No complaint you can see has that ticket number."));
        if (Objects.equals(parent.getId(), complaint.getId())) {
            throw new BusinessException("A complaint can't be a duplicate of itself.");
        }
        if (!parent.getCategory().getId().equals(complaint.getCategory().getId())) {
            throw new BusinessException("The main complaint must be in the same category ("
                    + complaint.getCategory().getName() + ").");
        }
        if (!parent.isOpen()) {
            throw new BusinessException("The main complaint is " + parent.getStatus().getLabel().toLowerCase(Locale.ROOT)
                    + ". Choose one that is still open.");
        }
        return parent;
    }

    private User headOf(Complaint complaint) {
        return assignments.findActiveHead(complaint.getDepartment().getId())
                .map(StaffAssignment::getUser).filter(User::isActive).orElse(null);
    }

    private static boolean needsAssignee(ComplaintAction action) {
        return action == ComplaintAction.ACCEPT_AND_ASSIGN || action == ComplaintAction.REASSIGN;
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
