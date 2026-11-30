// The suite setup (P-38 spec Section 7): the setup screen DC-S07 (SB-D01) and the routing rules screen DC-S08, run by
// deploy/local.sh e2e setup, never in the run without a suite. It starts with a reset through the demo control panel,
// so the tenant has the seeded service map (generation 1) and routing rules (revision 1), then signs in as admin
// (and presenter where named).
import { readFileSync } from "node:fs";
import { expect, test, type Locator, type Page } from "@playwright/test";
import { reset, screenshot, signIn } from "./helpers";

const TAG = { tag: "@setup" };
const FIXTURE = "/e2e/tests/fixtures/02-service-map.yaml";
const TIME =
  "(\\d{2}:\\d{2}:\\d{2}|\\d{1,2} (Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) \\d{4}, \\d{2}:\\d{2})";
const WARNING = "rgb(181, 71, 8)";
const GREEN = "rgb(14, 116, 72)";
const ZABBIX = "Zabbix — Jazz lab";
const ALERTMANAGER = "Alertmanager — Jazz lab";
const EXPLANATION =
  "Rules are checked from top to bottom. The first rule whose conditions all match sets the severity, owner and informed teams of a new incident. A change applies to incidents assigned after it is saved; incidents already open keep their assignment.";
const NOTE =
  "An import replaces the service map used for new alerts. Incidents keep the components their alerts were matched to.";
const SB_D01_GAPS = [
  "Reporting server (srv-rpt-01): server with no owner",
  "Management Reports (svc-mgmt-reports): service with no criticality",
];

test.describe.configure({ mode: "serial", timeout: 300_000 });

let page: Page;

test.beforeAll(async ({ browser }) => {
  await reset(browser);
  page = await browser.newPage({ viewport: { width: 1280, height: 720 } });
  await signIn(page, "admin");
});

test.afterAll(async () => {
  await page.close();
});

const button = (scope: Page | Locator, name: string) =>
  scope.getByRole("button", { name, exact: true });
const card = (name: string) => page.getByRole("region", { name, exact: true });
const lines = (scope: Locator) =>
  scope
    .locator("p")
    .evaluateAll((items) => items.map((p) => p.textContent ?? ""));
const gaps = () =>
  page
    .getByTestId("readiness-gaps")
    .locator("li, p")
    .evaluateAll((items) => items.map((item) => item.textContent ?? ""));

async function openSetup(target: Page = page): Promise<void> {
  await target.goto("/setup");
  await expect(target.getByRole("heading", { name: "Setup" })).toBeVisible();
  await expect(target.getByTestId("source-card")).toHaveCount(2);
  await expect(target.getByTestId("readiness-gaps")).toBeVisible();
}

async function openRouting(target: Page = page): Promise<void> {
  await target.goto("/routing");
  await expect(
    target.getByRole("heading", { name: "Routing rules" }),
  ).toBeVisible();
  await expect(target.getByTestId("rule-card").first()).toBeVisible();
}

/** Tests the source; the request is held 500 ms so "Testing…" can be seen. */
async function testConnection(name: string): Promise<void> {
  await page.route("**/connection-tests", async (route) => {
    await new Promise((resolve) => setTimeout(resolve, 500));
    await route.continue();
  });
  await button(card(name), "Test connection").click();
  await expect(card(name).getByText("Testing…", { exact: true })).toBeVisible();
  await expect(button(card(name), "Test connection")).toBeDisabled();
  await expect(card(name).getByText("Testing…")).toHaveCount(0, {
    timeout: 30_000,
  });
  await page.unroute("**/connection-tests");
}

async function saveAddress(name: string, address: string): Promise<void> {
  await button(card(name), "Edit address").click();
  const field = card(name).getByLabel("Address", { exact: true });
  await expect(field).toBeVisible();
  await field.fill(address);
  await button(card(name), "Save").click();
  await expect(card(name).getByText("Saved.", { exact: true })).toBeVisible();
  await expect(card(name).locator("p").nth(1)).toHaveText(
    `Address: ${address}`,
  );
}

