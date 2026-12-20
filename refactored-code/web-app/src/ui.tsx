import { ReactNode, useCallback, useEffect, useState } from "react";
import { message } from "./api";

export function useLoad<T>(loader: () => Promise<T>, deps: unknown[] = []) {
  const [data, setData] = useState<T | undefined>();
  const [error, setError] = useState<string>();
  const [loading, setLoading] = useState(true);
  const reload = useCallback(async () => {
    setLoading(true);
    try {
      setData(await loader());
      setError(undefined);
    } catch (e) {
      setError(message(e));
    } finally {
      setLoading(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);
  useEffect(() => {
    reload();
  }, [reload]);
  return { data, error, loading, reload, setData };
}

/** Runs an action and reports success or the API error under the form. */
export function useAction() {
  const [status, setStatus] = useState<{ ok: boolean; text: string }>();
  const [busy, setBusy] = useState(false);
  const run = async (action: () => Promise<unknown>, success: string) => {
    setBusy(true);
    setStatus(undefined);
    try {
      await action();
      setStatus({ ok: true, text: success });
      return true;
    } catch (e) {
      setStatus({ ok: false, text: message(e) });
      return false;
    } finally {
      setBusy(false);
    }
  };
  const notice = status ? <Notice ok={status.ok}>{status.text}</Notice> : null;
  return { run, busy, notice };
}

export function Notice({ ok, children }: { ok: boolean; children: ReactNode }) {
  return (
    <p className={ok ? "notice ok" : "notice error"} role={ok ? "status" : "alert"}>
      {children}
    </p>
  );
}

export function Card({ title, children, actions }: { title: string; children: ReactNode; actions?: ReactNode }) {
  return (
    <section className="card" aria-label={title}>
      <header>
        <h2>{title}</h2>
        {actions}
      </header>
      {children}
    </section>
  );
}

export function Field({
  label,
  value,
  onChange,
  type = "text",
  placeholder,
  required = true,
}: {
  label: string;
  value: string;
  onChange: (v: string) => void;
  type?: string;
  placeholder?: string;
  required?: boolean;
}) {
  return (
    <label>
      {label}
      <input type={type} value={value} placeholder={placeholder} required={required} onChange={(e) => onChange(e.target.value)} />
    </label>
  );
}

export function Select({
  label,
  value,
  onChange,
  options,
}: {
  label: string;
  value: string;
  onChange: (v: string) => void;
  options: (string | [string, string])[];
}) {
  return (
    <label>
      {label}
      <select value={value} onChange={(e) => onChange(e.target.value)}>
        {options.map((o) => {
          const [v, text] = Array.isArray(o) ? o : [o, o];
          return (
            <option key={v} value={v}>
              {text}
            </option>
          );
        })}
      </select>
    </label>
  );
}

export function Loading({ error, loading }: { error?: string; loading: boolean }) {
  if (error) return <Notice ok={false}>{error}</Notice>;
  return loading ? <p className="muted">Loading…</p> : null;
}

export function when(value?: string) {
  return value ? new Date(value).toLocaleString() : "-";
}
