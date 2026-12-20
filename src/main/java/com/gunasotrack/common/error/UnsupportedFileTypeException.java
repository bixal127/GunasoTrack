package com.gunasotrack.common.error;

/** An uploaded file is not one of the accepted types. API: 415. */
public class UnsupportedFileTypeException extends RuntimeException {

    public UnsupportedFileTypeException(String message) {
        super(message);
    }
}
