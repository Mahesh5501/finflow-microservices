import { useEffect, useState } from "react";
import { NavLink, Navigate, Route, Routes, useLocation, useNavigate } from "react-router-dom";
import { api, can, currentSession, logout, onSession, refreshSession, Session } from "./api";
import Login from "./pages/Login";
import Register from "./pages/Register";
import Home from "./pages/Home";
import Profile from "./pages/Profile";
import Staff from "./pages/Staff";
import Bank from "./pages/Bank";
import Wallet from "./pages/Wallet";
import Shop from "./pages/Shop";
import Orders from "./pages/Orders";
import Sell from "./pages/Sell";
import Credit from "./pages/Credit";
import Chat from "./pages/Chat";
import Videos from "./pages/Videos";
import Inbox from "./pages/Inbox";

export default function App() {
  const [session, setSession] = useState<Session | null>(currentSession());
  useEffect(() => {
    const off = onSession(setSession);
    return () => {
      off();
    };
  }, []);

  if (!session) {
    return (
      <Routes>
        <Route path="/register" element={<Register />} />
        <Route path="*" element={<Login />} />
      </Routes>
    );
  }
  return <Shell session={session} />;
}

function Shell({ session }: { session: Session }) {
  const navigate = useNavigate();
  const location = useLocation();
  const [unread, setUnread] = useState(0);

  useEffect(() => {
    let stop = false;
    const poll = () =>
      api<{ unreadCount: number }>("/api/v1/notifications/unread-count")
        .then((r) => !stop && setUnread(r.unreadCount))
        .catch(() => undefined);
    poll();
    const timer = setInterval(poll, 5000);
    return () => {
      stop = true;
      clearInterval(timer);
    };
  }, [session.userId]);

  const links: [string, string][] = [
    ["/", "Home"],
    ["/bank", "Bank"],
    ["/wallet", "Wallet"],
    ["/shop", "Shop"],
    ["/orders", "Orders"],
    ["/sell", "Sell"],
    ["/credit", "Cards & loans"],
    ["/chat", "Chat"],
    ["/videos", "Videos"],
    ["/inbox", `Inbox${unread ? ` (${unread})` : ""}`],
    ["/profile", "Profile & KYC"],
  ];
  if (can("kyc:review")) links.push(["/staff", "Staff"]);

  return (
    <div className="layout">
      <aside>
        <h1>FinFlow</h1>
        <p className="muted small">
          {session.email}
          <br />
          User #{session.userId} · {session.customerStatus ?? session.roles.join(", ")}
        </p>
        <nav>
          {links.map(([to, label]) => (
            <NavLink key={to} to={to} end={to === "/"}>
              {label}
            </NavLink>
          ))}
        </nav>
        <button className="secondary" onClick={() => refreshSession()}>
          Refresh session
        </button>
        <button
          className="secondary"
          onClick={async () => {
            await logout();
            navigate("/");
          }}
        >
          Sign out
        </button>
      </aside>
      {/* Keyed by navigation so clicking the current page's link reloads its data. */}
      <main key={location.key}>
        <Routes>
          <Route path="/" element={<Home />} />
          <Route path="/bank" element={<Bank />} />
          <Route path="/wallet" element={<Wallet />} />
          <Route path="/shop" element={<Shop />} />
          <Route path="/orders" element={<Orders />} />
          <Route path="/sell" element={<Sell />} />
          <Route path="/credit" element={<Credit />} />
          <Route path="/chat" element={<Chat />} />
          <Route path="/videos" element={<Videos />} />
          <Route path="/inbox" element={<Inbox />} />
          <Route path="/profile" element={<Profile />} />
          <Route path="/staff" element={<Staff />} />
          <Route path="*" element={<Navigate to="/" />} />
        </Routes>
      </main>
    </div>
  );
}
