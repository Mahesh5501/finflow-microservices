package com.finflow.credit.loan.web;

import com.finflow.credit.common.CursorPage;
import com.finflow.credit.common.Times;
import com.finflow.credit.idempotency.IdempotencyService;
import com.finflow.credit.loan.application.LoanEligibilityService;
import com.finflow.credit.loan.application.LoanOverdueJob;
import com.finflow.credit.loan.application.LoanRepaymentService;
import com.finflow.credit.loan.application.LoanService;
import com.finflow.credit.loan.domain.Loan;
import com.finflow.credit.loan.domain.LoanApplication;
import com.finflow.credit.loan.dto.LoanDtos.EligibilityRequest;
import com.finflow.credit.loan.dto.LoanDtos.EligibilityResponse;
import com.finflow.credit.loan.dto.LoanDtos.InstallmentResponse;
import com.finflow.credit.loan.dto.LoanDtos.LoanApplicationRequest;
import com.finflow.credit.loan.dto.LoanDtos.LoanApplicationResponse;
import com.finflow.credit.loan.dto.LoanDtos.LoanDecisionRequest;
import com.finflow.credit.loan.dto.LoanDtos.LoanRejectRequest;
import com.finflow.credit.loan.dto.LoanDtos.LoanResponse;
import com.finflow.credit.loan.dto.LoanDtos.OverdueRunResponse;
import com.finflow.credit.loan.dto.LoanDtos.QuoteRequest;
import com.finflow.credit.loan.dto.LoanDtos.QuoteResponse;
import com.finflow.credit.loan.dto.LoanDtos.RepaymentRequest;
import com.finflow.credit.loan.dto.LoanDtos.RepaymentResponse;
import com.finflow.credit.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@RestController
@Tag(name = "Loans")
@SecurityRequirement(name = "bearerAuth")
public class LoanController {

    private final LoanEligibilityService eligibility;
    private final LoanService loans;
    private final LoanRepaymentService repayments;
    private final LoanOverdueJob overdueJob;
    private final IdempotencyService idempotency;
    private final Clock clock;

    public LoanController(LoanEligibilityService eligibility, LoanService loans, LoanRepaymentService repayments,
                          LoanOverdueJob overdueJob, IdempotencyService idempotency, Clock clock) {
        this.eligibility = eligibility;
        this.loans = loans;
        this.repayments = repayments;
        this.overdueJob = overdueJob;
        this.idempotency = idempotency;
        this.clock = clock;
    }

    @PostMapping("/api/v1/loans/eligibility")
    @PreAuthorize("hasAuthority('loans:read')")
    @Operation(summary = "Check eligibility (score >= 650, post-loan FOIR <= 50%) and indicative rate/EMI")
    public EligibilityResponse eligibility(@Valid @RequestBody EligibilityRequest request,
                                           @AuthenticationPrincipal AuthenticatedUser user) {
        return eligibility.check(request, user);
    }

    @PostMapping("/api/v1/loans/quote")
    @PreAuthorize("hasAuthority('loans:read')")
    @Operation(summary = "EMI quote with optional amortisation schedule")
    public QuoteResponse quote(@Valid @RequestBody QuoteRequest request) {
        return eligibility.quote(request);
    }

    @PostMapping("/api/v1/loan-applications")
    @PreAuthorize("hasAuthority('loans:write')")
    @Operation(summary = "Apply for a personal loan (ineligible applications are auto-rejected)")
    public ResponseEntity<Object> apply(@RequestHeader(IdempotencyService.HEADER) String idempotencyKey,
                                        @Valid @RequestBody LoanApplicationRequest request,
                                        @AuthenticationPrincipal AuthenticatedUser user) {
        return idempotency.execute(user.actor(), idempotencyKey, "loan-application", request, HttpStatus.CREATED,
                () -> loans.apply(request, user));
    }

    @GetMapping("/api/v1/loan-applications")
    @PreAuthorize("hasAuthority('loans:read')")
    public CursorPage<LoanApplicationResponse> applications(
            @RequestParam(required = false) LoanApplication.Status status,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return loans.listApplications(user, status, limit, cursor);
    }

    @GetMapping("/api/v1/loan-applications/{id}")
    @PreAuthorize("hasAuthority('loans:read')")
    public LoanApplicationResponse application(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return loans.getApplication(id, user);
    }

    @PostMapping("/api/v1/loan-applications/{id}/approve")
    @PreAuthorize("hasAuthority('loans:manage')")
    @Operation(summary = "Approve and start the disbursement saga")
    public LoanApplicationResponse approve(@PathVariable Long id,
                                           @Valid @RequestBody(required = false) LoanDecisionRequest request,
                                           @AuthenticationPrincipal AuthenticatedUser user) {
        return loans.approve(id, request, user);
    }

    @PostMapping("/api/v1/loan-applications/{id}/reject")
    @PreAuthorize("hasAuthority('loans:manage')")
    public LoanApplicationResponse reject(@PathVariable Long id, @Valid @RequestBody LoanRejectRequest request,
                                          @AuthenticationPrincipal AuthenticatedUser user) {
        return loans.reject(id, request, user);
    }

    @GetMapping("/api/v1/loans")
    @PreAuthorize("hasAuthority('loans:read')")
    public CursorPage<LoanResponse> list(@RequestParam(required = false) Loan.Status status,
                                         @RequestParam(required = false) Integer limit,
                                         @RequestParam(required = false) String cursor,
                                         @AuthenticationPrincipal AuthenticatedUser user) {
        return loans.listLoans(user, status, limit, cursor);
    }

    @GetMapping("/api/v1/loans/{id}")
    @PreAuthorize("hasAuthority('loans:read')")
    @Operation(summary = "Loan with outstanding principal, next due date and amount due")
    public LoanResponse get(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return loans.getLoan(id, user);
    }

    @GetMapping("/api/v1/loans/{id}/schedule")
    @PreAuthorize("hasAuthority('loans:read')")
    public List<InstallmentResponse> schedule(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser user) {
        return loans.schedule(id, user);
    }

    @PostMapping("/api/v1/loans/{id}/repayments")
    @PreAuthorize("hasAuthority('loans:write')")
    @Operation(summary = "Repay (EMI or PREPAYMENT) from a core-banking account; async saga (202)")
    public ResponseEntity<Object> repay(@RequestHeader(IdempotencyService.HEADER) String idempotencyKey,
                                        @PathVariable Long id, @Valid @RequestBody RepaymentRequest request,
                                        @AuthenticationPrincipal AuthenticatedUser user) {
        return idempotency.execute(user.actor(), idempotencyKey, "loan-repayment:" + id, request,
                HttpStatus.ACCEPTED, () -> repayments.initiate(id, request, user));
    }

    @GetMapping("/api/v1/loans/{id}/repayments")
    @PreAuthorize("hasAuthority('loans:read')")
    public CursorPage<RepaymentResponse> repayments(@PathVariable Long id,
                                                    @RequestParam(required = false) Integer limit,
                                                    @RequestParam(required = false) String cursor,
                                                    @AuthenticationPrincipal AuthenticatedUser user) {
        return repayments.list(id, user, limit, cursor);
    }

    @PostMapping("/api/v1/admin/loans/overdue/run")
    @PreAuthorize("hasAuthority('loans:manage')")
    @Operation(summary = "Run the overdue sweep for a date (marks OVERDUE, levies penalty, emits credit.loan.overdue)")
    public OverdueRunResponse runOverdue(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return overdueJob.run(asOf == null ? Times.today(clock) : asOf);
    }
}
