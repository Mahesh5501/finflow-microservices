import { Link, useNavigate } from "react-router-dom";
import { api, can, currentSession, money, Page } from "../api";
import { Icon, IconName } from "../icons";
import { Badge, Card, useLoad, when } from "../ui";

type Wallet = { walletId: number; balance: number; currency: string };
type Account = { accountNumber: string; availableBalance: number; currency: string };
type Profile = { fullName?: string; phone?: string; kycStatus?: string };
type Order = { orderId: number; orderNumber: string; status: string; totalAmount: number; currencyCode: string; createdAt: string };
type Note = { id: number; subject: string; createdAt: string; unread: boolean };

async function safe<T>(p: Promise<T>, fallback: T) {
  try {
    return await p;
  } catch {
    return fallback;
  }
}

function greeting() {
  const h = new Date().getHours();
  return h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : "Good evening";
}

const tiles: [string, IconName, string, string][] = [
  ["/wallet", "wallet", "Top up wallet", "UPI, card or net banking"],
  ["/bank", "bank", "Send money", "Account transfer or payee"],
  ["/shop", "bag", "Go shopping", "Pay from your wallet"],
  ["/sell", "store", "Sell something", "Open your own shop"],
  ["/chat", "chat", "Message a friend", "Real-time chat"],
  ["/videos", "play", "Watch videos", "Or upload your own"],
  ["/credit", "card", "Get a card", "Instant decision"],
  ["/inbox", "bell", "Check inbox", "Every alert in one place"],
];

