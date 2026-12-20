// Backend smoke check through the web app's origin (Vite proxy → gateway → services).
// Usage: node e2e/api-smoke.mjs   (BASE_URL defaults to http://localhost:5173)
const BASE = process.env.BASE_URL ?? "http://localhost:5173";
const results = [];

async function call(method, path, { token, body, idem } = {}) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers["Content-Type"] = "application/json";
  if (idem) headers["Idempotency-Key"] = crypto.randomUUID();
  const res = await fetch(BASE + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await res.text();
  let json;
  try { json = text ? JSON.parse(text) : undefined; } catch { json = text; }
  return { status: res.status, json };
}

async function step(name, fn) {
  try {
    const detail = await fn();
    results.push(["PASS", name, detail ?? ""]);
    return detail;
  } catch (e) {
    results.push(["FAIL", name, e.message]);
    return undefined;
  }
}

function expect(res, status) {
  if (res.status !== status) throw new Error(`HTTP ${res.status} ${JSON.stringify(res.json).slice(0, 300)}`);
  return res.json;
}

const stamp = Date.now();
const email = `smoke${stamp}@example.com`;
const password = "Passw0rd!23";

const reg = await step("register", async () => expect(await call("POST", "/api/v1/auth/register", { body: { email, password, fullName: "Smoke Tester" } }), 201));
await step("verify email", async () => expect(await call("POST", "/api/v1/auth/verify-email", { body: { token: reg?.token } }), 204));
const auth = await step("login", async () => expect(await call("POST", "/api/v1/auth/login", { body: { email, password } }), 200));
const t = auth?.accessToken;

const checks = [
  ["GET", "/api/v1/users/me"],
  ["GET", "/api/v1/customers/me"],
  ["GET", "/api/v1/customers/me/kyc"],
  ["GET", "/api/v1/wallets"],
  ["GET", "/api/v1/accounts"],
  ["GET", "/api/v1/customer/categories"],
  ["GET", "/api/v1/customer/products/search?size=5"],
  ["GET", "/api/v1/customer/carts"],
  ["GET", "/api/v1/customer/orders"],
  ["GET", "/api/v1/card-applications"],
  ["GET", "/api/v1/cards"],
  ["GET", "/api/v1/loan-applications"],
  ["GET", "/api/v1/notifications/unread-count"],
  ["GET", "/api/v1/notifications"],
  ["GET", "/api/v1/chat/conversations"],
  ["GET", "/api/v1/videos"],
  ["GET", "/api/v1/videos/mine"],
];
for (const [m, p] of checks) {
  await step(`${m} ${p}`, async () => {
    const r = await call(m, p, { token: t });
    if (r.status >= 400) throw new Error(`HTTP ${r.status} ${JSON.stringify(r.json).slice(0, 200)}`);
    return `${r.status} ${JSON.stringify(r.json).slice(0, 160)}`;
  });
}
await step("loan quote", async () => JSON.stringify(expect(await call("POST", "/api/v1/loans/quote", { token: t, body: { principal: "200000", annualRate: "0.12", tenureMonths: 24 } }), 200)).slice(0, 200));
await step("open wallet", async () => JSON.stringify(expect(await call("POST", "/api/v1/wallets", { token: t, body: { currency: "INR" } }), 201)).slice(0, 200));
await step("unauthenticated is 401", async () => {
  const r = await call("GET", "/api/v1/wallets");
  if (r.status !== 401) throw new Error(`HTTP ${r.status}`);
});

for (const [s, name, d] of results) console.log(`${s}  ${name}  ${d}`);
const failed = results.filter((r) => r[0] === "FAIL").length;
console.log(`\n${results.length - failed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
