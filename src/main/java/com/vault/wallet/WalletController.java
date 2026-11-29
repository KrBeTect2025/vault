package com.vault.wallet;

import com.vault.common.CurrentUser;
import com.vault.common.Money;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WalletController {

    private final WalletService wallets;

    public WalletController(WalletService wallets) {
        this.wallets = wallets;
    }

    public record WalletView(long balancePaise, String balance, Wallet.Status status) {
    }

    @GetMapping("/api/wallet")
    WalletView myWallet(@AuthenticationPrincipal Jwt token) {
        Wallet wallet = wallets.walletOf(CurrentUser.id(token));
        return new WalletView(wallet.getBalancePaise(), Money.format(wallet.getBalancePaise()), wallet.getStatus());
    }
}
