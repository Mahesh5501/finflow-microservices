import { FormEvent, useState } from "react";
import { Link } from "react-router-dom";
import { login } from "../api";
import { Icon } from "../icons";
import { Field, useAction } from "../ui";
import AuthLayout from "./AuthLayout";

export default function Login() {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const { run, busy, notice } = useAction();

  const submit = (e: FormEvent) => {
    e.preventDefault();
    run(() => login(email.trim(), password), "Signed in");
  };

  return (
    <AuthLayout title="Welcome back" subtitle="Sign in to continue to FinFlow.">
      <form onSubmit={submit}>
        <Field label="Email" type="email" value={email} onChange={setEmail} placeholder="you@example.com" />
        <Field label="Password" type="password" value={password} onChange={setPassword} />
        <button disabled={busy}>
          Sign in <Icon name="arrow" size={16} />
        </button>
      </form>
      {notice}
      <p className="small muted">
        New here? <Link to="/register">Create an account</Link>
      </p>
    </AuthLayout>
  );
}
