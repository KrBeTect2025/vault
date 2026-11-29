package com.vault.history;

import org.springframework.http.MediaType;

/**
 * Strategy for one file format. The controller is handed every implementation
 * Spring finds and picks the one whose {@link #format()} matches, so a new
 * format is a new class and nothing else changes (open/closed principle).
 */
public interface StatementWriter {

    /** The value of ?format=..., e.g. "csv". */
    String format();

    MediaType mediaType();

    byte[] write(Statement statement);

    default String fileName(Statement statement) {
        return "vault-statement-" + statement.month() + "." + format();
    }
}
