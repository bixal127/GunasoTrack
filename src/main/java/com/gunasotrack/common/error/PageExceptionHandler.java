package com.gunasotrack.common.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.ModelAndView;

/**
 * Errors thrown by page controllers render the custom error pages.
 * REST controllers are handled first by {@link ApiExceptionHandler} (higher precedence).
 */
@ControllerAdvice(annotations = Controller.class)
@Order(Ordered.LOWEST_PRECEDENCE)
public class PageExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(PageExceptionHandler.class);

    @ExceptionHandler(NotFoundException.class)
    public ModelAndView notFound(NotFoundException e) {
        return page("error/404", HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler({ForbiddenException.class, AccessDeniedException.class})
    public ModelAndView forbidden(RuntimeException e) {
        return page("error/403", HttpStatus.FORBIDDEN, null);
    }

    @ExceptionHandler(Exception.class)
    public ModelAndView unexpected(Exception e) {
        log.error("Unexpected error while rendering a page", e);
        return page("error/500", HttpStatus.INTERNAL_SERVER_ERROR, null);
    }

    private static ModelAndView page(String view, HttpStatus status, String message) {
        ModelAndView mav = new ModelAndView(view, status);
        mav.addObject("message", message);
        return mav;
    }
}