test("SL-A2-01 SB-D01 steps 1 to 5", TAG, async () => {
  // Step 1: the setup screen from the navigation.
  await page.goto("/incidents");
  await page
    .getByRole("navigation", { name: "Navigation" })
    .getByRole("link", { name: "Setup" })
    .click();
  await expect(page).toHaveURL(/\/setup$/);
  await expect(page.getByTestId("source-card")).toHaveCount(2);
  // Step 2: Zabbix, tested, nothing saved.
  const zabbix = card(ZABBIX);
  await expect(zabbix.locator("p").nth(1)).toHaveText(
    "Address: http://lab-zabbix-web:8080",
  );
  await testConnection(ZABBIX);
  await expect(zabbix.locator("p").nth(3)).toHaveText(
    new RegExp(`^Last test: Passed, ${TIME}$`),
  );
  await expect(zabbix.locator("p").nth(2)).toHaveText(
    /^Health: Healthy last contact \d+ s ago$/,
  );
  await expect(zabbix.locator("p").nth(1)).toHaveText(
    "Address: http://lab-zabbix-web:8080",
  );
  // Step 3: the wrong Alertmanager address, then the right one.
  const alertmanager = card(ALERTMANAGER);
  await saveAddress(ALERTMANAGER, "http://lab-alertmanager:9094");
  await testConnection(ALERTMANAGER);
  await expect(alertmanager.locator("p").nth(3)).toHaveText(
    new RegExp(
      `^Last test: Failed, ${TIME}: Could not connect to lab-alertmanager:9094\\.$`,
    ),
  );
  const health = alertmanager.locator("[data-health]");
  await expect(health).toHaveText("Disconnected");
  await expect(health).toHaveCSS("color", WARNING);
  await expect(
    page
      .getByTestId("readiness-gaps")
      .getByText(`${ALERTMANAGER}: source not healthy`, { exact: true }),
  ).toBeVisible({ timeout: 5_000 });
  await screenshot(page, "setup-source-not-healthy");
  await saveAddress(ALERTMANAGER, "http://lab-alertmanager:9093");
  await testConnection(ALERTMANAGER);
  await expect(alertmanager.locator("p").nth(3)).toHaveText(
    new RegExp(`^Last test: Passed, ${TIME}$`),
  );
  await expect(health).toHaveText("Healthy");
  await expect(health).toHaveCSS("color", GREEN);
  await expect(
    page
      .getByTestId("readiness-gaps")
      .getByText(`${ALERTMANAGER}: source not healthy`),
  ).toHaveCount(0, { timeout: 5_000 });
  // Step 4: the import of the same service map.
  const serviceMap = page.getByTestId("service-map");
  await serviceMap.getByLabel("Import service map file").setInputFiles(FIXTURE);
  await button(serviceMap, "Import").click();
  await expect(
    serviceMap.getByText(
      "Imported generation 2: 4 services, 12 components, 15 identity keys, 6 dependencies.",
      { exact: true },
    ),
  ).toBeVisible();
  await expect(serviceMap.locator("p").first()).toHaveText(
    new RegExp(
      `^Current service map: generation 2, 02-service-map\\.yaml, imported by Platform Administrator at ${TIME}: 4 services, 12 components, 15 identity keys, 6 dependencies\\.$`,
    ),
  );
  await expect(button(serviceMap, "Import")).toBeDisabled();
  await screenshot(page, "setup-import");
  // Step 5: the readiness gaps, exactly.
  await expect(async () => {
    expect(await gaps()).toEqual(SB_D01_GAPS);
  }).toPass({ timeout: 5_000 });
});

test("SL-A4-07 the setup screen", TAG, async () => {
  await openSetup();
  await expect(page.locator("main h2")).toHaveText([
    "Monitoring sources",
    "Service map",
    "Readiness gaps",
  ]);
  await expect(card(ZABBIX).getByRole("button")).toHaveText([
    "Test connection",
    "Edit address",
  ]);
  await expect(
    page.getByTestId("service-map").getByLabel("Import service map file"),
  ).toBeVisible();
  await expect(async () => {
    expect(await gaps()).toEqual(SB_D01_GAPS);
  }).toPass({ timeout: 5_000 });
});

