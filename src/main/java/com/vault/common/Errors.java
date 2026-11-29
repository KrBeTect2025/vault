package com.vault.common;

import org.springframework.http.HttpStatus;

/**
 * The concrete API errors, grouped in one file as static nested classes.
 * Callers write {@code throw new Errors.NotFound("no such user")}.
 */
public final class Errors {

    private Errors() {
    }

    public static final class BadRequest extends ApiException {
        public BadRequest(String message) {
            super(HttpStatus.BAD_REQUEST, "bad_request", message);
        }
    }

    public static final class Conflict extends ApiException {
        public Conflict(String code, String message) {
            super(HttpStatus.CONFLICT, code, message);
        }
    }

    public static final class NotFound extends ApiException {
        public NotFound(String message) {
            super(HttpStatus.NOT_FOUND, "not_found", message);
        }
    }

    public static final class InvalidCredentials extends ApiException {
        public InvalidCredentials() {
            super(HttpStatus.UNAUTHORIZED, "invalid_credentials", "wrong email/phone or password");
        }
    }

    public static final class InvalidRefreshToken extends ApiException {
        public InvalidRefreshToken(String message) {
            super(HttpStatus.UNAUTHORIZED, "invalid_refresh_token", message);
        }
    }
}
