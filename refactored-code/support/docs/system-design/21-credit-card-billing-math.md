# 21 — Credit Card Billing Cycle Math (Minimum Due, Interest, Late Fee)

## Why it matters

Billing errors are visible to every cardholder, generate disputes and regulatory complaints, and directly change
revenue. The math must be deterministic, explainable line-by-line and reproducible from the card ledger.

> Simplified model for learning. Real issuers follow detailed regulatory and network rules (interest-free period,
> payment allocation order, GST on fees, etc.).

## Problem

- When does interest apply, and on what balance?
- What is the minimum due, and what if the total is tiny?
- How are payments allocated, and when is a late fee charged?
- Rounding, and making the statement reproducible later.

## Alternatives

| Decision | Options |
|---|---|
| Interest base | Ending balance · average daily balance (ADB) · daily compounding |
| Interest trigger | Always · only if previous statement not paid in full (grace period) |
| Minimum due | % of total · % of principal + interest + fees · fixed floor |
| Late fee | Flat · percentage · slab by balance |
| Payment allocation | Oldest first · highest-rate first · fees → interest → principal |

## Trade-offs

- ADB is fairer and standard but needs daily balance reconstruction from the ledger.
- Grace-period rule rewards full payers (common market practice) but requires tracking "paid in full".
- A minimum-due floor avoids trivial dues but must be capped at the total due.
- Slab late fees are easy to explain; percentage fees scale with risk.

## How FinFlow implements it

Per blueprint §8, `StatementService` (triggered by `BillingScheduler` on `cycle_day`, or admin
`/api/v1/admin/billing/run`):

| Quantity | Formula |
|---|---|
| Total due | previous balance − payments + purchases + fees + interest |
| Minimum due | `min(totalDue, max(5% × totalDue, ₹200))` |
| Due date | statement date + 20 days |
| Interest | APR / 365 × average daily balance × days, **only if the previous statement was not paid in full** |
| Late fee | slab when minimum due unpaid by due date (`LateFeePolicy`, configurable) |

Illustrative late fee slab (configuration, not regulation):

| Total due | Late fee |
|---|---|
| ≤ ₹500 | ₹0 |
| ₹500.01 – ₹5,000 | ₹500 |
| ₹5,000.01 – ₹10,000 | ₹750 |
| > ₹10,000 | ₹1,000 |

Worked example (APR 42 %, 30-day cycle):

| Line | Amount |
|---|---|
| Previous statement balance | 20,000.00 |
| Payments received | − 5,000.00 (not paid in full → interest applies) |
| Purchases | + 8,000.00 |
| Average daily balance (from ledger) | 16,000.00 |
| Interest = 16,000 × 0.42 / 365 × 30 | + 552.33 |
| Fees (minimum was paid on time) | + 0.00 |
| **Total due** | **23,552.33** |
| Minimum due = max(5 % = 1,177.62, 200) | **1,177.62** |

```java
BigDecimal dailyRate = apr.divide(BigDecimal.valueOf(365), MathContext.DECIMAL128);
BigDecimal interest = adb.multiply(dailyRate).multiply(BigDecimal.valueOf(days))
        .setScale(2, RoundingMode.HALF_EVEN);
BigDecimal minDue = totalDue.multiply(new BigDecimal("0.05")).setScale(2, RoundingMode.HALF_EVEN)
        .max(new BigDecimal("200.00")).min(totalDue);
```

Ledger mechanics:

- Interest and fees are **posted** as `card_transactions` (`INTEREST`, `LATE_FEE`) so the statement is a pure
  projection of the ledger; events `credit.fee.charged`, `credit.statement.generated` (`cardLast4`, `totalDue`,
  `minimumDue`, `dueDate`).
- Statement generation is idempotent per `(card_account_id, period_end)` (unique), so a re-run of the scheduler
  doesn't double-bill.
- Payments arrive via the card payment saga (`banking.credit-debit.requested` `CARD_PAYMENT`) and update
  `paid_amount`, `outstanding`, `available_credit`.
- Disputes: `DISPUTE_CREDIT` provisionally reduces the balance; `DISPUTE_REVERSAL` re-applies it if rejected.

## Interview questions

1. **Why must the minimum due be capped at total due?**
   With a ₹150 balance, a ₹200 floor would demand more than is owed.

2. **What's the average daily balance method?**
   Sum the end-of-day balance for each day in the cycle and divide by days; interest = ADB × daily rate × days.

3. **Why not charge interest when paid in full?**
   That's the interest-free grace period; transactors who pay in full each month don't pay interest.

4. **How do you make statement generation safe to re-run?**
   Unique key per card account and period, post interest/fees as ledger entries keyed by statement id, and build
   totals from the ledger.

5. **How do you allocate a partial payment?**
   Define an order (commonly fees → interest → principal, or per regulation) and apply it deterministically.
