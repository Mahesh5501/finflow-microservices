# 04 — Money Representation (BigDecimal, Rounding, Currency)

## Why it matters

Binary floating point cannot represent 0.1 exactly. Across millions of transactions, tiny errors accumulate
into real, reportable discrepancies. Rounding rules also have business and legal meaning (interest, tax, EMI).

## Problem

```java
double a = 0.1 + 0.2;              // 0.30000000000000004
new BigDecimal(0.1);               // 0.1000000000000000055511151231257827...
new BigDecimal("1.0").equals(new BigDecimal("1.00")); // false: scale differs
```

- `double`/`float` produce off-by-a-paisa errors and non-deterministic comparisons.
- `BigDecimal.equals` compares scale, so `1.0 != 1.00`.
- Division without a `MathContext` throws `ArithmeticException` for non-terminating results (1/3).
- Mixing currencies silently adds INR to USD.

## Alternatives

| Option | Description |
|---|---|
| `double` | Fast, wrong for money |
| `long` minor units (paise/cents) | Exact integer math, currency exponent must be known |
| `BigDecimal` + explicit scale/rounding | Exact decimal, arbitrary precision |
| Money library (JSR 354 / Joda-Money) | Amount + currency type with rules |

## Trade-offs

| Option | Exactness | Performance | Ergonomics |
|---|---|---|---|
| `double` | No | Best | Easy, dangerous |
| `long` minor units | Yes | Very good | Awkward for rates, sub-minor precision (interest) needs care |
| `BigDecimal` | Yes | Slower, more allocation | Verbose; needs discipline on scale and rounding |
| Money library | Yes | Similar to BigDecimal | Extra dependency, great type safety |

## How FinFlow implements it

Blueprint rules:

| Rule | Value |
|---|---|
| Java type | `BigDecimal` only — never `double`/`float` for money or rates |
| Column | `DECIMAL(19,4)` (4 dp headroom for interest accrual; display at 2 dp) |
| Rates | `DECIMAL(9,6)` (`apr`, `annual_rate`) |
| Rounding | `RoundingMode.HALF_EVEN` (banker's rounding) |
| Currency | `CHAR(3)` ISO 4217, default `INR`; all postings in a journal share the currency |
| Complex math | `MathContext.DECIMAL128` (34 significant digits) for EMI and interest |

Practices:

- Construct from strings or `BigDecimal.valueOf(long)`, never `new BigDecimal(double)`.
- Compare with `compareTo`; normalize scale before hashing or storing (`setScale(4, HALF_EVEN)`).
- Validate API input: positive, at most 2 decimal places for customer-entered amounts (`@Digits(integer=15, fraction=2)`, `@Positive`).
- Round **once**, at the business boundary (end of interest calc, EMI per installment), not at every step.
- Allocation residue goes to a defined place: the last EMI absorbs rounding so Σprincipal = loan principal.
- JSON: amounts serialized as strings or plain decimals with `WRITE_BIGDECIMAL_AS_PLAIN`, never scientific notation.
- Cross-currency operations are rejected (`CURRENCY_MISMATCH`); FX is out of scope.

```java
BigDecimal dailyRate = apr.divide(BigDecimal.valueOf(365), MathContext.DECIMAL128);
BigDecimal interest = averageDailyBalance.multiply(dailyRate).multiply(BigDecimal.valueOf(days))
        .setScale(2, RoundingMode.HALF_EVEN);
```

## Interview questions

1. **Why HALF_EVEN and not HALF_UP?**
   HALF_UP biases upward when many values end in 5; HALF_EVEN rounds ties to the even neighbour, so bias cancels
   out across large volumes. Regulators or contracts may mandate a specific mode — make it configurable per product.

2. **Why DECIMAL(19,4) and not (19,2)?**
   Extra precision for intermediate accruals and rates applied to balances; display and settlement amounts are
   still rounded to 2 dp.

3. **long paise vs BigDecimal?**
   `long` is fast and exact for storage and transport; `BigDecimal` is better when you compute rates, division and
   interest. Many systems store minor units and compute with BigDecimal.

4. **How do you split ₹100 into 3 equal parts?**
   33.33, 33.33, 33.34 — allocate the remainder deterministically (largest-remainder or last bucket) so the parts
   sum exactly to the total.

5. **What's wrong with `new BigDecimal(0.1)`?**
   It captures the binary double approximation. Use `new BigDecimal("0.1")` or `BigDecimal.valueOf(0.1)`.
