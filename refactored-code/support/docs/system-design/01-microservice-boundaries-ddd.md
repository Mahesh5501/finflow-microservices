# 01 — Microservice Boundaries & Domain-Driven Design

## Why it matters

In fintech, a wrong boundary turns a simple local transaction into a distributed one. Distributed
transactions are where money goes missing: partial failures, duplicates and inconsistent balances.
Good boundaries keep each invariant (for example "a journal always balances") inside one service and one database.

## Problem

- Splitting by *noun* (one service per table or screen) creates chatty services that must update together.
- Splitting too coarsely creates a monolith with independent deploy pipelines but shared release risk.
- FinFlow originally had `card-application-service`, `credit-rating-service`, `card-activation-service` and
  `pin-management-service`. A card's lifecycle (apply → score → issue → activate → PIN) crossed four services,
  requiring sagas for what is really one aggregate's state machine.

## Alternatives

| Option | Description |
|---|---|
| Modular monolith | One deployable, strong module boundaries, one DB |
| Service per entity | Cards, PINs, scores as separate services |
| Service per bounded context (DDD) | Services aligned to business capabilities with their own language and invariants |
| Service per team | Conway-driven boundaries |

## Trade-offs

| Option | Pros | Cons |
|---|---|---|
| Modular monolith | ACID everywhere, simple ops | Scales as one unit, coupled releases |
| Per entity | Small codebases | Distributed transactions, chatty calls, anaemic services |
| Per bounded context | Invariants stay local, independent scaling | Needs event integration and sagas at the seams |
| Per team | Clear ownership | Can diverge from domain boundaries |

Heuristics used:

1. **Consistency boundary:** things that must change atomically live together.
2. **Rate of change:** things that change for different reasons live apart.
3. **Ubiquitous language:** "account" means a deposit account in core-banking and a card account in credit —
   different contexts, different models.
4. **Data ownership:** exactly one writer per table.

## How FinFlow implements it

```mermaid
flowchart LR
    subgraph Identity["Identity context"]
        U["User, Role, Permission, CustomerProfile, KycSubmission, Organisation"]
    end
    subgraph Banking["Core banking context"]
        A["Account, JournalEntry, LedgerPosting, Hold, ExternalTransfer"]
    end
    subgraph Credit["Credit context"]
        C["CardApplication, CardAccount, Card, CardStatement, Loan, LoanSchedule"]
    end
    subgraph Wallet["Wallet context"]
        W["WalletAccount, WalletJournal, WalletPayment, BankTransferSaga"]
    end
    subgraph Commerce["Commerce context"]
        O["Product, Cart, Order, Return, Coupon"]
    end
    subgraph Notify["Notification context"]
        N["Notification, Preference, RecipientContact"]
    end
    Identity -->|"identity.events"| Banking
    Identity -->|"identity.events"| Credit
    Wallet -->|"banking.commands"| Banking
    Credit -->|"banking.commands"| Banking
    Banking -->|"banking.events"| Wallet
    Banking -->|"banking.events"| Credit
    Commerce -->|"REST internal payments"| Wallet
```

- **credit-service** consolidates the four card services: card application, scoring (`ScoringEngine`),
  issuance (`CardIssuanceService`), activation/PIN/block (`CardLifecycleService`) and loans share one schema
  `credit` and local transactions.
- **wallet-service** is separate from core-banking because a wallet balance is a different liability with a
  different ledger (`wallet_accounts`, `wallet_journal`, `wallet_postings`) and different limits. The seam is a
  pair of settlement accounts: GL `WALLET_SETTLEMENT` in core-banking and system wallet `BANK_SETTLEMENT`.
- **Anti-corruption via events:** notification keeps `recipient_contacts` as a local read model instead of
  calling identity.
- Upstream/downstream relationships: identity is upstream of everyone (customer status); core-banking is the
  system of record for deposit money and a **saga participant** for wallet and credit.
- Each service is an independent Maven project with duplicated small utilities (outbox, inbox, masking) —
  deliberate duplication over a shared library that would couple releases.

## Interview questions

1. **How do you decide whether two capabilities belong in one service?**
   If they must be updated atomically to keep an invariant, or they always change together, keep them together.
   If they scale, change or fail independently and can tolerate eventual consistency, split them.

2. **Why did FinFlow merge four card services into one?**
   The card lifecycle is one aggregate state machine. Four services meant sagas and eventual consistency for
   steps that need none, plus four deploys for one feature. Merging restored local ACID transactions.

3. **Why is wallet separate from core banking if both hold money?**
   Different regulatory product, ledger, limits and scale profile. They integrate through settlement
   accounts and a saga so each ledger stays balanced on its own.

4. **What is a bounded context vs a microservice?**
   A bounded context is a linguistic/model boundary; a microservice is a deployment unit. One service usually
   implements one context; a context can span several services, but never the reverse without care.

5. **What smells indicate a wrong boundary?**
   Synchronous call chains for every request, shared tables, distributed transactions for simple features, and
   changes that always require deploying two services together.