test("SL-A4-08 the routing rules screen", TAG, async () => {
  await openRouting();
  await expect(
    page.getByTestId("routing-header").locator("p").first(),
  ).toHaveText(EXPLANATION);
  await button(page, "Edit rules").click();
  await expect(page.getByTestId("rule-form")).toHaveCount(3);
  await button(page, "Cancel").click();
  await expect(page.getByTestId("rule-card")).toHaveCount(3);
});

test("DC-S07-03 a file with problems is not imported", TAG, async () => {
  await openSetup();
  const serviceMap = page.getByTestId("service-map");
  const text = readFileSync(FIXTURE, "utf8").replace(
    "svc-bundle-purchase,   name:",
    "svc-balance-check,     name:",
  );
  await serviceMap.getByLabel("Import service map file").setInputFiles({
    name: "duplicate.yaml",
    mimeType: "application/yaml",
    buffer: Buffer.from(text, "utf8"),
  });
  await button(serviceMap, "Import").click();
  const refusal = serviceMap.getByRole("alert");
  await expect(refusal.locator("p")).toHaveText(
    "The file was not imported. 1 problem:",
  );
  await expect(refusal.locator("li")).toHaveText([
    "services: key 'svc-balance-check' appears more than once.",
  ]);
  await expect(serviceMap.locator("p").first()).toContainText("generation 2,");
});

test(
  "DC-S07-01 presenter sees the setup screen without its controls",
  TAG,
  async ({ browser }) => {
    const presenter = await browser.newPage({
      viewport: { width: 1280, height: 720 },
    });
    await signIn(presenter, "presenter");
    await openSetup(presenter);
    await expect(presenter.locator("main h2")).toHaveText([
      "Monitoring sources",
      "Service map",
      "Readiness gaps",
    ]);
    await expect(presenter.locator("main button")).toHaveCount(0);
    await expect(presenter.locator('main input[type="file"]')).toHaveCount(0);
    await expect(presenter.getByText(NOTE, { exact: true })).toBeVisible();
    await presenter.close();
  },
);

test("DC-S08-03 the seeded rule cards", TAG, async () => {
  await openRouting();
  const cards = page.getByTestId("rule-card");
  expect(await lines(cards.nth(0))).toEqual([
    "When: Highest service criticality is at least Critical",
    "Severity: P1",
    "Owner: owner of the hypothesis component; otherwise NOC L1",
    "Informed: owners of affected services",
  ]);
  expect(await lines(cards.nth(1))).toEqual([
    "When: Highest service criticality is at least High",
    "Severity: P2",
    "Owner: owner of the hypothesis component; otherwise NOC L1",
    "Informed: owners of affected services",
  ]);
  expect(await lines(cards.nth(2))).toEqual([
    "Always (default rule)",
    "Severity: P4",
    "Owner: owner of the hypothesis component; otherwise NOC L1",
    "Informed: none",
  ]);
  await expect(cards.locator("> div").first()).toHaveText(
    "1Critical service affected",
  );
  await expect(cards.nth(1).locator("> div").first()).toHaveText(
    "2High-criticality service affected",
  );
  await expect(cards.nth(2).locator("> div").first()).toHaveText("3Default");
  await expect(
    page.getByTestId("routing-header").locator("p").nth(1),
  ).toHaveText(
    new RegExp(
      `^Revision 1, saved by Techfinity \\(automatic\\) at ${TIME}\\.$`,
    ),
  );
  await screenshot(page, "routing-cards");
});

test("DC-S08-04 the refusals of DC-TX-11", TAG, async () => {
  await openRouting();
  await button(page, "Edit rules").click();
  await button(page, "Add rule").click();
  const forms = page.getByTestId("rule-form");
  await expect(forms).toHaveCount(4);
  await expect(forms.nth(2).getByLabel("Name")).toHaveValue("New rule");
  await forms.nth(1).getByLabel("Name").fill("");
  await button(page, "Save").click();
  const added = forms.nth(2);
  await expect(
    added.getByTestId("comparison").locator("xpath=following-sibling::p[1]"),
  ).toHaveText("Rule 'New rule': complete or remove the empty condition.");
  await expect(
    added
      .getByLabel("Team", { exact: true })
      .locator("xpath=following-sibling::p[1]"),
  ).toHaveText("Rule 'New rule': choose a team.");
  await expect(
    forms.nth(1).getByLabel("Name").locator("xpath=following-sibling::p[1]"),
  ).toHaveText("Rule '2': a name is needed.");
  await expect(page.locator('main [role="alert"]')).toHaveCount(3);
  await page.evaluate(() => window.scrollTo(0, 0));
  await screenshot(page, "routing-form-problems");
  await button(page, "Cancel").click();
  await expect(page.getByTestId("rule-card")).toHaveCount(3);
  await expect(
    page.getByTestId("routing-header").locator("p").nth(1),
  ).toContainText("Revision 1,");
});

