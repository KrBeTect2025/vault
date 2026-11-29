package com.vault.common;

import org.springframework.security.oauth2.jwt.Jwt;

/** The logged-in user's id is the "sub" (subject) claim of their access token. */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static Long id(Jwt token) {
        return Long.valueOf(token.getSubject());
    }
}
