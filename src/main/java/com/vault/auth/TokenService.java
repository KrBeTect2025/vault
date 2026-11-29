package com.vault.auth;

import com.vault.audit.AuditAction;
import com.vault.audit.AuditLog;
import com.vault.common.Errors;
import com.vault.config.VaultProperties;
import com.vault.user.User;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Issues the two kinds of token.
 *
 * <ul>
 *   <li><b>Access token</b>: a signed JWT valid for 15 minutes. Checked on every request
 *       without touching the database.</li>
 *   <li><b>Refresh token</b>: a random 256-bit string, valid 7 days, stored hashed. Each use
 *       replaces it with a new one (rotation). If an already-used token shows up again,
 *       someone copied it, so every token from that login is revoked (reuse detection).</li>
 * </ul>
 */
@Service
public class TokenService {

    private final JwtEncoder jwtEncoder;
    private final RefreshTokenRepository refreshTokens;
    private final VaultProperties properties;
    private final AuditLog audit;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public TokenService(JwtEncoder jwtEncoder, RefreshTokenRepository refreshTokens,
                        VaultProperties properties, AuditLog audit, Clock clock) {
        this.jwtEncoder = jwtEncoder;
        this.refreshTokens = refreshTokens;
        this.properties = properties;
        this.audit = audit;
        this.clock = clock;
    }

    public record AccessToken(String value, Instant expiresAt) {
    }

    public record Rotation(Long userId, String newRefreshToken) {
    }

    public AccessToken issueAccessToken(User user) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.jwt().accessTokenTtl());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("vault")
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim("roles", List.of(user.getRole().name()))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String value = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new AccessToken(value, expiresAt);
    }

    /** A new login: a new token family. */
    @Transactional
    public String issueRefreshToken(Long userId) {
        return store(userId, UUID.randomUUID());
    }

    /**
     * Swaps a refresh token for a new one. {@code noRollbackFor} matters: when reuse is
     * detected we revoke the family and then throw, and that revocation must be saved.
     */
    @Transactional(noRollbackFor = Errors.InvalidRefreshToken.class)
    public Rotation rotate(String rawToken) {
        Instant now = clock.instant();
        RefreshToken token = refreshTokens.findByTokenHash(hash(rawToken))
                .orElseThrow(() -> new Errors.InvalidRefreshToken("unknown refresh token"));
        if (token.isRevoked()) {
            if (!token.wasRotated()) {
                // logged out (or already shut down): just ask for a new login, no alarm
                throw new Errors.InvalidRefreshToken("this session has ended; please log in again");
            }
            refreshTokens.revokeFamily(token.getFamilyId(), now, RefreshToken.RevokeReason.REUSE_DETECTED);
            audit.record(AuditAction.REFRESH_TOKEN_REUSED, null, token.getUserId(),
                    "an already-used refresh token was presented; all sessions from that login revoked");
            throw new Errors.InvalidRefreshToken("refresh token was already used; signed out everywhere for safety");
        }
        if (token.isExpired(now)) {
            throw new Errors.InvalidRefreshToken("refresh token expired; please log in again");
        }
        token.revoke(now, RefreshToken.RevokeReason.ROTATED);
        return new Rotation(token.getUserId(), store(token.getUserId(), token.getFamilyId()));
    }

    /** Logout: revoke every token from this login. Unknown tokens are ignored. */
    @Transactional
    public void revoke(String rawToken) {
        refreshTokens.findByTokenHash(hash(rawToken))
                .ifPresent(token -> refreshTokens.revokeFamily(token.getFamilyId(), clock.instant(),
                        RefreshToken.RevokeReason.LOGOUT));
    }

    private String store(Long userId, UUID familyId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = clock.instant();
        refreshTokens.save(new RefreshToken(userId, familyId, hash(raw), now, now.plus(properties.refresh().ttl())));
        return raw;
    }

    static String hash(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
