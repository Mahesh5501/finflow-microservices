package com.finflow.banking.statement;

import com.finflow.banking.common.CursorPage;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.statement.StatementDtos.StatementResponse;
import com.finflow.banking.transaction.api.dto.TransactionDtos.HistoryItem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/accounts/{accountId}")
@Tag(name = "Statements", description = "Transaction history and statements")
public class StatementController {

    private static final MediaType TEXT_CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final StatementService statementService;

    public StatementController(StatementService statementService) {
        this.statementService = statementService;
    }

    @GetMapping("/transactions")
    @PreAuthorize("hasAuthority('accounts:read')")
    @Operation(summary = "Transaction history, newest first, cursor paginated")
    public CursorPage<HistoryItem> history(@AuthenticationPrincipal AuthenticatedUser user,
                                           @PathVariable Long accountId,
                                           @RequestParam(required = false) Integer limit,
                                           @RequestParam(required = false) String cursor) {
        return statementService.history(user, accountId, limit, cursor);
    }

    @GetMapping(value = "/statement", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAuthority('accounts:read')")
    @Operation(summary = "Statement for [from, to] (inclusive, Asia/Kolkata dates) as JSON")
    public StatementResponse statement(@AuthenticationPrincipal AuthenticatedUser user,
                                       @PathVariable Long accountId,
                                       @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                       @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return statementService.statement(user, accountId, from, to);
    }

    @GetMapping("/statement.csv")
    @PreAuthorize("hasAuthority('accounts:read')")
    @Operation(summary = "Statement for [from, to] as CSV")
    public ResponseEntity<String> statementCsv(@AuthenticationPrincipal AuthenticatedUser user,
                                               @PathVariable Long accountId,
                                               @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                               @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        String csv = statementService.statementCsv(user, accountId, from, to);
        String filename = "statement-" + accountId + "-" + from + "-" + to + ".csv";
        return ResponseEntity.ok()
                .contentType(TEXT_CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .body(csv);
    }
}
