# 22 — Loan EMI & Amortization

## Why it matters

An EMI (equated monthly instalment) is a contractual promise. The schedule shown at sanction must match, to the
paisa, what the borrower pays over years. Small rounding mistakes compound into disputes and accounting breaks.

> Simplified, illustrative lending model. Real lending adds processing fees, taxes, broken-period interest,
> APR disclosure rules and regulatory reporting.

## Problem

- Computing `(1 + r)^n` with `double` introduces error; 240 periods amplify it.
- Rounding each instalment to 2 dp means Σprincipal ≠ loan principal unless you correct for it.
- Prepayment, overdue penalties and partial payments must re-derive the schedule consistently.

## Alternatives

| Method | Description |
|---|---|
| Reducing-balance EMI | Constant instalment, interest on outstanding principal |
| Flat rate | Interest on original principal for the full tenure |
| Equal principal | Constant principal, decreasing instalments |
| Bullet | Interest only, principal at maturity |

## Trade-offs

| Method | Borrower cost | Simplicity | Notes |
|---|---|---|---|
| Reducing-balance | Fair, lowest | Medium | Market standard for retail loans |
| Flat | Effective rate ≈ 2× stated | Simple | Misleading; avoided |
| Equal principal | Lower total interest | Simple | High early payments |
| Bullet | Highest interest | Simple | Refinance risk |

## How FinFlow implements it

`EmiCalculator` (credit-service) uses reducing balance with `MathContext.DECIMAL128`:

\[
EMI = \frac{P \cdot r \cdot (1+r)^n}{(1+r)^n - 1}, \quad r = \frac{\text{annual rate}}{12}
\]

```java
BigDecimal r = annualRate.divide(BigDecimal.valueOf(12), MathContext.DECIMAL128);
BigDecimal pow = BigDecimal.ONE.add(r).pow(n, MathContext.DECIMAL128);
BigDecimal emi = principal.multiply(r).multiply(pow)
        .divide(pow.subtract(BigDecimal.ONE), MathContext.DECIMAL128)
        .setScale(2, RoundingMode.HALF_EVEN);
```

Edge case: `r == 0` → `EMI = P / n`.

Worked example: P = ₹5,00,000, 12 % p.a., n = 24 → r = 0.01, (1.01)^24 = 1.2697346…, **EMI = ₹23,536.74**.

| # | Opening | Interest (opening × r) | Principal (EMI − interest) | Closing |
|---|---|---|---|---|
| 1 | 5,00,000.00 | 5,000.00 | 18,536.74 | 4,81,463.26 |
| 2 | 4,81,463.26 | 4,814.63 | 18,722.11 | 4,62,741.15 |
| … | … | … | … | … |
| 24 | ≈ 23,303.70 | ≈ 233.04 | **= remaining principal** | **0.00** |

`AmortizationScheduleBuilder` rules:

- Interest each period rounded `HALF_EVEN` to 2 dp; principal = EMI − interest.
- **Last instalment adjusts** so closing principal is exactly 0 (EMI may differ by a few paise).
- Schedule persisted in `loan_schedule` (`installment_no`, `due_date`, `emi`, `principal_component`,
  `interest_component`, `closing_principal`, `status`).

Eligibility (`EligibilityPolicy`): credit score ≥ 650 **and** FOIR ≤ 50 %, where
FOIR = (existing monthly obligations + new EMI) / monthly income.
Example: income 80,000, obligations 10,000 → (10,000 + 23,536.74) / 80,000 = 41.9 % → eligible.

Lifecycle and money movement:

```mermaid
stateDiagram-v2
    [*] --> APPLIED
    APPLIED --> REJECTED: score or FOIR fails
    APPLIED --> APPROVED: auto or loans:manage
    APPROVED --> DISBURSING: banking.credit-disbursement.requested
    DISBURSING --> ACTIVE: disbursement.completed
    DISBURSING --> APPROVED: disbursement.failed, retry
    ACTIVE --> ACTIVE: EMI paid via banking.credit-debit.requested
    ACTIVE --> OVERDUE: OverdueScheduler, penalty
    OVERDUE --> ACTIVE: arrears cleared
    ACTIVE --> CLOSED: outstanding principal 0
```

- Repayment allocation: penalty → interest due → principal; `outstanding_principal` updated under `@Version`.
- Prepayment: reduces principal; schedule regenerated keeping EMI (shorter tenure) or keeping tenure (lower EMI).
- Events: `credit.loan.applied|approved|rejected|disbursed`, `credit.loan.emi-paid`, `credit.loan.overdue`.

## Interview questions

1. **Derive why EMI is constant.**
   It's an annuity: the present value of n equal payments discounted at r equals P; solving for the payment gives
   the formula.

2. **Why DECIMAL128?**
   34 significant digits keep `(1+r)^n` and the division accurate before final rounding to paise.

3. **Where does the rounding difference go?**
   The last instalment absorbs it so the schedule's principal sums exactly to P.

4. **What is FOIR?**
   Fixed Obligations to Income Ratio — share of monthly income already committed to debt; lenders cap it to limit
   default risk.

5. **How does prepayment change the schedule?**
   Principal drops; recompute either tenure with the same EMI or EMI with the same tenure from the new balance.
