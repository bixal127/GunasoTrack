package com.gunasotrack.common.error;

/** The caller can see the record but may not do this to it. API: 403. */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
