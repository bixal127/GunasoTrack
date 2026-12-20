package com.gunasotrack.complaint.api;

import com.gunasotrack.complaint.ComplaintQueryService;
import com.gunasotrack.complaint.api.ComplaintDtos.ComplaintDetail;
import com.gunasotrack.complaint.api.ComplaintDtos.TimelineEntry;
import com.gunasotrack.complaint.api.WorkflowDtos.AllowedActions;
import com.gunasotrack.complaint.api.WorkflowDtos.CommentRequest;
import com.gunasotrack.complaint.api.WorkflowDtos.CommentResponse;
import com.gunasotrack.complaint.api.WorkflowDtos.TransitionRequest;
import com.gunasotrack.complaint.comment.CommentService;
import com.gunasotrack.complaint.workflow.TransitionService;
import com.gunasotrack.security.AppUserDetails;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Acting on one complaint: status changes and comments. Who may do what is decided per complaint by the access
 * policy and the state machine, not by URL rules: 404 if the user may not see it, 403 if they may see it but not
 * act, 409 for a move the current status doesn't allow or a stale version (design D1).
 */
@RestController
@RequestMapping("/api/v1/complaints/{id}")
public class ComplaintWorkflowApiController {

    private final TransitionService transitions;
    private final CommentService comments;
    private final ComplaintQueryService queries;

    public ComplaintWorkflowApiController(TransitionService transitions, CommentService comments,
                                          ComplaintQueryService queries) {
        this.transitions = transitions;
        this.comments = comments;
        this.queries = queries;
    }

    /** Applies the action and returns the complaint as it is now. */
    @PostMapping("/transitions")
    public ComplaintDetail transition(@PathVariable Long id, @Valid @RequestBody TransitionRequest request,
                                      @AuthenticationPrincipal AppUserDetails user) {
        transitions.apply(id, request, user);
        return queries.detail(id, user);
    }

    @GetMapping("/allowed-actions")
    public AllowedActions allowedActions(@PathVariable Long id, @AuthenticationPrincipal AppUserDetails user) {
        return transitions.allowedActions(id, user);
    }

    /** The history on its own (it is also part of the complaint). Citizens get the cleaned-up version. */
    @GetMapping("/history")
    public List<TimelineEntry> history(@PathVariable Long id, @AuthenticationPrincipal AppUserDetails user) {
        return queries.detail(id, user).timeline();
    }

    @GetMapping("/comments")
    public List<CommentResponse> comments(@PathVariable Long id, @AuthenticationPrincipal AppUserDetails user) {
        return comments.list(id, user);
    }

    @PostMapping("/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentResponse addComment(@PathVariable Long id, @Valid @RequestBody CommentRequest request,
                                      @AuthenticationPrincipal AppUserDetails user) {
        return comments.add(id, request, user);
    }
}
