// Helpers of the Playwright tests of P-28: the seed passwords of the e2e secrets folder and the sign-in; P-44: the
// screenshots of the screens for the review; P-38: the reset through the demo control panel of the suites editor and
// setup.
import { mkdirSync, readFileSync } from "node:fs";
import { expect, type Browser, type Page } from "@playwright/test";

const CONTROL =
  process.env.VIGIL_CONTROL_URL ?? "http://control.vigil.test:8090";

export const SECRETS = "/run/secrets/vigil";
export const LABEL = "Demo environment — fictional data";

export function password(username: string): string {
  return readFileSync(`${SECRETS}/seed-password-${username}`, "utf8");
}

/** Fills the login form of the page shown and signs in. */
export async function fillSignIn(
  page: Page,
  username: string,
  secret = password(username),
): Promise<void> {
  await page.getByLabel("Username").fill(username);
  await page.getByLabel("Password").fill(secret);
  await page.getByRole("button", { name: "Sign in" }).click();
}

/** Opens /login and signs in; waits until the login screen is left. */
export async function signIn(page: Page, username: string): Promise<void> {
  await page.goto("/login");
  await fillSignIn(page, username);
  await expect(page).not.toHaveURL(/\/login/);
}

export function banner(page: Page) {
  return page.getByTestId("environment-banner");
}

/** The run folder's screenshots (P-44 spec Section 6.9): on the host {VIGIL_LOCAL_HOME or ~/.vigil-local}/{project}/e2e/screens/. */
export const SCREENS = "/e2e/run/screens";

/** Writes a full-page screenshot of the page shown as {name}.png into the run folder. */
export async function screenshot(page: Page, name: string): Promise<void> {
  mkdirSync(SCREENS, { recursive: true });
  await page.screenshot({ path: `${SCREENS}/${name}.png`, fullPage: true });
}

/** Resets through the demo control panel as control.spec.ts does (DC-S12-02). */
export async function reset(browser: Browser): Promise<void> {
  const control = await browser.newPage({ baseURL: CONTROL });
  await control.goto("/");
  await control.getByLabel("Username").fill("operator");
  await control
    .getByLabel("Password")
    .fill(readFileSync(`${SECRETS}/control-password`, "utf8"));
  await control.getByRole("button", { name: "Sign in" }).click();
  await expect(control.locator("#panel")).toBeVisible();
  await control
    .locator("#buttons")
    .getByRole("button", { name: "Reset", exact: true })
    .click();
  await control
    .locator("dialog#confirm")
    .getByRole("button", { name: "Reset" })
    .click();
  await expect(control.locator("#status")).toHaveText(/^Resetting… /, {
    timeout: 10_000,
  });
  await expect(control.locator("#status")).toHaveText(
    /^Reset completed in \d+ s$/,
    { timeout: 120_000 },
  );
  await control.close();
}
