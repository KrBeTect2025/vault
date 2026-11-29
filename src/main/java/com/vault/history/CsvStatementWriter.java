package com.vault.history;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;

/**
 * A spreadsheet-friendly statement. Amounts are plain rupees ("1500.25") so a
 * spreadsheet can add them up.
 *
 * <p>Notes are typed by other users, so they are untrusted. A note such as
 * {@code =HYPERLINK(...)} would run as a formula when the file is opened in Excel
 * (CSV injection). Any cell starting with = + - @ gets a leading quote so it stays text.
 */
@Component
class CsvStatementWriter implements StatementWriter {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    @Override
    public String format() {
        return "csv";
    }

    @Override
    public MediaType mediaType() {
        return new MediaType("text", "csv", StandardCharsets.UTF_8);
    }

    @Override
    public byte[] write(Statement s) {
        StringBuilder out = new StringBuilder();
        row(out, "Vault statement", s.month().toString(), s.ownerName(), s.ownerEmail());
        row(out, "Opening balance", rupees(s.openingBalancePaise()));
        row(out, "Date (IST)", "Description", "Note", "Debit", "Credit", "Balance", "Transaction id");
        for (Statement.Line line : s.lines()) {
            row(out, line.at().format(WHEN), line.description(), line.note() == null ? "" : line.note(),
                    line.amountPaise() < 0 ? rupees(-line.amountPaise()) : "",
                    line.amountPaise() > 0 ? rupees(line.amountPaise()) : "",
                    rupees(line.balanceAfterPaise()), line.transactionId().toString());
        }
        row(out, "Total out", rupees(s.totalOutPaise()));
        row(out, "Total in", rupees(s.totalInPaise()));
        row(out, "Closing balance", rupees(s.closingBalancePaise()));
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void row(StringBuilder out, String... cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(cell(cells[i]));
        }
        out.append("\r\n");
    }

    static String cell(String value) {
        String safe = !value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0 && !isNumber(value)
                ? "'" + value
                : value;
        boolean quote = safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r");
        return quote ? '"' + safe.replace("\"", "\"\"") + '"' : safe;
    }

    private static boolean isNumber(String value) {
        return value.matches("-?\\d+(\\.\\d+)?");
    }

    static String rupees(long paise) {
        String sign = paise < 0 ? "-" : "";
        long abs = Math.abs(paise);
        return sign + (abs / 100) + "." + String.format("%02d", abs % 100);
    }
}
