import { FormEvent, useState } from "react";
import { api, money, Page } from "../api";
import { Badge, Card, Field, Loading, Select, useAction, useLoad, when } from "../ui";
import type { Account } from "./Bank";
import { Icon } from "../icons";

type Wallet = { walletId: number; balance: number; currency: string; status: string };
type History = { postingId: number; journalType: string; direction: string; amount: number; balanceAfter: number; description?: string; reference?: string; createdAt: string };
type Saga = { sagaId: string; type: string; status: string; failureReason?: string };

export default function WalletPage() {
  const wallets = useLoad(() => api<Wallet[]>("/api/v1/wallets"));
  const wallet = wallets.data?.[0];
  const open = useAction();

  return (
    <>
      <Card title="Wallet" actions={<button className="secondary" onClick={wallets.reload}>Reload</button>}>
        <Loading {...wallets} />
        {wallet ? (
          <div className="row">
            <span className="tile-icon"><Icon name="wallet" /></span>
            <span className="stat" data-testid="wallet-balance">{money(wallet.balance, wallet.currency)}</span>
            <Badge>#{wallet.walletId} · {wallet.status}</Badge>
          </div>
        ) : (
          !wallets.loading && (
            <>
              <p className="muted">You do not have a wallet yet.</p>
              <button
                disabled={open.busy}
                onClick={() => open.run(async () => { await api("/api/v1/wallets", { body: { currency: "INR" } }); await wallets.reload(); }, "Wallet opened")}
              >
                Open INR wallet
              </button>
            </>
          )
        )}
        {open.notice}
      </Card>
      {wallet && <WalletDetail key={wallet.walletId} wallet={wallet} onChange={wallets.reload} />}
    </>
  );
}

function WalletDetail({ wallet, onChange }: { wallet: Wallet; onChange: () => Promise<void> }) {
  const history = useLoad(() => api<Page<History>>(`/api/v1/wallets/${wallet.walletId}/history?limit=20`), [wallet.walletId]);
  const accounts = useLoad(() => api<Page<Account>>("/api/v1/accounts").catch(() => ({ items: [] as Account[] })));
  const refresh = () => Promise.all([onChange(), history.reload()]);

  const [amount, setAmount] = useState("2000");
  const [method, setMethod] = useState("UPI");
  const topUp = useAction();
  const onTopUp = (e: FormEvent) => {
    e.preventDefault();
    topUp.run(async () => {
      await api(`/api/v1/wallets/${wallet.walletId}/top-ups`, {
        idempotent: true,
        body: { amount, paymentMethod: method, paymentReference: `web-${Date.now()}` },
      });
      await refresh();
    }, "Top-up successful");
  };

  const [recipient, setRecipient] = useState("");
  const [sendAmount, setSendAmount] = useState("100");
  const send = useAction();
  const onSend = (e: FormEvent) => {
    e.preventDefault();
    send.run(async () => {
      await api(`/api/v1/wallets/${wallet.walletId}/transfers`, {
        idempotent: true,
        body: { recipientUserId: Number(recipient), amount: sendAmount, note: "Sent from web" },
      });
      await refresh();
    }, "Money sent");
  };

  const accountList = accounts.data?.items ?? [];
  const [accountNumber, setAccountNumber] = useState("");
  const [bankAmount, setBankAmount] = useState("500");
  const [direction, setDirection] = useState("load-from-bank");
  const [saga, setSaga] = useState<Saga>();
  const bank = useAction();
  const onBank = (e: FormEvent) => {
    e.preventDefault();
    const accountId = accountNumber || accountList[0]?.accountNumber;
    bank.run(async () => {
      if (!accountId) throw new Error("Open a bank account first");
      let s = await api<Saga>(`/api/v1/wallets/${wallet.walletId}/${direction}`, {
        idempotent: true,
        body: { accountId, amount: bankAmount },
      });
      setSaga(s);
      // The bank leg runs over Kafka; poll the saga until it settles.
      for (let i = 0; i < 20 && s.status === "PENDING"; i++) {
        await new Promise((r) => setTimeout(r, 1000));
        s = await api<Saga>(`/api/v1/wallets/${wallet.walletId}/bank-transfers/${s.sagaId}`);
        setSaga(s);
      }
      await refresh();
      if (s.status !== "COMPLETED") throw new Error(`Bank transfer ${s.status}${s.failureReason ? `: ${s.failureReason}` : ""}`);
    }, "Bank transfer completed");
  };

  return (
    <>
      <div className="grid">
        <Card title="Top up">
          <form onSubmit={onTopUp}>
            <Field label="Top-up amount" value={amount} onChange={setAmount} />
            <Select label="Payment method" value={method} onChange={setMethod} options={["UPI", "CARD", "NET_BANKING"]} />
            <button disabled={topUp.busy}>Top up</button>
          </form>
          {topUp.notice}
        </Card>
        <Card title="Bank ↔ wallet">
          <form onSubmit={onBank}>
            <Select label="Direction" value={direction} onChange={setDirection} options={[["load-from-bank", "Bank → wallet"], ["unload-to-bank", "Wallet → bank"]]} />
            <Select
              label="Bank account"
              value={accountNumber}
              onChange={setAccountNumber}
              options={[["", accountList.length ? "First account" : "No accounts"], ...accountList.map((a) => [a.accountNumber, `${a.accountNumber} · ${money(a.availableBalance)}`] as [string, string])]}
            />
            <Field label="Bank amount" value={bankAmount} onChange={setBankAmount} />
            <button disabled={bank.busy}>Move money</button>
          </form>
          {saga && <p className="small">Saga {saga.sagaId}: <b data-testid="saga-status">{saga.status}</b></p>}
          {bank.notice}
        </Card>
        <Card title="Send to a FinFlow user">
          <form onSubmit={onSend}>
            <Field label="Recipient user ID" value={recipient} onChange={setRecipient} />
            <Field label="Send amount" value={sendAmount} onChange={setSendAmount} />
            <button disabled={send.busy}>Send</button>
          </form>
          {send.notice}
        </Card>
      </div>
      <Card title="History" actions={<button className="secondary" onClick={history.reload}>Reload</button>}>
        <Loading {...history} />
        <table>
          <thead>
            <tr><th>When</th><th>Type</th><th>Amount</th><th>Balance after</th><th>Description</th></tr>
          </thead>
          <tbody>
            {(history.data?.items ?? []).map((h) => (
              <tr key={h.postingId}>
                <td>{when(h.createdAt)}</td>
                <td>{h.journalType} {h.direction}</td>
                <td>{money(h.amount, wallet.currency)}</td>
                <td>{money(h.balanceAfter, wallet.currency)}</td>
                <td>{h.description ?? h.reference}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>
    </>
  );
}
