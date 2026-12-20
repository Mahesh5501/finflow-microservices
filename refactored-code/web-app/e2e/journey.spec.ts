import { Browser, expect, Page, test } from "@playwright/test";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";

// One journey across every product: a customer, a seller and a bank employee in separate browsers.
// Staff credentials are the bootstrap employee from ../.env (never printed).

function staffCredentials() {
  const env = Object.fromEntries(
    readFileSync(resolve(process.cwd(), "../.env"), "utf8")
      .split(/\r?\n/)
      .filter((l) => l && !l.startsWith("#") && l.includes("="))
      .map((l) => [l.slice(0, l.indexOf("=")), l.slice(l.indexOf("=") + 1).replace(/^["']|["']$/g, "")]),
  );
  return { email: env.BOOTSTRAP_EMPLOYEE_EMAIL, password: env.BOOTSTRAP_EMPLOYEE_PASSWORD };
}

const stamp = Date.now();
const password = "Passw0rd!23";
const product = `E2E Headphones ${stamp}`;
const videoTitle = `E2E Clip ${stamp}`;

async function fill(page: Page, label: string, value: string) {
  await page.getByLabel(label, { exact: true }).fill(value);
}
async function click(page: Page, name: string) {
  await page.getByRole("button", { name, exact: true }).click();
}
async function go(page: Page, link: string) {
  await page.getByRole("navigation").getByRole("link", { name: link }).click();
}
async function ok(page: Page, text: string) {
  await expect(page.getByRole("status").filter({ hasText: text })).toBeVisible();
}

async function newUser(browser: Browser, name: string, email: string) {
  const page = await (await browser.newContext()).newPage();
  page.on("pageerror", (e) => console.log(`[${name}] page error: ${e.message}`));
  await page.goto("/register");
  await page.screenshot({ path: "test-results/screens/register.png" });
  await fill(page, "Full name", name);
  await fill(page, "Email", email);
  await fill(page, "Password", password);
  await click(page, "Create account");
  await expect(page.locator("aside")).toContainText(email);
  await expect(page.getByRole("heading", { name: new RegExp(`, ${name.split(" ")[0]}$`) })).toBeVisible();
  const userId = await page.locator("aside").innerText().then((t) => Number(/User #(\d+)/.exec(t)![1]));
  return { page, userId };
}

test("customer, seller and staff use every product through the gateway", async ({ browser }) => {
  const customer = await newUser(browser, "Asha Customer", `asha${stamp}@example.com`);
  const seller = await newUser(browser, "Vikram Seller", `vikram${stamp}@example.com`);
  const a = customer.page;
  const b = seller.page;

  await test.step("customer completes profile and KYC", async () => {
    await go(a, "Profile & KYC");
    await expect(a.getByTestId("my-user-id")).toHaveText(String(customer.userId));
    await fill(a, "Full name", "Asha Customer");
    await click(a, "Save profile");
    await ok(a, "Profile saved");
    await click(a, "Submit KYC");
    await ok(a, "KYC submitted for review");
    await expect(a.getByTestId("kyc-status")).toContainText("PENDING");
    const pdf = Buffer.from("%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n");
    await a.getByLabel("Document scan").setInputFiles({ name: "pan.pdf", mimeType: "application/pdf", buffer: pdf });
    await click(a, "Upload document");
    await ok(a, "Document uploaded");
    await expect(a.getByTestId("kyc-documents")).toHaveText("1 document(s)");
  });

  await test.step("bank employee approves the KYC", async () => {
    const staff = staffCredentials();
    expect(staff.email, "BOOTSTRAP_EMPLOYEE_EMAIL in .env").toBeTruthy();
    const s = await (await browser.newContext()).newPage();
    await s.goto("/");
    await fill(s, "Email", staff.email);
    await fill(s, "Password", staff.password);
    await click(s, "Sign in");
    await go(s, "Staff");
    const row = s.getByTestId(`kyc-user-${customer.userId}`);
    await row.getByRole("button", { name: "Approve" }).click();
    await ok(s, `Approved KYC for user #${customer.userId}`);
    await s.context().close();
  });

  await test.step("customer opens a bank account and deposits", async () => {
    await click(a, "Refresh session");
    await expect(a.locator("aside")).toContainText("ACTIVE");
    await go(a, "Bank");
    await click(a, "Open account");
    await ok(a, "Account opened");
    await fill(a, "Amount", "5000");
    await click(a, "Submit");
    await ok(a, "Deposit posted");
    await expect(a.getByTestId("account-balance").first()).toHaveText("INR 5000.00");
  });

  await test.step("customer funds the wallet by top-up and from the bank (saga over Kafka)", async () => {
    await go(a, "Wallet");
    await click(a, "Open INR wallet");
    await ok(a, "Wallet opened");
    await fill(a, "Top-up amount", "2000");
    await click(a, "Top up");
    await ok(a, "Top-up successful");
    await expect(a.getByTestId("wallet-balance")).toHaveText("INR 2000.00");
    await fill(a, "Bank amount", "500");
    await click(a, "Move money");
    await ok(a, "Bank transfer completed");
    await expect(a.getByTestId("saga-status")).toHaveText("COMPLETED");
    await expect(a.getByTestId("wallet-balance")).toHaveText("INR 2500.00");
    await go(a, "Bank");
    await expect(a.getByTestId("account-balance").first()).toHaveText("INR 4500.00");
  });

  await test.step("seller opens a shop and lists a product", async () => {
    await go(b, "Sell");
    await fill(b, "Shop name", `Vikram Audio ${stamp}`);
    await click(b, "Create shop");
    await click(b, "Add category");
    await ok(b, "Category created");
    await fill(b, "Product name", product);
    await fill(b, "Unit price", "499.00");
    await click(b, "List product");
    await ok(b, "Product listed");
  });

  await test.step("customer buys the product and pays from the wallet", async () => {
    await go(a, "Shop");
    await fill(a, "Search products", product);
    await click(a, "Search");
    await a.getByRole("row", { name: new RegExp(product) }).getByRole("button", { name: "Add to cart" }).click();
    await ok(a, `Added ${product} to cart`);
    await expect(a.getByTestId("cart-subtotal")).toHaveText("INR 499.00");
    await click(a, "Checkout");
    await expect(a.getByRole("heading", { name: "My orders" })).toBeVisible();
    await expect(a.getByTestId("order-status").first()).toHaveText("CONFIRMED");
    await go(a, "Wallet");
    await expect(a.getByTestId("wallet-balance")).toHaveText("INR 2001.00");
  });

  await test.step("seller ships and the customer sees tracking", async () => {
    await go(b, "Sell");
    await b.getByTestId("merchant-order-row").first().getByRole("button", { name: "Ship" }).click();
    await ok(b, "shipped");
    await go(a, "Orders");
    await expect(a.getByTestId("order-status").first()).toHaveText("FULFILMENT_PENDING");
    await expect(a.getByTestId("order-tracking").first()).toContainText("BLUEDART BD");
  });

  await test.step("customer and seller chat in real time", async () => {
    await go(b, "Chat");
    await go(a, "Chat");
    await fill(a, "Peer user ID", String(seller.userId));
    await click(a, "Start chat");
    await expect(a.getByTestId("chat-live")).toHaveText("live");
    await fill(a, "Message", "Is the headset wireless?");
    await click(a, "Send");
    await expect(a.getByTestId("messages")).toContainText("Is the headset wireless?");
    await b.reload();
    await expect(b.getByTestId("chat-live")).toHaveText("live");
    await expect(b.getByTestId("messages")).toContainText("Is the headset wireless?");
    await fill(b, "Message", "Yes, Bluetooth 5.3");
    await click(b, "Send");
    // Arrives over the WebSocket (polling is 15 s while live).
    await expect(a.getByTestId("messages")).toContainText("Yes, Bluetooth 5.3", { timeout: 10_000 });
  });

  await test.step("customer uploads and publishes a video; seller watches it", async () => {
    await go(a, "Videos");
    await fill(a, "Title", videoTitle);
    await a.getByLabel("Video file").setInputFiles({ name: "clip.mp4", mimeType: "video/mp4", buffer: Buffer.alloc(64 * 1024, 7) });
    await click(a, "Upload");
    await ok(a, "Uploaded as draft");
    await click(a, "Publish");
    await ok(a, "is live");
    await go(b, "Videos");
    await fill(b, "Search videos", videoTitle);
    await click(b, "Search");
    await b.getByRole("row", { name: new RegExp(videoTitle) }).getByRole("button", { name: "Play" }).click();
    await expect(b.getByTestId("player")).toBeVisible();
    await expect(b.getByTestId("view-count")).toHaveText("1 views");
  });

  await test.step("customer applies for a card and quotes a loan", async () => {
    await go(a, "Cards & loans");
    await click(a, "Apply");
    await expect(a.getByTestId("card-application").first()).toBeVisible();
    await click(a, "Get quote (12% APR)");
    await expect(a.getByTestId("loan-quote")).toContainText("INR 9414.69");
  });

  await test.step("events from every service reach the inbox", async () => {
    await go(b, "Inbox");
    await expect(async () => {
      await click(b, "Reload");
      await expect(b.getByTestId("notification-subject").filter({ hasText: "New message" }).first()).toBeVisible({ timeout: 2_000 });
    }).toPass({ timeout: 30_000 });
    await go(a, "Inbox");
    for (const subject of ["Your video is live", "Welcome to FinFlow"]) {
      await expect(async () => {
        await click(a, "Reload");
        await expect(a.getByTestId("notification-subject").filter({ hasText: subject }).first()).toBeVisible({ timeout: 2_000 });
      }).toPass({ timeout: 30_000 });
    }
    await expect(a.getByTestId("notification").filter({ hasText: "Payment received for order" })).toContainText("We received payment of INR 499");
    await expect(a.getByTestId("notification").filter({ hasText: "Wallet payment successful" })).toContainText("Ref: order-");
    const subjects = await a.getByTestId("notification-subject").allInnerTexts();
    console.log(`Customer inbox (${subjects.length}): ${subjects.join(" | ")}`);
    await a.screenshot({ path: "test-results/screens/customer-inbox.png", fullPage: true });
    await go(a, "Wallet");
    await expect(a.getByRole("cell", { name: "PAYMENT_CAPTURE DEBIT" })).toBeVisible();
    await a.screenshot({ path: "test-results/screens/customer-wallet.png", fullPage: true });
    await go(a, "Orders");
    await expect(a.getByTestId("order-tracking").first()).toContainText("BLUEDART");
    await a.screenshot({ path: "test-results/screens/customer-orders.png", fullPage: true });
    await go(b, "Chat");
    await expect(b.getByTestId("messages")).toContainText("Yes, Bluetooth 5.3");
    await b.screenshot({ path: "test-results/screens/seller-chat.png", fullPage: true });
  });

  await test.step("navigation: dashboard, command palette, dark mode and mobile menu", async () => {
    await go(a, "Home");
    await expect(a.getByText("6 of 6 done")).toBeVisible();
    await a.screenshot({ path: "test-results/screens/customer-home.png", fullPage: true });
    await a.keyboard.press("Control+K");
    const palette = a.getByRole("dialog", { name: "Jump to" });
    await expect(palette).toBeVisible();
    await palette.getByLabel("Jump to").fill("videos");
    await a.screenshot({ path: "test-results/screens/palette.png" });
    await a.keyboard.press("Enter");
    await expect(palette).toBeHidden();
    await expect(a.locator(".topbar .title")).toHaveText("Videos");
    await a.getByRole("button", { name: "Toggle theme" }).click();
    await expect(a.locator("html")).toHaveAttribute("data-theme", "dark");
    await go(a, "Wallet");
    await expect(a.getByRole("cell", { name: "PAYMENT_CAPTURE DEBIT" })).toBeVisible();
    await a.screenshot({ path: "test-results/screens/dark-wallet.png", fullPage: true });
    await a.getByRole("button", { name: "Toggle theme" }).click();
    await a.setViewportSize({ width: 390, height: 800 });
    await a.getByRole("button", { name: "Open menu" }).click();
    await a.waitForTimeout(400);
    await a.screenshot({ path: "test-results/screens/mobile-menu.png" });
    await go(a, "Orders");
    await expect(a.locator(".topbar .title")).toHaveText("Orders");
    await expect(a.locator(".layout")).not.toHaveClass(/drawer-open/);
  });
});
