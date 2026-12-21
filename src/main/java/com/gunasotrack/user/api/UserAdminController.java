package com.gunasotrack.user.api;

import com.gunasotrack.common.web.PageResponse;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.UserAdminService;
import com.gunasotrack.user.api.UserAdminDtos.UserCreateRequest;
import com.gunasotrack.user.api.UserAdminDtos.UserResponse;
import com.gunasotrack.user.api.UserAdminDtos.UserUpdateRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@Tag(name = "Admin: users", description = "Staff and citizen accounts (ADMIN; AUDITOR may read)")
@RestController
@RequestMapping("/api/v1/admin/users")
@PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
public class UserAdminController {

    private final UserAdminService userAdmin;

    public UserAdminController(UserAdminService userAdmin) {
        this.userAdmin = userAdmin;
    }

    @Operation(summary = "Search users by role, name or email")
    @GetMapping
    public PageResponse<UserResponse> search(@RequestParam(required = false) Role role,
                                             @RequestParam(required = false) String q,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        return userAdmin.search(role, q, page, size);
    }

    @Operation(summary = "One user")
    @GetMapping("/{id}")
    public UserResponse get(@PathVariable Long id) {
        return userAdmin.get(id);
    }

    @Operation(summary = "Create a staff, admin or auditor account (citizens register themselves)")
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<UserResponse> create(@Valid @RequestBody UserCreateRequest request) {
        UserResponse created = userAdmin.create(request);
        return ResponseEntity.created(URI.create("/api/v1/admin/users/" + created.id())).body(created);
    }

    @Operation(summary = "Change a user's role, details or active flag")
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse update(@PathVariable Long id, @Valid @RequestBody UserUpdateRequest request,
                               @AuthenticationPrincipal AppUserDetails admin) {
        return userAdmin.update(id, request, admin.getId());
    }
}
