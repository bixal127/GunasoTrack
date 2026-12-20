package com.gunasotrack.common.error;

/** The request clashes with the record's current state: a transition that is not allowed, or a stale version. API: 409. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
