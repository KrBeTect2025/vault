package com.vault.auth;

import com.vault.auth.AuthDtos.AuthResponse;
import com.vault.auth.AuthDtos.LoginRequest;
import com.vault.auth.AuthDtos.SignupRequest;
import com.vault.common.Errors;
import com.vault.config.VaultProperties;
import com.vault.user.UserView;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Duration;

/**
 * Login endpoints. The access token goes in the JSON body (the page keeps it in
 * memory); the refresh token goes in an HttpOnly cookie that JavaScript cannot read.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    static final String REFRESH_COOKIE = "vault_refresh";

    private final AuthService auth;
    private final VaultProperties properties;
    private final Clock clock;

    public AuthController(AuthService auth, VaultProperties properties, Clock clock) {
        this.auth = auth;
        this.properties = properties;
        this.clock = clock;
    }

    @PostMapping("/signup")
    ResponseEntity<AuthResponse> signup(@Valid @RequestBody SignupRequest request) {
        return respond(HttpStatus.CREATED, auth.signup(request));
    }

    @PostMapping("/login")
    ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return respond(HttpStatus.OK, auth.login(request));
    }

    @PostMapping("/refresh")
    ResponseEntity<AuthResponse> refresh(@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        if (refreshToken == null) {
            throw new Errors.InvalidRefreshToken("not logged in");
        }
        return respond(HttpStatus.OK, auth.refresh(refreshToken));
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        if (refreshToken != null) {
            auth.logout(refreshToken);
        }
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString())
                .build();
    }

    private ResponseEntity<AuthResponse> respond(HttpStatus status, AuthService.Session session) {
        long seconds = Duration.between(clock.instant(), session.accessToken().expiresAt()).toSeconds();
        AuthResponse body = new AuthResponse(session.accessToken().value(), "Bearer",
                Math.max(seconds, 0), UserView.of(session.user()));
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE, cookie(session.refreshToken(), properties.refresh().ttl()).toString())
                .body(body);
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)                                 // invisible to JavaScript
                .secure(properties.refresh().cookieSecure())    // HTTPS only
                .sameSite("Strict")                             // never sent from other sites
                .path("/api/auth")                              // only sent to the login endpoints
                .maxAge(maxAge)
                .build();
    }
}
