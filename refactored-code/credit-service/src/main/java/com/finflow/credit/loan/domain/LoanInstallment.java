package com.finflow.credit.loan.domain;

import com.finflow.credit.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One row of the amortisation schedule ({@code loan_schedule}). Payments are allocated penalty → interest →
 * principal and tracked per component, so outstanding principal is always exact.
 */
@Entity
@Table(name = "loan_schedule")
public class LoanInstallment {

    public enum Status { PENDING, PARTIALLY_PAID, PAID, OVERDUE, CANCELLED }

    public record Allocation(BigDecimal penalty, BigDecimal interest, BigDecimal principal) {
        public static final Allocation NONE = new Allocation(Money.ZERO, Money.ZERO, Money.ZERO);

        public BigDecimal total() {
            return penalty.add(interest).add(principal);
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "loan_id", nullable = false)
    private Long loanId;

    @Column(name = "installment_number", nullable = false)
    private int installmentNumber;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "opening_principal", nullable = false, precision = 19, scale = 4)
    private BigDecimal openingPrincipal;

    @Column(name = "principal_component", nullable = false, precision = 19, scale = 4)
    private BigDecimal principalComponent;

    @Column(name = "interest_component", nullable = false, precision = 19, scale = 4)
    private BigDecimal interestComponent;

    @Column(name = "emi_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal emiAmount;

    @Column(name = "closing_principal", nullable = false, precision = 19, scale = 4)
    private BigDecimal closingPrincipal;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal penalty;

    @Column(name = "penalty_paid", nullable = false, precision = 19, scale = 4)
    private BigDecimal penaltyPaid;

    @Column(name = "interest_paid", nullable = false, precision = 19, scale = 4)
    private BigDecimal interestPaid;

    @Column(name = "principal_paid", nullable = false, precision = 19, scale = 4)
    private BigDecimal principalPaid;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(name = "paid_on")
    private LocalDate paidOn;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected LoanInstallment() {
    }

    public LoanInstallment(Long loanId, EmiCalculator.PlannedInstallment plan, LocalDate dueDate, Instant now) {
        this.loanId = loanId;
        this.installmentNumber = plan.number();
        this.dueDate = dueDate;
        applyPlan(plan);
        this.penalty = Money.ZERO;
        this.penaltyPaid = Money.ZERO;
        this.interestPaid = Money.ZERO;
        this.principalPaid = Money.ZERO;
        this.status = Status.PENDING;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** Re-amortisation after a prepayment; only valid for untouched PENDING rows. */
    public void replan(EmiCalculator.PlannedInstallment plan, Instant now) {
        if (status != Status.PENDING || paidTotal().signum() != 0) {
            throw new IllegalStateException("Only untouched installments can be re-planned");
        }
        applyPlan(plan);
        this.updatedAt = now;
    }

    private void applyPlan(EmiCalculator.PlannedInstallment plan) {
        this.openingPrincipal = Money.of(plan.openingPrincipal());
        this.principalComponent = Money.of(plan.principal());
        this.interestComponent = Money.of(plan.interest());
        this.emiAmount = Money.of(plan.amount());
        this.closingPrincipal = Money.of(plan.closingPrincipal());
    }

    public BigDecimal amountDue() {
        return Money.of(emiAmount.add(penalty).subtract(paidTotal()));
    }

    public BigDecimal paidTotal() {
        return penaltyPaid.add(interestPaid).add(principalPaid);
    }

    public boolean isOpen() {
        return status == Status.PENDING || status == Status.PARTIALLY_PAID || status == Status.OVERDUE;
    }

    /** Allocates up to {@code available}: penalty first, then interest, then principal. */
    public Allocation pay(BigDecimal available, LocalDate on, Instant now) {
        if (!isOpen() || available.signum() <= 0) {
            return Allocation.NONE;
        }
        BigDecimal remaining = available;
        BigDecimal toPenalty = Money.min(remaining, penalty.subtract(penaltyPaid));
        remaining = remaining.subtract(toPenalty);
        BigDecimal toInterest = Money.min(remaining, interestComponent.subtract(interestPaid));
        remaining = remaining.subtract(toInterest);
        BigDecimal toPrincipal = Money.min(remaining, principalComponent.subtract(principalPaid));
        penaltyPaid = Money.of(penaltyPaid.add(toPenalty));
        interestPaid = Money.of(interestPaid.add(toInterest));
        principalPaid = Money.of(principalPaid.add(toPrincipal));
        if (amountDue().signum() <= 0) {
            status = Status.PAID;
            paidOn = on;
        } else if (status != Status.OVERDUE) {
            status = Status.PARTIALLY_PAID;
        }
        updatedAt = now;
        return new Allocation(Money.of(toPenalty), Money.of(toInterest), Money.of(toPrincipal));
    }

    /** Marks the installment overdue and levies the penalty once. */
    public BigDecimal markOverdue(BigDecimal penaltyRate, Instant now) {
        if (status == Status.OVERDUE || !isOpen()) {
            return Money.ZERO;
        }
        BigDecimal levy = Money.paise(emiAmount.multiply(penaltyRate));
        penalty = Money.of(penalty.add(levy));
        status = Status.OVERDUE;
        updatedAt = now;
        return levy;
    }

    public void cancel(Instant now) {
        status = Status.CANCELLED;
        updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public Long getLoanId() {
        return loanId;
    }

    public int getInstallmentNumber() {
        return installmentNumber;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public BigDecimal getOpeningPrincipal() {
        return openingPrincipal;
    }

    public BigDecimal getPrincipalComponent() {
        return principalComponent;
    }

    public BigDecimal getInterestComponent() {
        return interestComponent;
    }

    public BigDecimal getEmiAmount() {
        return emiAmount;
    }

    public BigDecimal getClosingPrincipal() {
        return closingPrincipal;
    }

    public BigDecimal getPenalty() {
        return penalty;
    }

    public BigDecimal getPrincipalPaid() {
        return principalPaid;
    }

    public Status getStatus() {
        return status;
    }

    public LocalDate getPaidOn() {
        return paidOn;
    }
}
