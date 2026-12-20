import { ReactNode } from "react";
import { Icon, IconName } from "../icons";

const features: [IconName, string][] = [
  ["bank", "Bank accounts"],
  ["wallet", "Instant wallet"],
  ["bag", "Shop & sell"],
  ["card", "Cards & loans"],
  ["chat", "Live chat"],
  ["play", "Video streaming"],
];

export default function AuthLayout({ title, subtitle, children }: { title: string; subtitle: string; children: ReactNode }) {
  return (
    <div className="auth-page">
      <section className="auth-art">
        <span className="blob b1" />
        <span className="blob b2" />
        <span className="blob b3" />
        <div className="brand">
          <span className="logo">
            <Icon name="spark" size={20} />
          </span>
          <span>FinFlow</span>
        </div>
        <h1>One account for your money, shopping and friends.</h1>
        <p>Bank, pay, shop, sell, chat and watch, all with the same sign-in.</p>
        <div className="features">
          {features.map(([icon, label]) => (
            <div key={label} className="feature">
              <Icon name={icon} />
              {label}
            </div>
          ))}
        </div>
      </section>
      <section className="auth-form">
        <div className="auth-card">
          <div>
            <h2>{title}</h2>
            <p className="muted">{subtitle}</p>
          </div>
          {children}
        </div>
      </section>
    </div>
  );
}
