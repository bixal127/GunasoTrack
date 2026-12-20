package com.gunasotrack.common.error;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * An upload over the server's size limit is refused while Spring reads the request, before it knows which
 * controller it was for. {@link ApiExceptionHandler} only handles errors from REST controllers, so without this
 * class the client would get a bare 413 with no explanation. Uploads only go to the API, so the answer is JSON.
 */
@ControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class UploadLimitHandler {

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ProblemDetail> tooLarge(MaxUploadSizeExceededException e) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(ApiExceptionHandler.problem(HttpStatus.CONTENT_TOO_LARGE, "File too large",
                        "Each photo can be at most 5 MB."));
    }
}
