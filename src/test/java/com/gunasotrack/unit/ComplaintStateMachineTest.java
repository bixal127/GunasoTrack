package com.gunasotrack.unit;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.common.error.ForbiddenException;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.complaint.workflow.Actor;
import com.gunasotrack.complaint.workflow.ComplaintSnapshot;
import com.gunasotrack.complaint.workflow.ComplaintStateMachine;
import com.gunasotrack.complaint.workflow.ComplaintStateMachine.Rule;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static com.gunasotrack.complaint.domain.ComplaintAction.*;
import static com.gunasotrack.complaint.domain.ComplaintStatus.*;
import static com.gunasotrack.complaint.workflow.Actor.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The lifecycle table against the diagram in the design document (§4), written out separately here. */
class ComplaintStateMachineTest {

    /** Every arrow of the diagram: from, action, to, and one actor who may take it. */
    private record Edge(ComplaintStatus from, ComplaintAction action, ComplaintStatus to, Actor who) {
    }

    private static final List<Edge> DIAGRAM = List.of(
            new Edge(NEW, ACCEPT_AND_ASSIGN, ASSIGNED, WARD_OFFICER),
            new Edge(NEW, REJECT, REJECTED, DEPARTMENT_HEAD),
            new Edge(NEW, MARK_DUPLICATE, MERGED, WARD_OFFICER),
            new Edge(ASSIGNED, START_WORK, IN_PROGRESS, ASSIGNED_STAFF),
            new Edge(ASSIGNED, REASSIGN, ASSIGNED, WARD_OFFICER),
            new Edge(ASSIGNED, MARK_DUPLICATE, MERGED, DEPARTMENT_HEAD),
            new Edge(IN_PROGRESS, REASSIGN, ASSIGNED, DEPARTMENT_HEAD),
            new Edge(IN_PROGRESS, PUT_ON_HOLD, ON_HOLD, WARD_OFFICER),
            new Edge(ON_HOLD, RESUME, IN_PROGRESS, WARD_OFFICER),
            new Edge(IN_PROGRESS, REQUEST_RESOLUTION, IN_PROGRESS, ASSIGNED_STAFF),
            new Edge(IN_PROGRESS, RESOLVE, RESOLVED, WARD_OFFICER),
            new Edge(RESOLVED, CONFIRM, CLOSED, OWNER),
            new Edge(RESOLVED, AUTO_CLOSE, CLOSED, SYSTEM),
            new Edge(RESOLVED, REOPEN, REOPENED, OWNER),
            new Edge(REOPENED, ACCEPT_AND_ASSIGN, ASSIGNED, DEPARTMENT_HEAD),
            new Edge(REJECTED, APPEAL, NEW, OWNER),
            new Edge(MERGED, PARENT_CLOSED, CLOSED, SYSTEM));

    @Test
    void everyArrowOfTheDiagramIsAllowedAndLeadsToTheRightStatus() {
        for (Edge edge : DIAGRAM) {
            Rule rule = ComplaintStateMachine.check(edge.action(), snapshot(edge.from()), Set.of(edge.who()), "reason");
            assertThat(rule.to()).as(edge.toString()).isEqualTo(edge.to());
        }
    }

    @Test
    void everyMoveThatIsNotInTheDiagramIsAConflict() {
        int refused = 0;
        for (ComplaintStatus from : ComplaintStatus.values()) {
            for (ComplaintAction action : ComplaintAction.values()) {
                if (action == FILE || action == ESCALATE || action == PRIORITY_BOOST || inDiagram(from, action)) {
                    continue;
                }
                // Someone who would be allowed this action in the right status, so the status is what's refused.
                Set<Actor> allowedActor = ComplaintStateMachine.ruleFor(action).who();
                assertThatThrownBy(() -> ComplaintStateMachine.check(action, snapshot(from), allowedActor, "reason"))
                        .as(from + " + " + action).isInstanceOf(ConflictException.class)
                        .hasMessageContaining("is not allowed");
                refused++;
            }
        }
        // 9 statuses x 14 actions (not FILE, ESCALATE or PRIORITY_BOOST: history entries only), minus the 17 arrows.
        assertThat(refused).isEqualTo(9 * 14 - DIAGRAM.size());
    }

    @Test
    void closedIsFinal() {
        assertThat(ComplaintStateMachine.allowed(snapshot(CLOSED), EnumSet.allOf(Actor.class))).isEmpty();
    }

    @Test
    void someoneWithNoPartInTheComplaintIsForbiddenBeforeTheStatusIsConsidered() {
        // Design D1: 403 when you may see it but not act. An admin or auditor has no actor role at all.
        assertThatThrownBy(() -> ComplaintStateMachine.check(RESOLVE, snapshot(CLOSED), Set.of(), "done"))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> ComplaintStateMachine.check(REJECT, snapshot(NEW), Set.of(OWNER), "no"))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void fieldStaffCannotResolveButCanAskTheirOfficerTo() {
        // Design D2.
        assertThatThrownBy(() -> ComplaintStateMachine.check(RESOLVE, snapshot(IN_PROGRESS), Set.of(ASSIGNED_STAFF),
                "fixed")).isInstanceOf(ForbiddenException.class);
        assertThat(actions(ComplaintStateMachine.allowed(snapshot(IN_PROGRESS), Set.of(ASSIGNED_STAFF))))
                .containsExactly(REQUEST_RESOLUTION);
    }