test("DC-S08-04 a rule added, moved and saved", TAG, async () => {
  await openRouting();
  await button(page, "Edit rules").click();
  await button(page, "Add rule").click();
  const forms = page.getByTestId("rule-form");
  const added = forms.nth(2);
  const row = added.getByTestId("comparison");
  await row
    .locator("select")
    .nth(0)
    .selectOption({ label: "Number of alerts" });
  await row.locator("select").nth(1).selectOption({ label: "≥" });
  await row.locator('input[type="number"]').fill("100");
  await row.locator('input[type="number"]').press("Enter");
  await expect(added.getByLabel("Owner", { exact: true })).toHaveValue(
    "fixed_team",
  );
  await added.getByLabel("Team", { exact: true }).selectOption({
    label: "IT Applications",
  });
  await button(added, "Move up").click();
  await button(forms.nth(1), "Move up").click();
  await expect(forms.nth(0).getByLabel("Name")).toHaveValue("New rule");
  await expect(button(forms.nth(0), "Move up")).toBeDisabled();
  await button(page, "Save").click();
  await expect(
    page.getByText("Saved as revision 2.", { exact: true }),
  ).toBeVisible();
  const cards = page.getByTestId("rule-card");
  await expect(cards).toHaveCount(4);
  await expect(cards.nth(0).locator("> div").first()).toHaveText("1New rule");
  expect(await lines(cards.nth(0))).toEqual([
    "When: Number of alerts ≥ 100",
    "Severity: P4",
    "Owner: IT Applications",
    "Informed: none",
  ]);
  await expect(page.getByText("Saved as revision 2.")).toHaveCount(0, {
    timeout: 7_000,
  });
});

test(
  "DC-S08-01 presenter sees the rules without Edit rules",
  TAG,
  async ({ browser }) => {
    const presenter = await browser.newPage({
      viewport: { width: 1280, height: 720 },
    });
    await signIn(presenter, "presenter");
    await presenter.goto("/routing");
    await expect(presenter.getByTestId("rule-card").first()).toBeVisible();
    await expect(presenter.locator("main button")).toHaveText(["Refresh"]);
    await presenter.close();
  },
);

test("DC-U-15 the tab titles Setup and Routing rules", TAG, async () => {
  await openSetup();
  await expect(page).toHaveTitle("Setup — Techfinity");
  await page.goto("/routing");
  await expect(page).toHaveTitle("Routing rules — Techfinity");
});

test("VD-L-09 the setup screen's parts in their places", TAG, async () => {
  await openSetup();
  const boxes = await page.evaluate(() =>
    [
      ...document.querySelectorAll(
        "main h1, main h2, [data-testid=source-card], [data-testid=service-map], [data-testid=readiness-gaps]",
      ),
    ].map((el) => {
      const box = el.getBoundingClientRect();
      return {
        text: el.tagName.startsWith("H")
          ? el.textContent
          : el.getAttribute("data-testid"),
        x: box.x,
        y: box.y,
        width: box.width,
        bottom: box.bottom,
      };
    }),
  );
  expect(boxes.map((b) => b.text)).toEqual([
    "Setup",
    "Monitoring sources",
    "source-card",
    "source-card",
    "Service map",
    "service-map",
    "Readiness gaps",
    "readiness-gaps",
  ]);
  const [, , first, second, , map, , gapsBox] = boxes;
  expect(first.y).toBe(second.y);
  expect(second.x - (first.x + first.width)).toBeCloseTo(16, 0);
  expect(first.width).toBeGreaterThan(590);
  expect(first.width).toBeLessThanOrEqual(608);
  expect(map.width).toBeCloseTo(2 * first.width + 16, 0);
  expect(gapsBox.y).toBeGreaterThan(map.bottom);
  await expect(page.locator("main h2").first()).toHaveCSS("font-size", "16px");
});

