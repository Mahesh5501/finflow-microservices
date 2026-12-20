import { FormEvent, useState } from "react";
import { Link } from "react-router-dom";
import { api, login } from "../api";
import { Card, Field, Notice, useAction } from "../ui";

export default function Register() {
  const [fullName, setFullName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [needsMail, setNeedsMail] = useState(false);
  const [verifyToken, setVerifyToken] = useState("");
  const { run, busy, notice } = useAction();

  const submit = (e: FormEvent) => {
    e.preventDefault();
    run(async () => {
      const res = await api<{ token?: string }>("/api/v1/auth/register", {
        body: { fullName, email: email.trim(), password },
      });
      // With mail disabled identity returns the verification token directly; otherwise it is in Mailpit.
      if (!res.token) {
        setNeedsMail(true);
        return;
      }
      await api("/api/v1/auth/verify-email", { body: { token: res.token } });
      await login(email.trim(), password);
    }, "Account created");
  };

  const verify = (e: FormEvent) => {
    e.preventDefault();
    run(async () => {
      await api("/api/v1/auth/verify-email", { body: { token: verifyToken.trim() } });
      await login(email.trim(), password);
    }, "Email verified");
  };

  return (
    <div className="auth">
      <h1>FinFlow</h1>
      <Card title="Create account">
        {!needsMail ? (
          <form onSubmit={submit}>
            <Field label="Full name" value={fullName} onChange={setFullName} />
            <Field label="Email" type="email" value={email} onChange={setEmail} />
            <Field label="Password" type="password" value={password} onChange={setPassword} placeholder="8 characters or more" />
            <button disabled={busy}>Create account</button>
          </form>
        ) : (
          <form onSubmit={verify}>
            <Notice ok>Check your email (Mailpit on localhost:8025) for the verification token.</Notice>
            <Field label="Verification token" value={verifyToken} onChange={setVerifyToken} />
            <button disabled={busy}>Verify and sign in</button>
          </form>
        )}
        {notice}
        <p className="small">
          Already registered? <Link to="/">Sign in</Link>
        </p>
      </Card>
    </div>
  );
}
