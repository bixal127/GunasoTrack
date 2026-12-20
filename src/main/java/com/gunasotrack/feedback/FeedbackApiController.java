package com.gunasotrack.feedback;

import com.gunasotrack.feedback.FeedbackDtos.FeedbackRequest;
import com.gunasotrack.feedback.FeedbackDtos.FeedbackView;
import com.gunasotrack.security.AppUserDetails;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FeedbackApiController {

    private final FeedbackService feedback;

    public FeedbackApiController(FeedbackService feedback) {
        this.feedback = feedback;
    }

    /** 404 if the user can't see the complaint, 403 if not its reporter, 409 if not closed or already rated. */
    @PostMapping("/api/v1/complaints/{id}/feedback")
    @ResponseStatus(HttpStatus.CREATED)
    public FeedbackView give(@PathVariable Long id, @Valid @RequestBody FeedbackRequest request,
                             @AuthenticationPrincipal AppUserDetails user) {
        return feedback.give(id, request, user);
    }
}
