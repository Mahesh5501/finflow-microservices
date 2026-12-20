import type { IconName } from "./icons";

export type NavItem = { to: string; label: string; icon: IconName; title: string; subtitle: string; staff?: boolean };

export const sections: { name: string; items: NavItem[] }[] = [
  {
    name: "Overview",
    items: [
      { to: "/", label: "Home", icon: "home", title: "Dashboard", subtitle: "Your money, orders and messages at a glance" },
      { to: "/inbox", label: "Inbox", icon: "bell", title: "Inbox", subtitle: "Alerts from every FinFlow product" },
    ],
  },
  {
    name: "Money",
    items: [
      { to: "/bank", label: "Bank", icon: "bank", title: "Bank", subtitle: "Accounts, deposits, transfers and payees" },
      { to: "/wallet", label: "Wallet", icon: "wallet", title: "Wallet", subtitle: "Top up, move money to and from the bank, pay friends" },
      { to: "/credit", label: "Cards & loans", icon: "card", title: "Cards & loans", subtitle: "Apply for a card, quote and apply for a loan" },
    ],
  },
  {
    name: "Shopping",
    items: [
      { to: "/shop", label: "Shop", icon: "bag", title: "Shop", subtitle: "Browse the catalogue and pay from your wallet" },
      { to: "/orders", label: "Orders", icon: "package", title: "Orders", subtitle: "Track, pay or cancel your orders" },
      { to: "/sell", label: "Sell", icon: "store", title: "Sell", subtitle: "Run your shop: products and fulfilment" },
    ],
  },
  {
    name: "Social",
    items: [
      { to: "/chat", label: "Chat", icon: "chat", title: "Chat", subtitle: "Real-time messages with other FinFlow users" },
      { to: "/videos", label: "Videos", icon: "play", title: "Videos", subtitle: "Upload, publish and watch" },
    ],
  },
  {
    name: "Account",
    items: [
      { to: "/profile", label: "Profile & KYC", icon: "user", title: "Profile & KYC", subtitle: "Personal details and identity verification" },
      { to: "/staff", label: "Staff", icon: "shield", title: "Staff console", subtitle: "Review customer KYC submissions", staff: true },
    ],
  },
];

export const allItems = sections.flatMap((s) => s.items);

export function itemFor(path: string) {
  return allItems.find((i) => i.to === path) ?? allItems[0];
}

/** Shortcuts offered by the command palette in addition to the pages. */
export const actions: { label: string; to: string; icon: IconName }[] = [
  { label: "Top up wallet", to: "/wallet", icon: "wallet" },
  { label: "Move money from bank to wallet", to: "/wallet", icon: "arrow" },
  { label: "Open a bank account", to: "/bank", icon: "bank" },
  { label: "Transfer to another account", to: "/bank", icon: "arrow" },
  { label: "Search products", to: "/shop", icon: "search" },
  { label: "List a product", to: "/sell", icon: "store" },
  { label: "Start a chat", to: "/chat", icon: "chat" },
  { label: "Upload a video", to: "/videos", icon: "play" },
  { label: "Apply for a credit card", to: "/credit", icon: "card" },
  { label: "Submit KYC", to: "/profile", icon: "shield" },
];
