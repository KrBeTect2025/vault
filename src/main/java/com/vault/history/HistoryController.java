package com.vault.history;

import com.vault.common.CurrentUser;
import com.vault.common.Errors;
import com.vault.history.HistoryService.PageView;
import com.vault.payment.TransactionView;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
public class HistoryController {

    private final HistoryService history;
    private final Map<String, StatementWriter> writers;

    /** Spring passes in every StatementWriter bean; we index them by format. */
    public HistoryController(HistoryService history, List<StatementWriter> writers) {
        this.history = history;
        this.writers = writers.stream().collect(Collectors.toMap(StatementWriter::format, Function.identity()));
    }

    /** e.g. /api/wallet/transactions?direction=out&from=2026-11-01&to=2026-11-30&page=0&size=20 */
    @GetMapping("/api/wallet/transactions")
    PageView<TransactionView> transactions(@AuthenticationPrincipal Jwt token,
                                           @RequestParam(required = false) String direction,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return history.history(CurrentUser.id(token), HistoryService.Direction.parse(direction), from, to, page, size);
    }

    /** e.g. /api/wallet/statement?month=2026-11&format=pdf */
    @GetMapping("/api/wallet/statement")
    ResponseEntity<byte[]> statement(@AuthenticationPrincipal Jwt token,
                                     @RequestParam String month,
                                     @RequestParam(defaultValue = "csv") String format) {
        StatementWriter writer = writers.get(format.toLowerCase(Locale.ROOT));
        if (writer == null) {
            throw new Errors.BadRequest("format must be one of " + writers.keySet());
        }
        YearMonth yearMonth;
        try {
            yearMonth = YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new Errors.BadRequest("month must look like 2026-11");
        }
        Statement statement = history.statement(CurrentUser.id(token), yearMonth);
        return ResponseEntity.ok()
                .contentType(writer.mediaType())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(writer.fileName(statement)).build().toString())
                .body(writer.write(statement));
    }
}
