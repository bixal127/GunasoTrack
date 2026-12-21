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
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(name = "Duplicates", description = "Similar complaints, following and merging")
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
    @Operation(summary = "Open complaints like the one being typed (same category and ward, shared keywords)")
    @GetMapping("/similar")
    @PreAuthorize("hasRole('CITIZEN')")
    public List<SimilarComplaint> similar(@RequestParam(required = false) Long categoryId,
                                          @RequestParam(required = false) Long wardId,
                                          @RequestParam(required = false) String q,
                                          @AuthenticationPrincipal AppUserDetails user) {
        return duplicates.similar(categoryId, wardId, q, user.getId());
    }

    /** "This is my problem too". The same request twice gives the same answer. */
    @Operation(summary = "Follow a complaint (\"this is my problem too\"); following twice is the same as once")
    @PostMapping("/{id}/follow")
    @PreAuthorize("hasRole('CITIZEN')")
    public FollowResponse follow(@PathVariable Long id, @AuthenticationPrincipal AppUserDetails user) {
        return duplicates.follow(id, user.getId());
    }

    @Operation(summary = "Complaints the signed-in citizen follows")
    @GetMapping("/following")
    @PreAuthorize("hasRole('CITIZEN')")
    public List<FollowedComplaint> following(@AuthenticationPrincipal AppUserDetails user) {
        return duplicates.following(user.getId());
    }

    /** Shortcut for the MARK_DUPLICATE transition: the same checks, history and notifications. */
    @Operation(summary = "Merge this complaint into a main complaint (shortcut for the MARK_DUPLICATE action)")
    @PostMapping("/{id}/merge")
    @PreAuthorize("hasAnyRole('WARD_OFFICER', 'DEPARTMENT_HEAD')")
    public ComplaintDetail merge(@PathVariable Long id, @Valid @RequestBody MergeRequest request,
                                 @AuthenticationPrincipal AppUserDetails user) {
        transitions.apply(id, new TransitionRequest(ComplaintAction.MARK_DUPLICATE, request.note(), null,
                request.parentTicketNo(), request.version()), user);
        return queries.detail(id, user);
    }
}
