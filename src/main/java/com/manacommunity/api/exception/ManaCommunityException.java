package com.manacommunity.api.exception;

import org.springframework.http.HttpStatus;

/** Extends the shared base type so the shared GlobalExceptionHandler maps these to their HTTP status. */
public class ManaCommunityException extends com.manacommunity.common.exception.ManaCommunityException {

    public ManaCommunityException(String message, HttpStatus status, String errorCode) {
        super(message, status, errorCode);
    }

    public ManaCommunityException(String message, HttpStatus status, String errorCode, Throwable cause) {
        super(message, status, errorCode, cause);
    }
}
