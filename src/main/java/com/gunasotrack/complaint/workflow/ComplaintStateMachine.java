package com.gunasotrack.complaint.workflow;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.common.error.ForbiddenException;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.domain.ComplaintStatus;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.gunasotrack.complaint.domain.ComplaintAction.*;
import static com.gunasotrack.complaint.domain.ComplaintStatus.*;
import static com.gunasotrack.complaint.workflow.Actor.*;

/**
 * The complaint lifecycle as one table (brief §5.2, design §4): for each action, the statuses it may start from,
 * the status it leads to, who may take it, and whether a written reason is required. Plain Java, no database and
 * no Spring, so every rule is unit-tested directly.
 *
 * <p>Rules that need the database (is the assignee in the right ward? is the parent complaint open?) are checked by
 * {@code TransitionService} after this class has approved the move.
 */
public final class ComplaintStateMachine {

    public static final int MAX_REOPENS = 2;

    /** One row of the table. */
    public record Rule(ComplaintAction action, Set<ComplaintStatus> from, ComplaintStatus to, Set<Actor> who,
                       Note note) {
    }

    /** Whether the user must write something: a reason, or for RESOLVE what was done. */
    public enum Note { NONE, OPTIONAL, REQUIRED }

    private static final Map<ComplaintAction, Rule> RULES = new EnumMap<>(ComplaintAction.class);

    static {
        rule(ACCEPT_AND_ASSIGN, Set.of(NEW, REOPENED), ASSIGNED, Set.of(WARD_OFFICER, DEPARTMENT_HEAD), Note.OPTIONAL);
        rule(REJECT, Set.of(NEW), REJECTED, Set.of(WARD_OFFICER, DEPARTMENT_HEAD), Note.REQUIRED);
        rule(MARK_DUPLICATE, Set.of(NEW, ASSIGNED), MERGED, Set.of(WARD_OFFICER, DEPARTMENT_HEAD), Note.OPTIONAL);
        rule(START_WORK, Set.of(ASSIGNED), IN_PROGRESS, Set.of(ASSIGNED_STAFF, WARD_OFFICER), Note.OPTIONAL);
        rule(REASSIGN, Set.of(ASSIGNED, IN_PROGRESS), ASSIGNED, Set.of(WARD_OFFICER, DEPARTMENT_HEAD), Note.REQUIRED);
        rule(PUT_ON_HOLD, Set.of(IN_PROGRESS), ON_HOLD, Set.of(WARD_OFFICER, DEPARTMENT_HEAD), Note.REQUIRED);
        rule(RESUME, Set.of(ON_HOLD), IN_PROGRESS, Set.of(WARD_OFFICER, DEPARTMENT_HEAD), Note.OPTIONAL);
        // Design D2: field staff can't resolve; they ask their officer to. The status doesn't change.
        rule(REQUEST_RESOLUTION, Set.of(IN_PROGRESS), IN_PROGRESS, Set.of(ASSIGNED_STAFF), Note.OPTIONAL);
        rule(RESOLVE, Set.of(IN_PROGRESS), RESOLVED, Set.of(WARD_OFFICER, DEPARTMENT_HEAD), Note.REQUIRED);
        rule(CONFIRM, Set.of(RESOLVED), CLOSED, Set.of(OWNER), Note.OPTIONAL);
        rule(REOPEN, Set.of(RESOLVED), REOPENED, Set.of(OWNER), Note.REQUIRED);
        rule(APPEAL, Set.of(REJECTED), NEW, Set.of(OWNER), Note.REQUIRED);
        rule(AUTO_CLOSE, Set.of(RESOLVED), CLOSED, Set.of(SYSTEM), Note.NONE);
        rule(PARENT_CLOSED, Set.of(MERGED), CLOSED, Set.of(SYSTEM), Note.NONE);
    }

    private static void rule(ComplaintAction action, Set<ComplaintStatus> from, ComplaintStatus to, Set<Actor> who,
                             Note note) {
        RULES.put(action, new Rule(action, EnumSet.copyOf(from), to, EnumSet.copyOf(who), note));
    }

    private ComplaintStateMachine() {
    }

    public static Rule ruleFor(ComplaintAction action) {
        Rule rule = RULES.get(action);
        if (rule == null) {
            throw new BusinessException(action + " is not something that can be done to a complaint.");
        }
        return rule;
    }

    /**
     * Throws unless {@code actors} may take {@code action} on the complaint now:
     * <ul>
     *   <li>403 ({@link ForbiddenException}) if none of the user's roles for this complaint may take it;</li>
     *   <li>409 ({@link ConflictException}) if the action isn't allowed from the current status, or a limit is
     *       reached (third reopen, second appeal, resolution already requested);</li>
     *   <li>400 ({@link BusinessException}) if a required reason or note is missing.</li>
     * </ul>
     */
    public static Rule check(ComplaintAction action, ComplaintSnapshot complaint, Set<Actor> actors, String note) {
        Rule rule = ruleFor(action);
        if (actors.stream().noneMatch(rule.who()::contains)) {
            throw new ForbiddenException("You can't take the action " + action + " on this complaint.");
        }
        if (!rule.from().contains(complaint.status())) {
            throw new ConflictException("Transition " + complaint.status() + " → " + rule.to() + " is not allowed.");
        }
        String limit = limitReached(action, complaint);
        if (limit != null) {
            throw new ConflictException(limit);
        }
        if (rule.note() == Note.REQUIRED && (note == null || note.isBlank())) {
            throw new BusinessException(action == RESOLVE ? "Describe what was done to fix the problem."
                    : "Give a reason.");
        }
        return rule;
    }

    /** The actions these actors may take now, in table order. Drives the buttons on the complaint page. */
    public static List<Rule> allowed(ComplaintSnapshot complaint, Set<Actor> actors) {
        return RULES.values().stream()
                .filter(rule -> rule.from().contains(complaint.status()))
                .filter(rule -> actors.stream().anyMatch(rule.who()::contains))
                .filter(rule -> limitReached(rule.action(), complaint) == null)
                .toList();
    }

    /** Limits that depend on the complaint's past, not only its status. Null when there is none. */
    private static String limitReached(ComplaintAction action, ComplaintSnapshot complaint) {
        return switch (action) {
            case REOPEN -> complaint.reopenCount() >= MAX_REOPENS
                    ? "This complaint has already been reopened " + MAX_REOPENS + " times. Add a comment instead."
                    : null;
            case APPEAL -> complaint.appealed() ? "A rejection can only be appealed once." : null;
            case REQUEST_RESOLUTION -> complaint.resolutionRequested()
                    ? "You have already asked for this complaint to be marked resolved." : null;
            default -> null;
        };
    }
}