    @Test
    void askingForResolutionTwiceIsAConflict() {
        ComplaintSnapshot asked = new ComplaintSnapshot(IN_PROGRESS, 0, false, true);
        assertThatThrownBy(() -> ComplaintStateMachine.check(REQUEST_RESOLUTION, asked, Set.of(ASSIGNED_STAFF), null))
                .isInstanceOf(ConflictException.class);
        assertThat(ComplaintStateMachine.allowed(asked, Set.of(ASSIGNED_STAFF))).isEmpty();
    }

    @Test
    void reasonsAreRequiredWhereTheBriefSaysSo() {
        for (ComplaintAction action : List.of(REJECT, REASSIGN, PUT_ON_HOLD, RESOLVE, REOPEN, APPEAL)) {
            Rule rule = ComplaintStateMachine.ruleFor(action);
            ComplaintStatus from = rule.from().iterator().next();
            assertThatThrownBy(() -> ComplaintStateMachine.check(action, snapshot(from), rule.who(), "  "))
                    .as(action.toString()).isInstanceOf(BusinessException.class);
        }
        assertThatThrownBy(() -> ComplaintStateMachine.check(RESOLVE, snapshot(IN_PROGRESS), Set.of(WARD_OFFICER), null))
                .hasMessage("Describe what was done to fix the problem.");
        // Optional notes may be left out.
        assertThat(ComplaintStateMachine.check(START_WORK, snapshot(ASSIGNED), Set.of(ASSIGNED_STAFF), null).to())
                .isEqualTo(IN_PROGRESS);
    }

    @Test
    void aComplaintCanBeReopenedTwiceAndNoMore() {
        // Design D3.
        for (int reopened = 0; reopened < 2; reopened++) {
            ComplaintSnapshot c = new ComplaintSnapshot(RESOLVED, reopened, false, false);
            assertThat(ComplaintStateMachine.check(REOPEN, c, Set.of(OWNER), "still leaking").to()).isEqualTo(REOPENED);
        }
        ComplaintSnapshot third = new ComplaintSnapshot(RESOLVED, 2, false, false);
        assertThatThrownBy(() -> ComplaintStateMachine.check(REOPEN, third, Set.of(OWNER), "still leaking"))
                .isInstanceOf(ConflictException.class).hasMessageContaining("already been reopened 2 times");
        assertThat(actions(ComplaintStateMachine.allowed(third, Set.of(OWNER)))).containsExactly(CONFIRM);
    }

    @Test
    void aRejectionCanBeAppealedOnce() {
        assertThat(ComplaintStateMachine.check(APPEAL, snapshot(REJECTED), Set.of(OWNER), "it is real").to())
                .isEqualTo(NEW);
        ComplaintSnapshot appealed = new ComplaintSnapshot(REJECTED, 0, true, false);
        assertThatThrownBy(() -> ComplaintStateMachine.check(APPEAL, appealed, Set.of(OWNER), "again"))
                .isInstanceOf(ConflictException.class);
        assertThat(ComplaintStateMachine.allowed(appealed, Set.of(OWNER))).isEmpty();
    }

    @Test
    void theButtonsDependOnStatusAndRole() {
        assertThat(actions(ComplaintStateMachine.allowed(snapshot(NEW), Set.of(WARD_OFFICER))))
                .containsExactly(ACCEPT_AND_ASSIGN, REJECT, MARK_DUPLICATE);
        assertThat(actions(ComplaintStateMachine.allowed(snapshot(RESOLVED), Set.of(OWNER))))
                .containsExactly(CONFIRM, REOPEN);
        assertThat(actions(ComplaintStateMachine.allowed(snapshot(NEW), Set.of(OWNER)))).isEmpty();
        // System actions never appear as buttons for people.
        assertThat(actions(ComplaintStateMachine.allowed(snapshot(RESOLVED),
                EnumSet.complementOf(EnumSet.of(SYSTEM))))).doesNotContain(AUTO_CLOSE);
    }

    @Test
    void filingIsNotATransition() {
        assertThatThrownBy(() -> ComplaintStateMachine.check(FILE, snapshot(NEW), Set.of(OWNER), null))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> ComplaintStateMachine.check(ESCALATE, snapshot(NEW), Set.of(SYSTEM), null))
                .isInstanceOf(BusinessException.class);
    }

    private static boolean inDiagram(ComplaintStatus from, ComplaintAction action) {
        return DIAGRAM.stream().anyMatch(e -> e.from() == from && e.action() == action);
    }

    private static ComplaintSnapshot snapshot(ComplaintStatus status) {
        return new ComplaintSnapshot(status, 0, false, false);
    }

    private static List<ComplaintAction> actions(List<Rule> rules) {
        return rules.stream().map(Rule::action).toList();
    }
}
