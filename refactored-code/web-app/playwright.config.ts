import { defineConfig } from "@playwright/test";

// Expects the backend (./scripts/run-local-stack.sh) and `npm run dev` to be running.
export default defineConfig({
  testDir: "./e2e",
  timeout: 240_000,
  expect: { timeout: 20_000 },
  workers: 1,
  reporter: [["list"], ["html", { open: "never" }]],
  use: {
    baseURL: process.env.BASE_URL ?? "http://localhost:5173",
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
    // Page and card entrance animations would otherwise be captured half-faded.
    reducedMotion: "reduce",
  },
});
