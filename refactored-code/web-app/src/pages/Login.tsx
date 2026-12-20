import { FormEvent, useState } from "react";
import { Link } from "react-router-dom";
import { login } from "../api";
import { Card, Field, useAction } from "../ui";

export default function Login() {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const { run, busy, notice } = useAction();

  const submit = (e: FormEvent) => {
    e.preventDefault();
    run(() => login(email.trim(), password), "Signed in");
  };

  return (
    <div className="auth">
      <h1>FinFlow</h1>
      <Card title="Sign in">
        <form onSubmit={submit}>
          <Field label="Email" type="email" value={email} onChange={setEmail} />
          <Field label="Password" type="password" value={password} onChange={setPassword} />
          <button disabled={busy}>Sign in</button>
        </form>
        {notice}
        <p className="small">
          New here? <Link to="/register">Create an account</Link>
        </p>
      </Card>
    </div>
  );
}
