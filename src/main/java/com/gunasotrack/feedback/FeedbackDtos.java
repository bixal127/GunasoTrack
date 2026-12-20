package com.gunasotrack.feedback;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class FeedbackDtos {

    private FeedbackDtos() {
    }

    /** Boxed Integer: a missing rating must be a validation error, not 0 (see Phase 4's Boolean lesson). */
    public record FeedbackRequest(
            @NotNull(message = "Choose a rating from 1 to 5.")
            @Min(value = 1, message = "Choose a rating from 1 to 5.")
            @Max(value = 5, message = "Choose a rating from 1 to 5.") Integer rating,
            @Size(max = 1000, message = "Use at most 1000 characters.") String comment) {
    }

    public record FeedbackView(int rating, String comment, Instant createdAt) {

        public static FeedbackView of(Feedback f) {
            return new FeedbackView(f.getRating(), f.getComment(), f.getCreatedAt());
        }
    }
}
