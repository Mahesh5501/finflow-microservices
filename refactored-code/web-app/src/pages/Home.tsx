import { Link } from "react-router-dom";
import { api, currentSession, money, Page } from "../api";
import { Card, useLoad } from "../ui";

type Wallet = { walletId: number; balance: number; currency: string };
type Account = { accountNumber: string; availableBalance: number; currency: string };

async function safe<T>(p: Promise<T>, fallback: T) {
  try {
    return await p;
  } catch {
    return fallback;
  }
}

export default function Home() {
  const s = currentSession()!;
  const { data } = useLoad(async () => {
    const [wallets, accounts, orders, unread, videos] = await Promise.all([
      safe(api<Wallet[]>("/api/v1/wallets"), []),
      safe(api<Page<Account>>("/api/v1/accounts"), { items: [] }),
      safe(api<Page<unknown>>("/api/v1/customer/orders?limit=50"), { items: [] }),
      safe(api<{ unreadCount: number }>("/api/v1/notifications/unread-count"), { unreadCount: 0 }),
      safe(api<unknown[]>("/api/v1/videos/mine"), []),
    ]);
    return { wallets, accounts: accounts.items, orders: orders.items.length, unread: unread.unreadCount, videos: videos.length };
  });

  return (
    <>
      <Card title={`Welcome, ${s.email}`}>
        <p className="muted">
          One login for banking, the wallet, shopping, cards and loans, chat and videos. Every service is reached through the
          API gateway.
        </p>
        {s.customerStatus !== "ACTIVE" && !s.permissions.includes("kyc:review") && (
          <p className="notice error">
            Your customer status is {s.customerStatus ?? "unknown"}. Complete <Link to="/profile">Profile & KYC</Link> to open bank
            accounts.
          </p>
        )}
      </Card>
      <div className="grid">
        <Card title="Wallets">
          {data?.wallets.length ? (
            data.wallets.map((w) => (
              <div key={w.walletId} className="stat">
                {money(w.balance, w.currency)}
              </div>
            ))
          ) : (
            <p className="muted">No wallet yet</p>
          )}
        </Card>
        <Card title="Bank accounts">
          {data?.accounts.length ? (
            data.accounts.map((a) => (
              <div key={a.accountNumber}>
                {a.accountNumber}: <b>{money(a.availableBalance, a.currency)}</b>
              </div>
            ))
          ) : (
            <p className="muted">No account yet</p>
          )}
        </Card>
        <Card title="Activity">
          <div>Orders: {data?.orders ?? 0}</div>
          <div>My videos: {data?.videos ?? 0}</div>
          <div>Unread notifications: {data?.unread ?? 0}</div>
        </Card>
      </div>
    </>
  );
}
