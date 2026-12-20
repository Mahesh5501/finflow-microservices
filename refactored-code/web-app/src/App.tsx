import { useEffect, useState } from "react";
import { NavLink, Navigate, Route, Routes, useLocation, useNavigate } from "react-router-dom";
import { api, can, currentSession, logout, onSession, refreshSession, Session } from "./api";
import { Icon } from "./icons";
import { itemFor, sections } from "./nav";
import Palette from "./Palette";
import { Badge } from "./ui";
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

type Theme = "light" | "dark";

function useTheme(): [Theme, () => void] {
  const [theme, setTheme] = useState<Theme>(
    () => (localStorage.getItem("finflow.theme") as Theme) ?? (matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light"),
  );
  useEffect(() => {
    document.documentElement.dataset.theme = theme;
    localStorage.setItem("finflow.theme", theme);
  }, [theme]);
  return [theme, () => setTheme((t) => (t === "dark" ? "light" : "dark"))];
}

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
  const [theme, toggleTheme] = useTheme();
  const [unread, setUnread] = useState(0);
  const [drawer, setDrawer] = useState(false);
  const [palette, setPalette] = useState(false);
  const [refreshing, setRefreshing] = useState(false);
  const staff = can("kyc:review");
  const page = itemFor(location.pathname);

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

  useEffect(() => setDrawer(false), [location.key]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        setPalette((p) => !p);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);

  useEffect(() => {
    document.title = `${page.title} · FinFlow`;
  }, [page.title]);

  const initials = session.email.slice(0, 2).toUpperCase();

  return (
    <div className={drawer ? "layout drawer-open" : "layout"}>
      <aside>
        <div className="brand">
          <span className="logo">
            <Icon name="spark" size={20} />
          </span>
          <span>FinFlow</span>
        </div>
        <div className="me">
          <span className="avatar">{initials}</span>
          <div className="me-text">
            <span className="me-email" title={session.email}>{session.email}</span>
            <span className="small muted">
              User #{session.userId} · {session.customerStatus ?? session.roles.join(", ")}
            </span>
          </div>
        </div>
        <nav>
          {sections.map((section) => {
            const items = section.items.filter((i) => staff || !i.staff);
            if (!items.length) return null;
            return (
              <div key={section.name} className="nav-section">
                <span className="nav-heading">{section.name}</span>
                {items.map((i) => (
                  <NavLink key={i.to} to={i.to} end={i.to === "/"}>
                    <Icon name={i.icon} />
                    <span className="nav-label">{i.label}</span>
                    {i.to === "/inbox" && unread > 0 && <span className="count">{unread}</span>}
                  </NavLink>
                ))}
              </div>
            );
          })}
        </nav>
        <div className="aside-actions">
          <button
            className="ghost"
            disabled={refreshing}
            onClick={async () => {
              setRefreshing(true);
              await refreshSession().finally(() => setRefreshing(false));
            }}
          >
            <Icon name="refresh" className={refreshing ? "spin" : undefined} />
            Refresh session
          </button>
          <button
            className="ghost"
            onClick={async () => {
              await logout();
              navigate("/");
            }}
          >
            <Icon name="logout" />
            Sign out
          </button>
        </div>
      </aside>
      <div className="scrim" onClick={() => setDrawer(false)} />
      <div className="content">
        <header className="topbar">
          <button className="icon-button menu-button" aria-label="Open menu" onClick={() => setDrawer(true)}>
            <Icon name="menu" />
          </button>
          <div className="page-title">
            <span className="page-icon">
              <Icon name={page.icon} size={20} />
            </span>
            <div>
              <div className="title">{page.title}</div>
              <div className="small muted">{page.subtitle}</div>
            </div>
          </div>
          <button className="search-button" onClick={() => setPalette(true)} aria-label="Jump to">
            <Icon name="search" />
            <span>Jump to…</span>
            <kbd>Ctrl K</kbd>
          </button>
          <button className="icon-button" aria-label="Toggle theme" onClick={toggleTheme}>
            <Icon name={theme === "dark" ? "sun" : "moon"} />
          </button>
          <button className="icon-button bell" aria-label="Notifications" onClick={() => navigate("/inbox")}>
            <Icon name="bell" />
            {unread > 0 && <span className="dot" />}
          </button>
          {session.customerStatus && <Badge>{session.customerStatus}</Badge>}
        </header>
        {/* Keyed by navigation so clicking the current page's link reloads its data. */}
        <main key={location.key} className="page">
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
      <Palette open={palette} onClose={() => setPalette(false)} staff={staff} />
    </div>
  );
}
