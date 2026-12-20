package com.gunasotrack.common.error;

/** An uploaded file is bigger than allowed. API: 413. */
public class PayloadTooLargeException extends RuntimeException {

    public PayloadTooLargeException(String message) {
        super(message);
    }
}
