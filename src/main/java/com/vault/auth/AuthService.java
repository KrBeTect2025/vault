package com.vault.auth;

import com.vault.auth.AuthDtos.LoginRequest;
import com.vault.auth.AuthDtos.SignupRequest;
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
    private final Clock clock;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, TokenService tokens,
                       AccountOpener accountOpener, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.accountOpener = accountOpener;
        this.clock = clock;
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
        return startSession(user);
    }

    @Transactional
    public Session login(LoginRequest request) {
        User user = findByLogin(request.login())
                .filter(u -> passwordEncoder.matches(request.password(), u.getPasswordHash()))
                .orElseThrow(Errors.InvalidCredentials::new); // same error either way: don't reveal which part was wrong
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
