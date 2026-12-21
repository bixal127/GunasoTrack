package com.gunasotrack.complaint.api;

import com.gunasotrack.common.web.PageResponse;
import com.gunasotrack.complaint.ComplaintQueryService;
import com.gunasotrack.complaint.ComplaintService;
import com.gunasotrack.complaint.ComplaintService.Filed;
import com.gunasotrack.complaint.api.ComplaintDtos.ComplaintDetail;
import com.gunasotrack.complaint.api.ComplaintDtos.ComplaintSummary;
import com.gunasotrack.complaint.api.ComplaintDtos.FileComplaintRequest;
import com.gunasotrack.complaint.api.ComplaintDtos.FiledResponse;
import com.gunasotrack.security.AppUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.util.List;

@Tag(name = "Complaints", description = "Filing complaints and reading one complaint")
@RestController
@RequestMapping("/api/v1/complaints")
public class ComplaintApiController {

    private final ComplaintService complaintService;
    private final ComplaintQueryService queries;

    public ComplaintApiController(ComplaintService complaintService, ComplaintQueryService queries) {
        this.complaintService = complaintService;
        this.queries = queries;
    }

    /**
     * Multipart request: a "complaint" part (JSON) and up to 5 "photos" parts. Returns 201 with the new complaint,
     * or 200 with the earlier complaint when the same Idempotency-Key was already used (a double submit).
     */
    @Operation(summary = "File a complaint with up to 5 photos (citizen); routed and given SLA deadlines automatically")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('CITIZEN')")
    public ResponseEntity<FiledResponse> file(@Valid @RequestPart("complaint") FileComplaintRequest complaint,
                                              @RequestPart(value = "photos", required = false) List<MultipartFile> photos,
                                              @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                              @AuthenticationPrincipal AppUserDetails user) {
        Filed filed = complaintService.file(complaint, photos, key, user.getId());
        FiledResponse body = new FiledResponse(filed.id(), filed.ticketNo(), filed.repeated(),
                queries.detail(filed.id(), user));
        return filed.repeated()
                ? ResponseEntity.ok(body)
                : ResponseEntity.created(URI.create("/api/v1/complaints/" + filed.id())).body(body);
    }

    @Operation(summary = "The signed-in citizen's own complaints, newest first")
    @GetMapping("/mine")
    @PreAuthorize("hasRole('CITIZEN')")
    public PageResponse<ComplaintSummary> mine(@RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "10") int size,
                                               @AuthenticationPrincipal AppUserDetails user) {
        return queries.mine(user.getId(), page, size);
    }

    @Operation(summary = "One complaint with its timeline, SLA status and photos (404 if you may not see it)")
    @GetMapping("/{id}")
    public ComplaintDetail get(@PathVariable Long id, @AuthenticationPrincipal AppUserDetails user) {
        return queries.detail(id, user);
    }
}
