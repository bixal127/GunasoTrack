package com.gunasotrack.user.api;

import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.user.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Me", description = "The signed-in user")
@RestController
@RequestMapping("/api/v1")
public class MeApiController {

    private final UserService userService;

    public MeApiController(UserService userService) {
        this.userService = userService;
    }

    @Operation(summary = "Who is signed in: name, role, ward and department")
    @GetMapping("/me")
    public MeResponse me(@AuthenticationPrincipal AppUserDetails principal) {
        return userService.me(principal.getId());
    }
}
