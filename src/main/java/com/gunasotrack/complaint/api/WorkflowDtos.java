package com.gunasotrack.complaint.api;

import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.workflow.ComplaintStateMachine.Note;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** Request and response bodies for acting on a complaint: transitions and comments. */
public final class WorkflowDtos {

    private WorkflowDtos() {
    }

    /**
     * {@code POST /api/v1/complaints/{id}/transitions}. {@code version} is the complaint's version the user was
     * looking at: if someone changed it since, the request gets 409 instead of overwriting their change.
     */
    public record TransitionRequest(
            @NotNull(message = "Choose an action.") ComplaintAction action,
            @Size(max = 1000, message = "Use at most 1000 characters.") String note,
            Long assigneeId,
            @Size(max = 20) String parentTicketNo,
            @NotNull(message = "The complaint's version is missing.") Long version) {
    }

    /**
     * What the user may do now: drives the buttons on the complaint page. {@code canComment} is false for admins
     * and the auditor (they read only); {@code canWriteInternal} is true for staff taking part.
     */
    public record AllowedActions(long version, List<ActionOption> actions, List<AssigneeOption> assignees,
                                 boolean canComment, boolean canWriteInternal) {
    }

    /**
     * One button. {@code note} says whether a reason is asked for; {@code needsAssignee} and {@code needsParent}
     * whether a field staff member or a main complaint (by ticket number) has to be chosen.
     */
    public record ActionOption(ComplaintAction action, String label, Note note, boolean needsAssignee,
                               boolean needsParent) {
    }

    public record AssigneeOption(Long id, String name) {
    }

    /**
     * {@code internal} may be left out (citizens' forms don't have it), which means a normal comment. It is a
     * {@code Boolean}, not a {@code boolean}: Jackson 3 refuses a missing value for a primitive.
     */
    public record CommentRequest(
            @NotBlank(message = "Write a comment.")
            @Size(max = 2000, message = "Use at most 2000 characters.") String body,
            Boolean internal) {

        public boolean isInternalNote() {
            return Boolean.TRUE.equals(internal);
        }
    }

    /**
     * {@code authorName} is the real name for staff viewers. Citizens see "You" or "Municipality staff", because
     * citizens never see staff names.
     */
    public record CommentResponse(Long id, String authorName, String body, boolean internal, Instant createdAt) {
    }
}
