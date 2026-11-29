package com.vault.payment;

import com.vault.common.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Money-moving endpoints. Each needs an {@code Idempotency-Key} header: the client
 * makes a fresh UUID per payment and sends the same one on retries. A retry gets
 * the original result back (with {@code Idempotent-Replayed: true}) instead of
 * paying twice.
 */
@RestController
public class PaymentController {

    private final PaymentService payments;

    public PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    public record TopUpRequest(long amountPaise) {
    }

    @PostMapping("/api/wallet/top-ups")
    ResponseEntity<TransactionView> topUp(@AuthenticationPrincipal Jwt token,
                                          @RequestHeader(name = "Idempotency-Key", required = false) String key,
                                          @RequestBody TopUpRequest request) {
        return respond(payments.topUp(CurrentUser.id(token), request.amountPaise(), key));
    }

    public record TransferRequest(String to, long amountPaise, String note) {
    }

    @PostMapping("/api/transfers")
    ResponseEntity<TransactionView> transfer(@AuthenticationPrincipal Jwt token,
                                             @RequestHeader(name = "Idempotency-Key", required = false) String key,
                                             @RequestBody TransferRequest request) {
        return respond(payments.transfer(CurrentUser.id(token), request.to(), request.amountPaise(), request.note(), key));
    }

    static ResponseEntity<TransactionView> respond(PaymentService.Outcome outcome) {
        return ResponseEntity.status(outcome.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .header("Idempotent-Replayed", Boolean.toString(outcome.replayed()))
                .body(outcome.transaction());
    }
}
