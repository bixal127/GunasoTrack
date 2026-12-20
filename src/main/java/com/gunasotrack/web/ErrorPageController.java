package com.gunasotrack.web;

import com.gunasotrack.common.error.ApiExceptionHandler;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

/**
 * Handles errors that happen outside controllers: unknown URLs, Spring Security's 401/403, uploads that are too
 * large. API paths get a ProblemDetail; everything else gets one of the error pages.
 */
@Controller
public class ErrorPageController implements ErrorController {

    @RequestMapping("/error")
    public Object error(HttpServletRequest request) {
        HttpStatus status = statusOf(request);
        String uri = (String) request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);

        if (uri != null && uri.startsWith(request.getContextPath() + "/api/")) {
            ProblemDetail problem = ApiExceptionHandler.problem(status, status.getReasonPhrase(), apiDetail(status));
            problem.setInstance(java.net.URI.create(uri));
            return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
        }

        String view = switch (status) {
            case NOT_FOUND -> "error/404";
            case FORBIDDEN -> "error/403";
            case TOO_MANY_REQUESTS -> "error/429";
            default -> "error/500";
        };
        return new ModelAndView(view, status);
    }

    private static HttpStatus statusOf(HttpServletRequest request) {
        Object code = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        HttpStatus status = code instanceof Integer i ? HttpStatus.resolve(i) : null;
        return status == null ? HttpStatus.INTERNAL_SERVER_ERROR : status;
    }

    private static String apiDetail(HttpStatus status) {
        return switch (status) {
            case UNAUTHORIZED -> "Sign in to use this endpoint.";
            case FORBIDDEN -> "You don't have permission to do this. If you were signed in, refresh the page and try again.";
            case NOT_FOUND -> "There is nothing at this address.";
            case METHOD_NOT_ALLOWED -> "This endpoint does not accept that HTTP method.";
            case CONTENT_TOO_LARGE -> "The upload is too large.";
            case TOO_MANY_REQUESTS -> "Too many requests from your address. Wait a minute and try again.";
            default -> status.is5xxServerError()
                    ? "Something went wrong on our side. Please try again later."
                    : status.getReasonPhrase();
        };
    }
}
