package com.vault.auth;

import com.vault.auth.AuthDtos.LoginRequest;
import com.vault.auth.AuthDtos.SignupRequest;
import com.vault.audit.AuditAction;
import com.vault.audit.AuditLog;
import com.vault.common.Errors;
import com.vault.user.Contacts;
import com.vault.user.Role;
import com.vault.user.User;
import com.vault.user.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;

/** Sign-up, login, refresh and logout. Controllers stay thin; the rules live here. */
@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final AccountOpener accountOpener;
    private final AuditLog audit;
    private final Clock clock;
    /** Checked when no account matches, so a wrong email takes as long as a wrong password. */
    private final String dummyHash;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, TokenService tokens,
                       AccountOpener accountOpener, AuditLog audit, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.accountOpener = accountOpener;
        this.audit = audit;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    /** The outcome of a successful login: who, plus both tokens. */
    public record Session(User user, TokenService.AccessToken accessToken, String refreshToken) {
    }

    @Transactional
    public Session signup(SignupRequest request) {
        String email = Contacts.normalizeEmail(request.email());
        String phone = Contacts.normalizePhone(request.phone())
                .orElseThrow(() -> new Errors.BadRequest("phone must be a 10-digit Indian mobile number"));
        if (users.existsByEmail(email)) {
            throw new Errors.Conflict("email_taken", "that email is already registered");
        }
        if (users.existsByPhone(phone)) {
            throw new Errors.Conflict("phone_taken", "that phone number is already registered");
        }
        User user = users.save(new User(request.fullName().trim(), email, phone,
                passwordEncoder.encode(request.password()), Role.USER, clock.instant()));
        accountOpener.openFor(user);
        audit.record(AuditAction.SIGNUP, user.getId(), user.getId(), null);
        return startSession(user);
    }

    @Transactional
    public Session login(LoginRequest request) {
        Optional<User> found = findByLogin(request.login());
        // Always run one BCrypt check. Skipping it for unknown emails would make those
        // answers faster, and the timing would tell an attacker which emails exist.
        boolean passwordOk = passwordEncoder.matches(request.password(),
                found.map(User::getPasswordHash).orElse(dummyHash));
        if (found.isEmpty() || !passwordOk) {
            audit.recordIndependently(AuditAction.LOGIN_FAILED, null, found.map(User::getId).orElse(null),
                    found.isPresent() ? "wrong password" : "no account for that email or phone");
            throw new Errors.InvalidCredentials(); // same error either way: don't reveal which part was wrong
        }
        User user = found.get();
        audit.record(AuditAction.LOGIN, user.getId(), user.getId(), null);
        return startSession(user);
    }

    /**
     * Must also say noRollbackFor: TokenService.rotate joins this transaction, so if this
     * method rolled back on the error, the reuse-detection revocation would be undone too.
     * (AuthFlowTest.refreshRotatesAndAReusedTokenSignsOutEverywhere caught exactly that.)
     */
    @Transactional(noRollbackFor = Errors.InvalidRefreshToken.class)
    public Session refresh(String refreshToken) {
        TokenService.Rotation rotation = tokens.rotate(refreshToken);
        User user = users.findById(rotation.userId())
                .orElseThrow(() -> new Errors.InvalidRefreshToken("account no longer exists"));
        return new Session(user, tokens.issueAccessToken(user), rotation.newRefreshToken());
    }

    public void logout(String refreshToken) {
        tokens.revoke(refreshToken);
    }

    private Optional<User> findByLogin(String login) {
        if (Contacts.looksLikeEmail(login)) {
            return users.findByEmail(Contacts.normalizeEmail(login));
        }
        return Contacts.normalizePhone(login).flatMap(users::findByPhone);
    }

    private Session startSession(User user) {
        return new Session(user, tokens.issueAccessToken(user), tokens.issueRefreshToken(user.getId()));
    }
}
