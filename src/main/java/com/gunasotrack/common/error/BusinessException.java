package com.gunasotrack.common.error;

/** A request that breaks a business rule (for example, an email that is already registered). API: 400. */
public class BusinessException extends RuntimeException {

    public BusinessException(String message) {
        super(message);
    }
}
