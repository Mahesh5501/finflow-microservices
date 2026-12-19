# Commerce Service — Postman

**Collection:** `commerce-service.postman_collection.json`
**Port:** `18083` · variable `baseUrl`

## Import

1. Import this collection. The shared environment is [FinFlow-Local.postman_environment.json](../../support/postman/FinFlow-Local.postman_environment.json).
2. Get tokens from the identity-service collection:
   - `accessToken`: a customer token with `commerce:read` and `commerce:write`.
   - `merchantToken`: a seller token with `commerce:merchant` whose `organisationIds` contains the seller org.
   - An `admin:all` token works in either variable.
3. For wallet payments, the customer needs a funded wallet (wallet-service collection).

## Collection layout

| Folder | Token | Purpose |
|--------|-------|---------|
| **01 Health** | none / customer | Actuator health, dependency checks |
| **02 Merchant - Catalogue** | `merchantToken` | Create category and product, patch product |
| **03 Merchant - Coupons** | `merchantToken` | Create coupon |
| **04 Customer - Catalogue** | `accessToken` | Categories, search, product detail |
| **05 Customer - Cart & checkout** | `accessToken` | Cart CRUD; checkout returns `{ "orders": [...] }` |
| **06 Customer - Orders & payment** | `accessToken` | Direct order, cursor list, get, pay, cancel |
| **07 Merchant - Orders & fulfilment** | `merchantToken` | Cursor list, get, start/complete fulfilment |
| **08 Customer - Returns** | `accessToken` | Request and list returns |
| **09 Merchant - Returns** | `merchantToken` | Approve, reject, complete (refund + restock) |

## Happy path

1. **02** Create category, then product (saves `categoryId`, `productId`, `sellerId`).
2. **03** Create coupon (optional, saves `couponCode`).
3. **05** Add item, then Checkout (saves `orderId`).
4. **06** Get / pay / cancel as needed.
5. **07** Start and complete fulfilment.
6. **08** Request return, then **09** approve and complete.

## Variables

| Variable | Set by |
|----------|--------|
| `baseUrl` | default `http://localhost:18083` |
| `accessToken`, `merchantToken` | you |
| `sellerId`, `categoryId`, `productId`, `couponCode`, `orderId`, `returnId` | test scripts |
| `nextCursor` | "List orders" test script; enable the `cursor` query param to fetch the next page |

`Idempotency-Key` and `X-Correlation-Id` headers use `{{$guid}}`, so every send is a new request. To exercise a
replay, replace the key with a fixed value and send twice.

## Rules (match the code)

- Merchants never send a seller id in the body; it comes from the token's organisations.
- Cart checkout creates **one order per seller** in a single call.
- `paymentOutcome` (`APPROVED` / `DECLINED` / `UNCERTAIN`) is honoured only with `payment.provider=simulated`.
- Errors are RFC 7807 `application/problem+json` with `code` and `correlationId`.
