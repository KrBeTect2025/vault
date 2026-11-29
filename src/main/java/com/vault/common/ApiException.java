package com.vault.common;

import org.springframework.http.HttpStatus;

/**
 * Base of every error the API reports on purpose. Each subclass fixes its HTTP
 * status and a stable machine-readable code, so the global handler can turn any
 * of them into the same JSON shape without a long if/else chain.
 */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    protected ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