test(
  "VD-L-10 the routing rules screen's parts in their places",
  TAG,
  async () => {
    await openRouting();
    const heading = await page
      .getByRole("heading", { name: "Routing rules" })
      .boundingBox();
    const refresh = await button(page, "Refresh").boundingBox();
    expect(refresh!.x).toBeGreaterThan(1100);
    expect(
      Math.abs(
        refresh!.y + refresh!.height / 2 - (heading!.y + heading!.height / 2),
      ),
    ).toBeLessThan(4);
    const parts = await page.evaluate(() =>
      [
        ...document.querySelectorAll(
          "[data-testid=routing-header], [data-testid=rule-card]",
        ),
      ].map((el) => {
        const box = el.getBoundingClientRect();
        return { y: box.y, bottom: box.bottom, width: box.width };
      }),
    );
    expect(parts).toHaveLength(5);
    for (let i = 1; i < parts.length; i++) {
      expect(parts[i].y - parts[i - 1].bottom).toBeCloseTo(16, 0);
      expect(parts[i].width).toBeCloseTo(parts[0].width, 0);
    }
    await button(page, "Edit rules").click();
    await expect(button(page, "Refresh")).toHaveCount(0);
    await expect(page.getByTestId("rule-form")).toHaveCount(4);
    await button(page, "Cancel").click();
  },
);

test("VD-C-46 the severity badge on the rule card", TAG, async () => {
  await openRouting();
  const badge = page.getByTestId("rule-card").nth(1).locator("[data-severity]");
  await expect(badge).toHaveText("P1");
  await expect(badge).toHaveCSS("color", "rgb(255, 255, 255)");
  await expect(badge).toHaveCSS("background-color", "rgb(217, 45, 32)");
  const position = page
    .getByTestId("rule-card")
    .first()
    .locator("> div > span")
    .first();
  await expect(position).toHaveCSS("color", "rgb(24, 70, 171)");
  await expect(position).toHaveCSS("background-color", "rgb(234, 242, 255)");
});

test(
  "VD-C-47 the Owner select shows its longest option whole",
  TAG,
  async () => {
    await openRouting();
    await button(page, "Edit rules").click();
    const forms = page.getByTestId("rule-form");
    await expect(forms.first()).toBeVisible();
    const owners = forms.getByLabel("Owner", { exact: true });
    const values = await owners.evaluateAll((selects) =>
      selects.map((s) => (s as HTMLSelectElement).value),
    );
    const index = values.indexOf("hypothesis_component_owner");
    expect(index).toBeGreaterThanOrEqual(0);
    const owner = owners.nth(index);
    await expect(owner.locator("option:checked")).toHaveText(
      "Owner of the hypothesis component",
    );
    const sizes = await owner.evaluate((element) => {
      const select = element as HTMLSelectElement;
      const style = getComputedStyle(select);
      const context = document.createElement("canvas").getContext("2d")!;
      context.font = `${style.fontWeight} ${style.fontSize} ${style.fontFamily}`;
      return {
        client: select.clientWidth,
        text: context.measureText(select.selectedOptions[0].text).width,
        padding: parseFloat(style.paddingLeft) + parseFloat(style.paddingRight),
      };
    });
    // The arrow's room: 16 px.
    expect(sizes.client).toBeGreaterThanOrEqual(
      Math.ceil(sizes.text + sizes.padding + 16),
    );
    for (const label of ["Owner", "Fallback team"]) {
      const box = await forms
        .nth(index)
        .getByLabel(label, { exact: true })
        .boundingBox();
      expect(box!.width).toBeGreaterThanOrEqual(240);
    }
    await noHorizontalScroll();
    await button(page, "Cancel").click();
  },
);

