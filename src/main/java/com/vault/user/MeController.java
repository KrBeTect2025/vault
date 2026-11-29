package com.vault.user;

import com.vault.common.CurrentUser;
import com.vault.common.Errors;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MeController {

    private final UserRepository users;

    public MeController(UserRepository users) {
        this.users = users;
    }

    @GetMapping("/api/me")
    UserView me(@AuthenticationPrincipal Jwt token) {
        return users.findById(CurrentUser.id(token))
                .map(UserView::of)
                .orElseThrow(() -> new Errors.NotFound("account no longer exists"));
    }
}
