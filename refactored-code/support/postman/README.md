# FinFlow Postman collections

Import the collection for the service you want to test. Each file includes a direct `baseUrl` and a health request. Import the optional [FinFlow Local environment](FinFlow-Local.postman_environment.json) to share an Identity token across collections using `sharedAccessToken`. An explicit collection `accessToken` takes precedence.

| Collection | Port | Suggested starting point |
|---|---:|---|
| [Combined E2E (seven-service workflow)](FinFlow-Combined-E2E.postman_collection.json) | 18080 | Covers the existing gateway workflows; chat and streaming are not in this collection. Run folders `00` → `06` in order |
| [api-gateway](../../api-gateway/postman/api-gateway.postman_collection.json) | 18080 | Health and Edge, then Routed requests with each target service running |
| [identity-service](../../identity-service/postman/identity-service.postman_collection.json) | 18081 | Register, verify email, then log in |
| [wallet-service](../../wallet-service/postman/wallet-service.postman_collection.json) | 18082 | Create or open a wallet, then top up |
| [commerce-service](../../commerce-service/postman/commerce-service.postman_collection.json) | 18083 | Health and customer catalogue, then seed products with a merchant token |
| [notification-service](../../notification-service/postman/notification-service.postman_collection.json) | 18084 | List inbox and notification preferences |
| [banking-service](../../banking-service/postman/banking-service.postman_collection.json) | 18085 | Open an account for a KYC-approved customer |
| [credit-service](../../credit-service/postman/credit-service.postman_collection.json) | 18086 | Quote a loan or list card applications |

## Authentication and fixtures

- Run Login in Identity and copy the access token from the response or collection variables. Verify email with the token from Mailpit at `http://localhost:8025` or the response token when Identity exposes local development tokens.
- Set `accessToken` in the target collection or `sharedAccessToken` in the optional environment. Set service-specific employee, admin, merchant, or internal tokens on the collections that use them. Keep credentials local to Postman.
- Use disposable data for mutations. Run dependent requests in order and check the IDs saved under Collection Variables. Use different fixtures for mutually exclusive actions such as approve/reject and fulfil/cancel.
- Bank-to-wallet transfers, bank-backed card payments, and loan disbursements or repayments require banking-service, Kafka, and an eligible account. A `202 Accepted` confirms submission. Read the current state after messaging completes.
- For a replay check, use a fixed `Idempotency-Key` and resend the same resolved body. Keep generated body values fixed too.

## Newman health example

```powershell
npx --yes --package=newman@6.2.1 newman run api-gateway/postman/api-gateway.postman_collection.json --folder Health
```
