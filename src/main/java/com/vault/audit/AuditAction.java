package com.vault.audit;

public enum AuditAction {
    SIGNUP,
    LOGIN,
    LOGIN_FAILED,
    REFRESH_TOKEN_REUSED,
    TOP_UP,
    TRANSFER,
    WALLET_FROZEN,
    WALLET_UNFROZEN
}
