import { FormEvent, useState } from "react";
import { api, money, Page } from "../api";
import { Card, Field, Loading, Select, useAction, useLoad, when } from "../ui";

export type Account = {
  id: number;
  accountNumber: string;
  type: string;
  currency: string;
  status: string;
  ledgerBalance: number;
  availableBalance: number;
};
type Txn = { id?: number; transactionId?: number; type?: string; direction?: string; amount: number; balanceAfter?: number; narrative?: string; createdAt?: string; postedAt?: string; reference?: string };
type Payee = { id: number; nickname: string; beneficiaryName: string; ifsc: string; accountNumberMasked?: string; accountNumber?: string };

export default function Bank() {
  const accounts = useLoad(() => api<Page<Account>>("/api/v1/accounts"));
  const [selected, setSelected] = useState<string>("");
  const list = accounts.data?.items ?? [];
  const account = list.find((a) => String(a.id) === selected) ?? list[0];

  const [type, setType] = useState("SAVINGS");
  const open = useAction();
  const onOpen = (e: FormEvent) => {
    e.preventDefault();
    open.run(async () => {
      const a = await api<Account>("/api/v1/accounts", { body: { type, currency: "INR" } });
      await accounts.reload();
      setSelected(String(a.id));
    }, "Account opened");
  };

  return (
    <>
      <div className="grid">
        <Card title="Open an account">
          <form onSubmit={onOpen}>
            <Select label="Account type" value={type} onChange={setType} options={["SAVINGS", "CURRENT"]} />
            <button disabled={open.busy}>Open account</button>
          </form>
          {open.notice}
        </Card>
        <Card title="My accounts" actions={<button className="secondary" onClick={accounts.reload}>Reload</button>}>
          <Loading {...accounts} />
          {list.length === 0 && !accounts.loading && <p className="muted">No accounts yet.</p>}
          <table>
            <tbody>
              {list.map((a) => (
                <tr key={a.id} onClick={() => setSelected(String(a.id))} style={{ cursor: "pointer", fontWeight: a.id === account?.id ? 600 : 400 }}>
                  <td data-testid="account-number">{a.accountNumber}</td>
                  <td>{a.type}</td>
                  <td data-testid="account-balance">{money(a.availableBalance, a.currency)}</td>
                  <td><span className="badge">{a.status}</span></td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      </div>
      {account && <AccountDetail key={account.id} account={account} onChange={accounts.reload} />}
    </>
  );
}

function AccountDetail({ account, onChange }: { account: Account; onChange: () => Promise<void> }) {
  const txns = useLoad(() => api<Page<Txn>>(`/api/v1/accounts/${account.id}/transactions?limit=20`), [account.id]);
  const payees = useLoad(() => api<Payee[] | Page<Payee>>(`/api/v1/accounts/${account.id}/beneficiaries`), [account.id]);
  const refresh = async () => {
    await Promise.all([onChange(), txns.reload()]);
  };

  const [amount, setAmount] = useState("5000");
  const [kind, setKind] = useState("deposits");
  const cash = useAction();
  const onCash = (e: FormEvent) => {
    e.preventDefault();
    cash.run(async () => {
      await api(`/api/v1/transactions/${kind}`, {
        idempotent: true,
        body: { accountNumber: account.accountNumber, amount, currency: account.currency, narrative: kind === "deposits" ? "Cash deposit" : "Cash withdrawal" },
      });
      await refresh();
    }, kind === "deposits" ? "Deposit posted" : "Withdrawal posted");
  };

  const [to, setTo] = useState("");
  const [transferAmount, setTransferAmount] = useState("100");
  const transfer = useAction();
  const onTransfer = (e: FormEvent) => {
    e.preventDefault();
    transfer.run(async () => {
      await api("/api/v1/transactions/transfers", {
        idempotent: true,
        body: { fromAccountNumber: account.accountNumber, toAccountNumber: to.trim(), amount: transferAmount, currency: account.currency, narrative: "Transfer" },
      });
      await refresh();
    }, "Transfer completed");
  };

  const [nickname, setNickname] = useState("Landlord");
  const [payeeName, setPayeeName] = useState("Ravi Kumar");
  const [ifsc, setIfsc] = useState("HDFC0001234");
  const [payeeAccount, setPayeeAccount] = useState("123456789012");
  const addPayee = useAction();
  const onAddPayee = (e: FormEvent) => {
    e.preventDefault();
    addPayee.run(async () => {
      await api(`/api/v1/accounts/${account.id}/beneficiaries`, {
        body: { nickname, beneficiaryName: payeeName, ifsc, accountNumber: payeeAccount },
      });
      await payees.reload();
    }, "Payee added");
  };
  const pay = useAction();
  const payPayee = (p: Payee) =>
    pay.run(async () => {
      await api(`/api/v1/accounts/${account.id}/beneficiaries/${p.id}/transfers`, {
        idempotent: true,
        body: { amount: "250", narrative: `Payment to ${p.nickname}` },
      });
      await refresh();
    }, `Paid INR 250.00 to ${p.nickname}`);

  const payeeList = Array.isArray(payees.data) ? payees.data : payees.data?.items ?? [];

  return (
    <>
      <div className="grid">
        <Card title={`Deposit or withdraw · ${account.accountNumber}`}>
          <form onSubmit={onCash}>
            <Select label="Action" value={kind} onChange={setKind} options={[["deposits", "Deposit"], ["withdrawals", "Withdraw"]]} />
            <Field label="Amount" value={amount} onChange={setAmount} />
            <button disabled={cash.busy}>Submit</button>
          </form>
          {cash.notice}
        </Card>
        <Card title="Transfer to another account">
          <form onSubmit={onTransfer}>
            <Field label="To account number" value={to} onChange={setTo} placeholder="12 digits" />
            <Field label="Transfer amount" value={transferAmount} onChange={setTransferAmount} />
            <button disabled={transfer.busy}>Transfer</button>
          </form>
          {transfer.notice}
        </Card>
        <Card title="Payees">
          <form onSubmit={onAddPayee}>
            <Field label="Nickname" value={nickname} onChange={setNickname} />
            <Field label="Payee name" value={payeeName} onChange={setPayeeName} />
            <Field label="IFSC" value={ifsc} onChange={setIfsc} />
            <Field label="Payee account number" value={payeeAccount} onChange={setPayeeAccount} />
            <button disabled={addPayee.busy}>Add payee</button>
          </form>
          {addPayee.notice}
          {pay.notice}
          {payeeList.map((p) => (
            <div key={p.id} className="row">
              <span>{p.nickname} · {p.beneficiaryName} · {p.ifsc} {p.accountNumberMasked ?? p.accountNumber}</span>
              <button className="secondary" onClick={() => payPayee(p)}>Pay 250</button>
            </div>
          ))}
        </Card>
      </div>
      <Card title="Statement" actions={<button className="secondary" onClick={txns.reload}>Reload</button>}>
        <Loading {...txns} />
        <table>
          <thead>
            <tr><th>When</th><th>Type</th><th>Amount</th><th>Balance after</th><th>Narrative</th></tr>
          </thead>
          <tbody>
            {(txns.data?.items ?? []).map((t, i) => (
              <tr key={t.id ?? t.transactionId ?? i}>
                <td>{when(t.createdAt ?? t.postedAt)}</td>
                <td>{t.type} {t.direction}</td>
                <td>{money(t.amount, account.currency)}</td>
                <td>{money(t.balanceAfter, account.currency)}</td>
                <td>{t.narrative ?? t.reference}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>
    </>
  );
}
