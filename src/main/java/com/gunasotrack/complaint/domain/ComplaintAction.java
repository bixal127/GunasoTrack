package com.gunasotrack.complaint.domain;

/**
 * What can happen to a complaint. The state machine ({@code ComplaintStateMachine}) says when, and by whom.
 * FILE is the first history entry; AUTO_CLOSE, PARENT_CLOSED, ESCALATE and PRIORITY_BOOST are done by the system
 * only.
 * {@code label} is how the history shows it, {@code buttonLabel} how the complaint page offers it.
 */
public enum ComplaintAction {
    FILE("Complaint filed", null),
    ACCEPT_AND_ASSIGN("Accepted and assigned", "Accept and assign"),
    REJECT("Rejected", "Reject"),
    MARK_DUPLICATE("Marked as a duplicate", "Mark as duplicate"),
    START_WORK("Work started", "Start work"),
    REASSIGN("Reassigned", "Reassign"),
    PUT_ON_HOLD("Put on hold", "Put on hold"),
    RESUME("Work resumed", "Resume work"),
    REQUEST_RESOLUTION("Asked to be marked resolved", "Ask the officer to mark it resolved"),
    RESOLVE("Resolved", "Mark resolved"),
    CONFIRM("Fix confirmed by the citizen", "Confirm it is fixed"),
    REOPEN("Reopened by the citizen", "It is not fixed: reopen"),
    APPEAL("Rejection appealed", "Appeal the rejection"),
    AUTO_CLOSE("Closed automatically", null),
    PARENT_CLOSED("Closed with the main complaint", null),
    // Not a status change: the scheduler records it when a deadline is at risk or missed (Phase 6).
    ESCALATE("Escalated", null),
    // Not a status change either: five or more people report the same problem (Phase 8).
    PRIORITY_BOOST("Priority raised", null);

    private final String label;
    private final String buttonLabel;

    ComplaintAction(String label, String buttonLabel) {
        this.label = label;
        this.buttonLabel = buttonLabel;
    }

    public String getLabel() {
        return label;
    }

    public String getButtonLabel() {
        return buttonLabel;
    }
}
