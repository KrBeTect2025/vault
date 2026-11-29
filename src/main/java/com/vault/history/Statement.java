package com.vault.history;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/** One month of one wallet, ready to be written out in any format. */
public record Statement(String ownerName, String ownerEmail, YearMonth month,
                        long openingBalancePaise, long closingBalancePaise, List<Line> lines) {

    public Statement {
        lines = List.copyOf(lines);
    }

    /** {@code amountPaise} is positive for money in, negative for money out. Times are IST. */
    public record Line(LocalDateTime at, String description, String note,
                       long amountPaise, long balanceAfterPaise, UUID transactionId) {
    }

    public long totalInPaise() {
        return lines.stream().mapToLong(Line::amountPaise).filter(a -> a > 0).sum();
    }

    public long totalOutPaise() {
        return -lines.stream().mapToLong(Line::amountPaise).filter(a -> a < 0).sum();
    }
}
