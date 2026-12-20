package com.gunasotrack.complaint.duplicate;

import com.gunasotrack.complaint.ComplaintQueryService;
import com.gunasotrack.complaint.api.ComplaintDtos.ComplaintDetail;
import com.gunasotrack.complaint.api.WorkflowDtos.TransitionRequest;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.duplicate.DuplicateDtos.FollowResponse;
import com.gunasotrack.complaint.duplicate.DuplicateDtos.FollowedComplaint;
import com.gunasotrack.complaint.duplicate.DuplicateDtos.MergeRequest;
import com.gunasotrack.complaint.duplicate.DuplicateDtos.SimilarComplaint;
import com.gunasotrack.complaint.workflow.TransitionService;
import com.gunasotrack.security.AppUserDetails;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Similar complaints, following, and the merge shortcut (brief §9). */
@RestController
@RequestMapping("/api/v1/complaints")
public class DuplicateApiController {

    private final DuplicateService duplicates;
    private final TransitionService transitions;
    private final ComplaintQueryService queries;

    public DuplicateApiController(DuplicateService duplicates, TransitionService transitions,
                                  ComplaintQueryService queries) {
        this.duplicates = duplicates;
        this.transitions = transitions;
        this.queries = queries;
    }

    /** Called by the filing form while the citizen types. */
    @GetMapping("/similar")
    @PreAuthorize("hasRole('CITIZEN')")
    public List<SimilarComplaint> similar(@RequestParam(required = false) Long categoryId,
                                          @RequestParam(required = false) Long wardId,
                                          @RequestParam(required = false) String q,
                                          @AuthenticationPrincipal AppUserDetails user) {
        return duplicates.similar(categoryId, wardId, q, user.getId());
    }

    /** "This is my problem too". The same request twice gives the same answer. */
    @PostMapping("/{id}/follow")
    @PreAuthorize("hasRole('CITIZEN')")
    public FollowResponse follow(@PathVariable Long id, @AuthenticationPrincipal AppUserDetails user) {
        return duplicates.follow(id, user.getId());
    }

    @GetMapping("/following")
    @PreAuthorize("hasRole('CITIZEN')")
    public List<FollowedComplaint> following(@AuthenticationPrincipal AppUserDetails user) {
        return duplicates.following(user.getId());
    }

    /** Shortcut for the MARK_DUPLICATE transition: the same checks, history and notifications. */
    @PostMapping("/{id}/merge")
    @PreAuthorize("hasAnyRole('WARD_OFFICER', 'DEPARTMENT_HEAD')")
    public ComplaintDetail merge(@PathVariable Long id, @Valid @RequestBody MergeRequest request,
                                 @AuthenticationPrincipal AppUserDetails user) {
        transitions.apply(id, new TransitionRequest(ComplaintAction.MARK_DUPLICATE, request.note(), null,
                request.parentTicketNo(), request.version()), user);
        return queries.detail(id, user);
    }
}