export default function Home() {
  const s = currentSession()!;
  const navigate = useNavigate();
  const { data } = useLoad(async () => {
    const [wallets, accounts, orders, unread, profile, notes] = await Promise.all([
      safe(api<Wallet[]>("/api/v1/wallets"), []),
      safe(api<Page<Account>>("/api/v1/accounts"), { items: [] }),
      safe(api<Page<Order>>("/api/v1/customer/orders?limit=5"), { items: [] }),
      safe(api<{ unreadCount: number }>("/api/v1/notifications/unread-count"), { unreadCount: 0 }),
      safe(api<Profile>("/api/v1/customers/me"), {} as Profile),
      safe(api<Page<Note>>("/api/v1/notifications?limit=5"), { items: [] }),
    ]);
    return { wallets, accounts: accounts.items, orders: orders.items, unread: unread.unreadCount, profile, notes: notes.items };
  });

  const name = data?.profile.fullName?.split(" ")[0] ?? s.email.split("@")[0];
  const walletTotal = (data?.wallets ?? []).reduce((sum, w) => sum + Number(w.balance), 0);
  const bankTotal = (data?.accounts ?? []).reduce((sum, a) => sum + Number(a.availableBalance), 0);
  const kyc = data?.profile.kycStatus ?? "";

  const steps: { label: string; hint: string; to: string; done: boolean }[] = [
    { label: "Complete your profile", hint: "Name, date of birth, phone and address", to: "/profile", done: !!data?.profile.phone },
    { label: "Verify your identity", hint: "Submit KYC and upload a document", to: "/profile", done: /PENDING|APPROVED|SUBMITTED/.test(kyc) },
    { label: "Get KYC approved", hint: "A bank employee reviews it, then refresh your session", to: "/profile", done: s.customerStatus === "ACTIVE" },
    { label: "Open a bank account", hint: "Savings or current", to: "/bank", done: (data?.accounts.length ?? 0) > 0 },
    { label: "Open your wallet", hint: "Top up and start paying", to: "/wallet", done: (data?.wallets.length ?? 0) > 0 },
    { label: "Place your first order", hint: "Checkout is paid from the wallet", to: "/shop", done: (data?.orders.length ?? 0) > 0 },
  ];
  const doneCount = steps.filter((x) => x.done).length;
  const next = steps.find((x) => !x.done);
  const staff = can("kyc:review");

  return (
    <>
      <section className="hero">
        <h1>
          {greeting()}, {name}
        </h1>
        <p>
          {staff
            ? "You are signed in as staff. Customer KYC submissions are waiting in the staff console."
            : next
              ? `Next step: ${next.label.toLowerCase()}. ${next.hint}.`
              : "You're all set. Everything FinFlow offers is unlocked."}
        </p>
        <div className="row">
          {staff ? (
            <button className="light" onClick={() => navigate("/staff")}>
              Open staff console <Icon name="arrow" size={16} />
            </button>
          ) : next ? (
            <button className="light" onClick={() => navigate(next.to)}>
              {next.label} <Icon name="arrow" size={16} />
            </button>
          ) : (
            <button className="light" onClick={() => navigate("/shop")}>
              Go shopping <Icon name="arrow" size={16} />
            </button>
          )}
          <button className="outline" onClick={() => navigate("/inbox")}>
            <Icon name="bell" size={16} /> {data?.unread ?? 0} unread
          </button>
        </div>
      </section>

      <div className="stats">
        <Stat icon="wallet" label="Wallet balance" value={money(walletTotal)} to="/wallet" />
        <Stat icon="bank" label="Bank balance" value={money(bankTotal)} to="/bank" />
        <Stat icon="package" label="Recent orders" value={String(data?.orders.length ?? 0)} to="/orders" />
        <Stat icon="bell" label="Unread alerts" value={String(data?.unread ?? 0)} to="/inbox" />
      </div>

      <div className="grid">
        {!staff && (
          <Card title="Getting started" actions={<span className="small muted">{doneCount} of {steps.length} done</span>}>
            <div className="progress">
              <span style={{ width: `${(doneCount / steps.length) * 100}%` }} />
            </div>
            <div className="steps">
              {steps.map((step, i) => (
                <Link key={step.label} to={step.to} className={step.done ? "step done" : step === next ? "step next" : "step"}>
                  <span className="mark">{step.done ? <Icon name="check" size={14} /> : i + 1}</span>
                  <span className="grow">
                    <strong>{step.label}</strong>
                    <span className="small muted">{step.hint}</span>
                  </span>
                  <Icon name="arrow" size={16} />
                </Link>
              ))}
            </div>
          </Card>
        )}
        <Card title="Recent activity">
          {(data?.notes ?? []).length === 0 && <p className="muted">Nothing yet. Your alerts will show up here.</p>}
          <div className="steps">
            {(data?.notes ?? []).map((n) => (
              <Link key={n.id} to="/inbox" className="step">
                <span className="tile-icon">
                  <Icon name="bell" size={16} />
                </span>
                <span className="grow">
                  <strong>{n.subject}</strong>
                  <span className="small muted">{when(n.createdAt)}</span>
                </span>
                {n.unread && <Badge>new</Badge>}
              </Link>
            ))}
          </div>
          {(data?.orders ?? []).slice(0, 3).map((o) => (
            <div key={o.orderId} className="row">
              <Icon name="package" />
              <span style={{ flex: 1 }}>{o.orderNumber} · {money(o.totalAmount, o.currencyCode)}</span>
              <Badge>{o.status}</Badge>
            </div>
          ))}
        </Card>
      </div>

      <Card title="Quick actions">
        <div className="tiles">
          {tiles.map(([to, icon, title, hint]) => (
            <Link key={title} to={to} className="tile">
              <span className="tile-icon">
                <Icon name={icon} />
              </span>
              <strong>{title}</strong>
              <span>{hint}</span>
            </Link>
          ))}
        </div>
      </Card>
    </>
  );
}

function Stat({ icon, label, value, to }: { icon: IconName; label: string; value: string; to: string }) {
  return (
    <Link to={to} className="card stat-card" style={{ textDecoration: "none", color: "inherit" }}>
      <span className="tile-icon">
        <Icon name={icon} />
      </span>
      <span>
        <div className="label">{label}</div>
        <div className="value">{value}</div>
      </span>
    </Link>
  );
}