test("VD-R-01 the texts of P-38's parts", TAG, async () => {
  await openRouting();
  await expect(
    page.getByTestId("routing-header").locator("p").first(),
  ).toHaveText(EXPLANATION);
  await expect(
    page.getByTestId("routing-header").getByRole("button"),
  ).toHaveText(["Edit rules"]);
  await button(page, "Edit rules").click();
  await expect(
    page.getByTestId("routing-header").getByRole("button"),
  ).toHaveText(["Add rule", "Save", "Cancel"]);
  const form = page.getByTestId("rule-form").first();
  await expect(form.locator("label, legend, span")).toContainText([
    "Name",
    "Conditions",
    "Severity",
    "Owner",
    "Team",
    "Informed teams",
  ]);
  await expect(
    page.getByTestId("rule-form").nth(1).getByText("Fallback team", {
      exact: true,
    }),
  ).toBeVisible();
  await expect(
    form.getByText("Also inform the owners of affected services"),
  ).toBeVisible();
  await expect(button(form, "Add condition")).toBeVisible();
  await button(page, "Cancel").click();
  await openSetup();
  await expect(
    page.getByTestId("service-map").getByText(NOTE, { exact: true }),
  ).toBeVisible();
  await expect(card(ZABBIX).locator("p").last()).toHaveText(
    "Stale after 2 min without contact. Disconnected after 5 min without contact or after a failed test. Tested every 30 s.",
  );
  await expect(card(ZABBIX).getByRole("button")).toHaveText([
    "Test connection",
    "Edit address",
  ]);
});

/** The contrast of every text under the selectors against its background (as P-37's VD-R-05). */
async function contrastPairs(selector: string) {
  return page.evaluate((selectors) => {
    const parse = (c: string) =>
      c
        .match(/\d+(\.\d+)?/g)!
        .slice(0, 3)
        .map(Number);
    const lum = (c: string) => {
      const [r, g, b] = parse(c).map((v) => {
        const s = v / 255;
        return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
      });
      return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    };
    const background = (el: Element): string => {
      for (let e: Element | null = el; e; e = e.parentElement) {
        const bg = getComputedStyle(e).backgroundColor;
        if (bg !== "rgba(0, 0, 0, 0)" && bg !== "transparent") {
          return bg;
        }
      }
      return "rgb(255, 255, 255)";
    };
    return [...document.querySelectorAll(selectors)]
      .filter(
        (el) =>
          [...el.childNodes].some(
            (n) =>
              n.nodeType === Node.TEXT_NODE && n.textContent!.trim() !== "",
          ) && !(el as HTMLButtonElement).disabled,
      )
      .map((el) => {
        const a = lum(getComputedStyle(el).color);
        const b = lum(background(el));
        return {
          text: el.textContent!.slice(0, 40),
          ratio: (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05),
        };
      });
  }, selector);
}

test("VD-R-05 the text pairs of P-38's parts", TAG, async () => {
  await openSetup();
  const setupPairs = await contrastPairs("main *");
  expect(setupPairs.length).toBeGreaterThan(20);
  await openRouting();
  const cardPairs = await contrastPairs("main *");
  await button(page, "Edit rules").click();
  await button(page, "Add rule").click();
  await button(page, "Save").click();
  await expect(page.locator('main [role="alert"]').first()).toBeVisible();
  const formPairs = await contrastPairs("main *");
  await button(page, "Cancel").click();
  for (const pair of [...setupPairs, ...cardPairs, ...formPairs]) {
    expect(pair.ratio, pair.text).toBeGreaterThanOrEqual(4.5);
  }
});

async function noHorizontalScroll(): Promise<void> {
  const widths = await page.evaluate(() => ({
    scroll: document.documentElement.scrollWidth,
    client: document.documentElement.clientWidth,
  }));
  expect(widths.scroll).toBeLessThanOrEqual(widths.client);
}

test("VD-R-10 both screens at 1280 px", TAG, async () => {
  await openSetup();
  await noHorizontalScroll();
  await button(card(ALERTMANAGER), "Edit address").click();
  await noHorizontalScroll();
  await button(card(ALERTMANAGER), "Cancel").click();
  await openRouting();
  await noHorizontalScroll();
  await button(page, "Edit rules").click();
  await button(page, "Add rule").click();
  await noHorizontalScroll();
  await button(page, "Save").click();
  await expect(page.locator('main [role="alert"]').first()).toBeVisible();
  await noHorizontalScroll();
  await button(page, "Cancel").click();
});
