package com.gunasotrack.complaint.search;

import com.gunasotrack.common.web.PageResponse;
import com.gunasotrack.security.AppUserDetails;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The staff case list (brief §12.1): filters, sorting and paging, limited to the complaints the caller may open.
 * Citizens use /complaints/mine instead.
 */
@RestController
@RequestMapping("/api/v1/complaints")
public class ComplaintSearchApiController {

    private final ComplaintSearchService search;

    public ComplaintSearchApiController(ComplaintSearchService search) {
        this.search = search;
    }

    /** {@code GET /api/v1/complaints?status=&wardId=&departmentId=&categoryId=&priority=&slaStatus=&assignedToMe=
     * &escalated=&from=&to=&q=&page=&size=&sort=NEWEST|OLDEST|DUE_SOONEST|PRIORITY} */
    @GetMapping
    @PreAuthorize("hasAnyRole('FIELD_STAFF', 'WARD_OFFICER', 'DEPARTMENT_HEAD', 'ADMIN', 'AUDITOR')")
    public PageResponse<StaffComplaintRow> list(@ModelAttribute ComplaintListParams params,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "20") int size,
                                                @AuthenticationPrincipal AppUserDetails user) {
        return search.search(params.filter(), params.sortOrDefault(), page, size, user);
    }
}
