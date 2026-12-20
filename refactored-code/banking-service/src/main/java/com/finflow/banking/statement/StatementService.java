package com.finflow.banking.statement;

import com.finflow.banking.account.application.AccountService;
import com.finflow.banking.account.domain.Account;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.common.CursorCodec;
import com.finflow.banking.common.CursorPage;
import com.finflow.banking.common.Masking;
import com.finflow.banking.common.Money;
import com.finflow.banking.config.BankingProperties;
import com.finflow.banking.ledger.domain.Direction;
import com.finflow.banking.ledger.domain.JournalEntry;
import com.finflow.banking.ledger.domain.LedgerPosting;
import com.finflow.banking.ledger.persistence.LedgerPostingRepository;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.statement.StatementDtos.StatementLine;
import com.finflow.banking.statement.StatementDtos.StatementResponse;
import com.finflow.banking.transaction.api.dto.TransactionDtos.HistoryItem;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** Transaction history (cursor paginated) and date-range statements built from {@code balance_after}. */
@Service
public class StatementService {

    private static final DateTimeFormatter CSV_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AccountService accountService;
    private final LedgerPostingRepository postings;
    private final BankingProperties properties;
    private final Clock clock;

    public StatementService(AccountService accountService, LedgerPostingRepository postings,
                            BankingProperties properties, Clock clock) {
        this.accountService = accountService;
        this.postings = postings;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public CursorPage<HistoryItem> history(AuthenticatedUser caller, Long accountId, Integer limit, String cursor) {
        Account account = accountService.requireAccessible(caller, accountId);
        int size = CursorCodec.limit(limit);
        CursorCodec.Position position = CursorCodec.decode(cursor);
        List<LedgerPosting> rows = postings.pageByAccount(account.getId(), position.createdAt(), position.id(),
                PageRequest.of(0, size + 1));
        return CursorCodec.page(rows, size, LedgerPosting::getCreatedAt, LedgerPosting::getId, StatementService::toHistory);
    }

    @Transactional(readOnly = true)
    public StatementResponse statement(AuthenticatedUser caller, Long accountId, LocalDate from, LocalDate to) {
        Account account = accountService.requireAccessible(caller, accountId);
        if (to.isBefore(from)) {
            throw BankingException.badRequest("INVALID_RANGE", "'to' must not be before 'from'");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > properties.maxStatementDays()) {
            throw BankingException.badRequest("INVALID_RANGE",
                    "Statement range cannot exceed " + properties.maxStatementDays() + " days");
        }
        ZoneId zone = properties.businessZone();
        Instant start = from.atStartOfDay(zone).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(zone).toInstant();

        BigDecimal opening = postings.latestBefore(account.getId(), start, PageRequest.of(0, 1)).stream()
                .findFirst()
                .map(LedgerPosting::getBalanceAfter)
                .orElse(Money.ZERO);
        int max = properties.maxStatementRows();
        List<LedgerPosting> rows = postings.findRange(account.getId(), start, end, PageRequest.of(0, max + 1));
        if (rows.size() > max) {
            throw BankingException.unprocessable("STATEMENT_TOO_LARGE",
                    "Statement has more than " + max + " lines; request a shorter date range");
        }
        BigDecimal debits = Money.ZERO;
        BigDecimal credits = Money.ZERO;
        List<StatementLine> lines = new ArrayList<>(rows.size());
        for (LedgerPosting p : rows) {
            JournalEntry j = p.getJournal();
            boolean debit = p.getDirection() == Direction.DEBIT;
            if (debit) {
                debits = debits.add(p.getAmount());
            } else {
                credits = credits.add(p.getAmount());
            }
            lines.add(new StatementLine(p.getCreatedAt(), j.getId(), j.getType(), j.getReference(), j.getNarrative(),
                    debit ? p.getAmount() : null, debit ? null : p.getAmount(), p.getBalanceAfter()));
        }
        BigDecimal closing = rows.isEmpty() ? opening : rows.get(rows.size() - 1).getBalanceAfter();
        return new StatementResponse(account.getId(), Masking.account(account.getAccountNumber()), account.getCurrency(),
                from, to, zone.getId(), opening, Money.of(debits), Money.of(credits), closing, lines.size(), lines,
                clock.instant().truncatedTo(ChronoUnit.MILLIS));
    }

    @Transactional(readOnly = true)
    public String statementCsv(AuthenticatedUser caller, Long accountId, LocalDate from, LocalDate to) {
        StatementResponse s = statement(caller, accountId, from, to);
        ZoneId zone = properties.businessZone();
        StringBuilder csv = new StringBuilder(256 + s.lines().size() * 96);
        csv.append("# FinFlow account statement (SIMULATED - not a regulatory document)\n");
        csv.append("# Account,").append(s.accountNumberMasked()).append('\n');
        csv.append("# Currency,").append(s.currency()).append('\n');
        csv.append("# Period,").append(s.from()).append(" to ").append(s.to()).append(" (").append(s.timeZone()).append(")\n");
        csv.append("# Opening balance,").append(s.openingBalance().toPlainString()).append('\n');
        csv.append("# Closing balance,").append(s.closingBalance().toPlainString()).append('\n');
        csv.append("posted_at,transaction_id,type,reference,narrative,debit,credit,balance_after\n");
        for (StatementLine line : s.lines()) {
            csv.append(CSV_TIME.format(line.postedAt().atZone(zone))).append(',')
                    .append(line.transactionId()).append(',')
                    .append(line.type().name()).append(',')
                    .append(text(line.reference())).append(',')
                    .append(text(line.narrative())).append(',')
                    .append(line.debit() == null ? "" : line.debit().toPlainString()).append(',')
                    .append(line.credit() == null ? "" : line.credit().toPlainString()).append(',')
                    .append(line.balanceAfter().toPlainString()).append('\n');
        }
        csv.append("# Total debits,").append(s.totalDebits().toPlainString()).append('\n');
        csv.append("# Total credits,").append(s.totalCredits().toPlainString()).append('\n');
        return csv.toString();
    }

    /** RFC 4180 quoting plus spreadsheet formula-injection neutralisation for free-text fields. */
    static String text(String value) {
        if (value == null) {
            return "";
        }
        String safe = value;
        if (!safe.isEmpty() && "=+-@\t\r".indexOf(safe.charAt(0)) >= 0) {
            safe = "'" + safe;
        }
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            safe = "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }

    private static HistoryItem toHistory(LedgerPosting p) {
        JournalEntry j = p.getJournal();
        return new HistoryItem(p.getId(), j.getId(), j.getType(), j.getStatus(), j.getChannel(), p.getDirection(),
                p.getAmount(), p.getCurrency(), p.getBalanceAfter(), j.getReference(), j.getNarrative(),
                p.getCreatedAt());
    }
}
