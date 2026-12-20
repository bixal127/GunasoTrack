package com.gunasotrack.common.error;

/** The record does not exist, or the caller may not know that it exists. API: 404. */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
