# FinFlow web app

React (Vite + TypeScript) front end for every FinFlow product. The browser talks only to this origin. The dev server forwards `/api` and `/ws` to the API gateway (`GATEWAY_URL`, default `http://localhost:18080`), so no CORS setup is needed.

## Run

In Docker, `../start.sh` (or `../start.cmd`) builds this app into an nginx image and serves it on http://localhost:8080. nginx forwards `/api` and `/ws` to the gateway container. For development with hot reload:

```bash
../start.sh                     # start the full backend and web app, or start backend peers individually
../start.sh api-gateway
../start.sh identity-service
npm install
npm run dev                     # http://localhost:5173
```

`npm run build` type-checks and writes `dist/`.

## Navigation

- Sidebar grouped by product (Overview, Money, Shopping, Social, Account) with an unread count on Inbox.
- **Ctrl+K** (or "Jump to…") opens a command palette for pages and common actions; arrow keys and Enter to go.
- The dashboard shows balances, a getting-started checklist that points at the next step, recent activity and quick actions.
- Light and dark themes (moon/sun button, remembered per browser). Below 960 px the sidebar becomes a slide-in menu.
- Status badges are coloured by meaning: green done, amber waiting, red failed.

## Screens

| Page | Services behind it |
|---|---|
| Register, sign in | identity (the verification token is applied automatically while mail is disabled) |
| Profile & KYC | identity: profile, KYC submission, document upload |
| Staff | identity: KYC review queue (needs `kyc:review`, e.g. the bootstrap employee in `../.env`) |
| Bank | banking: open account, deposit/withdraw, transfer, payees, statement |
| Wallet | wallet: top-up, send to a user, bank load/unload (Kafka saga with banking), history |
| Shop, Orders | commerce: search, cart, checkout paid from the wallet, tracking |
| Sell | identity (create shop = organisation) and commerce merchant APIs |
| Cards & loans | credit: card application, loan quote and application |
| Chat | chat: REST plus the `/ws/chat` socket (token in `access_token`) |
| Videos | streaming: upload, publish, search, playback |
| Inbox | notification: events from every service |

Opening a bank account needs KYC approved by staff, then "Refresh session" so the new status is in the token. Selling needs a shop; the merchant permission arrives with the refreshed token.

## Test

With the backend and `npm run dev` running:

```bash
node e2e/api-smoke.mjs                       # 23 API checks through the proxy
npx playwright install chromium              # once
npm run test:e2e                             # full journey: customer, seller and staff
```

The journey registers two new users per run. Identity allows 10 registrations per 10 minutes from one IP.
