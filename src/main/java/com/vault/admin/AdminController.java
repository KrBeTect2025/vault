package com.vault.admin;

import com.vault.common.CurrentUser;
import com.vault.common.Errors;
import com.vault.history.HistoryService.PageView;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Everything under /api/admin needs ROLE_ADMIN (see SecurityConfig). */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminService admin;

    public AdminController(AdminService admin) {
        this.admin = admin;
    }

    public record ReasonRequest(String reason) {
    }

    @GetMapping("/users")
    PageView<AdminService.UserRow> users(@RequestParam(required = false) String search,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        checkPaging(page, size);
        return admin.users(search, page, size);
    }

    @PostMapping("/users/{userId}/freeze")
    AdminService.UserRow freeze(@AuthenticationPrincipal Jwt token, @PathVariable Long userId,
                                @RequestBody ReasonRequest request) {
        return admin.freeze(CurrentUser.id(token), userId, request.reason());
    }

    @PostMapping("/users/{userId}/unfreeze")
    AdminService.UserRow unfreeze(@AuthenticationPrincipal Jwt token, @PathVariable Long userId,
                                  @RequestBody ReasonRequest request) {
        return admin.unfreeze(CurrentUser.id(token), userId, request.reason());
    }

    @GetMapping("/audit")
    PageView<AdminService.AuditRow> audit(@RequestParam(required = false) Long userId,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "50") int size) {
        checkPaging(page, size);
        return admin.audit(userId, page, size);
    }

    @GetMapping("/ledger-check")
    AdminService.LedgerCheck ledgerCheck() {
        return admin.checkLedger();
    }

    private static void checkPaging(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new Errors.BadRequest("page must be 0 or more and size between 1 and 100");
        }
    }
}
