import { FormEvent, useState } from "react";
import { api, money, Page } from "../api";
import { Card, Field, Select, useAction, useLoad } from "../ui";
import type { Account } from "./Bank";

type CardApp = { id: number; status: string; score?: number; productTier?: string; approvedLimit?: number; apr?: number; decisionReason?: string };
type CardView = { id: number; maskedPan: string; status: string; expiryMonth: number; expiryYear: number; creditLimit?: number };
type Quote = { emi?: number; monthlyInstalment?: number; totalInterest?: number; totalPayable?: number };
type LoanApp = { id: number; status: string; principal: number; tenureMonths: number; decisionReason?: string };

function items<T>(value: T[] | Page<T> | undefined): T[] {
  if (!value) return [];
  return Array.isArray(value) ? value : value.items;
}

export default function Credit() {
  const apps = useLoad(() => api<CardApp[] | Page<CardApp>>("/api/v1/card-applications"));
  const cards = useLoad(() => api<CardView[] | Page<CardView>>("/api/v1/cards"));
  const loans = useLoad(() => api<LoanApp[] | Page<LoanApp>>("/api/v1/loan-applications"));
  const accounts = useLoad(() => api<Page<Account>>("/api/v1/accounts").catch(() => ({ items: [] as Account[] })));

  const [income, setIncome] = useState("1200000");
  const [employment, setEmployment] = useState("SALARIED");
  const [dob, setDob] = useState("1990-01-15");
  const [limit, setLimit] = useState("50000");
  const apply = useAction();
  const onApply = (e: FormEvent) => {
    e.preventDefault();
    apply.run(async () => {
      const r = await api<CardApp>("/api/v1/card-applications", {
        idempotent: true,
        body: { annualIncome: income, employmentType: employment, dateOfBirth: dob, existingMonthlyObligations: "0", requestedLimit: limit, currency: "INR" },
      });
      await Promise.all([apps.reload(), cards.reload()]);
      if (r.status === "REJECTED") throw new Error(`Card application rejected: ${r.decisionReason ?? ""}`);
    }, "Card application decided");
  };

  const [principal, setPrincipal] = useState("200000");
  const [tenure, setTenure] = useState("24");
  const [quote, setQuote] = useState<Quote>();
  const quoteAction = useAction();
  const onQuote = (e: FormEvent) => {
    e.preventDefault();
    quoteAction.run(async () => {
      setQuote(await api<Quote>("/api/v1/loans/quote", { body: { principal, annualRate: "0.12", tenureMonths: Number(tenure) } }));
    }, "Quote ready");
  };

  const loanApply = useAction();
  const onLoan = () =>
    loanApply.run(async () => {
      const account = accounts.data?.items[0];
      if (!account) throw new Error("Open a bank account first; the loan is paid into it");
      await api("/api/v1/loan-applications", {
        idempotent: true,
        body: {
          principal,
          tenureMonths: Number(tenure),
          purpose: "Home improvement",
          monthlyIncome: String(Math.round(Number(income) / 12)),
          existingMonthlyEmi: "0",
          employmentType: employment,
          dateOfBirth: dob,
          disbursementAccountId: account.accountNumber,
          currency: "INR",
        },
      });
      await loans.reload();
    }, "Loan application submitted");

  const emi = quote?.emi ?? quote?.monthlyInstalment;

  return (
    <>
      <div className="grid">
        <Card title="Apply for a credit card">
          <form onSubmit={onApply}>
            <Field label="Annual income" value={income} onChange={setIncome} />
            <Select label="Employment" value={employment} onChange={setEmployment} options={["SALARIED", "SELF_EMPLOYED", "RETIRED", "STUDENT", "UNEMPLOYED"]} />
            <Field label="Date of birth" type="date" value={dob} onChange={setDob} />
            <Field label="Requested limit" value={limit} onChange={setLimit} />
            <button disabled={apply.busy}>Apply</button>
          </form>
          {apply.notice}
        </Card>
        <Card title="Loan">
          <form onSubmit={onQuote}>
            <Field label="Principal" value={principal} onChange={setPrincipal} />
            <Field label="Tenure (months)" value={tenure} onChange={setTenure} />
            <button disabled={quoteAction.busy}>Get quote (12% APR)</button>
          </form>
          {quote && (
            <p data-testid="loan-quote">
              EMI <b>{money(emi)}</b> · interest {money(quote.totalInterest)} · total {money(quote.totalPayable)}
            </p>
          )}
          <button className="secondary" disabled={loanApply.busy} onClick={onLoan}>Apply for this loan</button>
          {quoteAction.notice}
          {loanApply.notice}
        </Card>
      </div>
      <div className="grid">
        <Card title="Card applications">
          {items(apps.data).map((a) => (
            <div key={a.id} data-testid="card-application">
              #{a.id} <b>{a.status}</b> {a.productTier} · score {a.score ?? "-"} · limit {money(a.approvedLimit)} {a.decisionReason && `· ${a.decisionReason}`}
            </div>
          ))}
          {items(apps.data).length === 0 && <p className="muted">No applications.</p>}
        </Card>
        <Card title="My cards">
          {items(cards.data).map((c) => (
            <div key={c.id}>{c.maskedPan} · {String(c.expiryMonth).padStart(2, "0")}/{c.expiryYear} · <b>{c.status}</b></div>
          ))}
          {items(cards.data).length === 0 && <p className="muted">No cards yet.</p>}
        </Card>
        <Card title="Loan applications">
          {items(loans.data).map((l) => (
            <div key={l.id}>#{l.id} {money(l.principal)} / {l.tenureMonths}m · <b>{l.status}</b></div>
          ))}
          {items(loans.data).length === 0 && <p className="muted">No loan applications.</p>}
        </Card>
      </div>
    </>
  );
}
