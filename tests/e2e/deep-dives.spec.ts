// The deep dives SB-D03 to SB-D06 after the storm (P-39 spec Section 7, CTX-D-111 (12)): tagged @storm and @ai-down, so
// deploy/local.sh e2e storm runs them after the storm tests with claude-fake and openai-fake stopped (60-build-plan
// Section 11.3). The first test waits until tests/acceptance/storm/with-playwright.sh has written storm-driver-done, so no
// deep dive changes the storm incident while the driver checks it. One serial file, in the storyboard's order.
import { existsSync, mkdirSync } from "node:fs";
import { expect, test, type Locator, type Page } from "@playwright/test";
import { SCREENS, signIn } from "./helpers";

const TAG = { tag: ["@storm", "@ai-down"] };
const DONE = "/e2e/run/storm-driver-done";
const FAILED = "/e2e/run/storm-driver-failed";
const MINUTE = 60 * 1000;
const TIME =
  "(\\d{2}:\\d{2}:\\d{2}|\\d{1,2} (Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) \\d{4}, \\d{2}:\\d{2})";
const FULL_TIME =
  /^\d{1,2} (Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) \d{4}, \d{2}:\d{2}:\d{2}$/;
const CLAUDE = "Claude — claude-sonnet-5-5";
const OPENAI = "OpenAI — gpt-6.1-sol";
const LOCAL = "Local model — gemma4:12b";
const EMBED = "Local embedding model — embeddinggemma";
const UNAVAILABLE = new RegExp(
  `^AI investigation unavailable — no allowed AI provider was reachable\\. ${TIME}$`,
);
const STORM = "INC-0002";
// On the demo host the local model on the GPU host answers a re-run within 180 s with its warm-up (AR-G-32; P-40 spec
// Section 6.5 item 1); the local installation's waits stay as they were.
const LOCAL_BASE = "http://demo.vigil.test:8080";
const DEMO_HOST = (process.env.VIGIL_BASE_URL ?? LOCAL_BASE) !== LOCAL_BASE;
const RERUN_WAIT = DEMO_HOST ? 180_000 : 60_000;

test.describe.configure({ mode: "serial", timeout: 20 * MINUTE });

let page: Page;
let incidentPath = "";

test.beforeAll(async ({ browser }) => {
  page = await browser.newPage({ viewport: { width: 1280, height: 720 } });
});

test.afterAll(async () => {
  await page.close();
});

const button = (scope: Page | Locator, name: string) =>
  scope.getByRole("button", { name, exact: true });

const section = (heading: string) =>
  page.locator("section", {
    has: page.getByRole("heading", { name: heading, exact: true }),
  });

const block = (task: string) => page.locator(`[data-task="${task}"]`);

/** Writes a screenshot of the element as {name}.png into the run folder (P-39 spec Section 8 item 3). */
async function shot(target: Locator, name: string): Promise<void> {
  mkdirSync(SCREENS, { recursive: true });
  await target.screenshot({ path: `${SCREENS}/${name}.png` });
}

/** Signs in as admin once and finds the storm incident INC-0002 (number 2). */
async function signedIn(): Promise<void> {
  if (incidentPath !== "") {
    return;
  }
  await signIn(page, "admin");
  const answer = await page.request.get("/api/v1/incidents");
  expect(answer.status()).toBe(200);
  const items = (await answer.json()).items as {
    incident_id: string;
    number: number;
  }[];
  const storm = items.find((item) => item.number === 2);
  expect(storm).toBeDefined();
  incidentPath = `/incidents/${storm!.incident_id}`;
}

async function openAi(query = ""): Promise<void> {
  await signedIn();
  await page.goto(`/ai${query}`);
  await expect(
    page.getByRole("heading", { name: "AI settings" }),
  ).toBeVisible();
  await expect(block("SL-T-1")).toBeVisible();
  await expect(section("Usage log").locator("table, p").first()).toBeVisible();
}

async function openAudit(): Promise<void> {
  await signedIn();
  await page.goto("/audit");
  await expect(
    page.getByRole("heading", { name: "Audit trail" }),
  ).toBeVisible();
  await expect(page.getByText(/^\d+ events?$/)).toBeVisible();
}

async function openIncident(target: Page = page): Promise<void> {
  await signedIn();
  await target.goto(incidentPath);
  await expect(target.getByRole("heading", { level: 1 })).toHaveText(
    new RegExp(`^${STORM} `),
  );
  await expect(
    target
      .locator("section", {
        has: target.getByRole("heading", {
          name: "AI investigation",
          exact: true,
        }),
      })
      .locator("p")
      .first(),
  ).toBeVisible();
}

const aiSection = (target: Page = page) =>
  target.locator("section", {
    has: target.getByRole("heading", { name: "AI investigation", exact: true }),
  });

/** The provider lines of a task block: "{position}. {provider display name}". */
const providerLines = (task: string) =>
  block(task)
    .locator("li > span:first-child")
    .evaluateAll((items) => items.map((item) => item.textContent ?? ""));

async function saveBlock(task: string): Promise<void> {
  await button(block(task), "Save").click();
  await expect(block(task).getByText("Saved.", { exact: true })).toBeVisible();
}

/** Re-runs the AI investigation of the storm incident and waits until the re-run has ended. */
async function rerun(): Promise<void> {
  await openIncident();
  await button(aiSection(), "Re-run AI investigation").click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.locator("p")).toHaveText(
    `Re-run the AI investigation of ${STORM}? This calls the AI providers of the current AI settings.`,
  );
  await expect(dialog.getByRole("button")).toHaveText(["Cancel", "Re-run"]);
  // The request is held 500 ms so "Re-running…" can be seen however fast the re-run ends.
  await page.route("**/investigation-reruns", async (route) => {
    await new Promise((resolve) => setTimeout(resolve, 500));
    await route.continue();
  });
  const answered = page.waitForResponse("**/investigation-reruns");
  await button(dialog, "Re-run").click();
  await expect(button(aiSection(), "Re-running…")).toBeVisible();
  await expect(button(aiSection(), "Re-running…")).toBeDisabled();
  expect((await answered).status()).toBe(202);
  await page.unroute("**/investigation-reruns");
  await expect(button(aiSection(), "Re-run AI investigation")).toBeEnabled({
    timeout: DEMO_HOST ? 180_000 : 90_000,
  });
}

/** The usage log's lines as [time, task, provider, position, outcome, input, output, cost, incident]. */
const logRows = () =>
  section("Usage log")
    .locator("tbody tr")
    .evaluateAll((rows) =>
      rows.map((row) =>
        [...row.querySelectorAll("td")].map((cell) => cell.textContent ?? ""),
      ),
    );

/** The rows of the usage table with the title, as cell texts. */
const usageRows = (title: string) =>
  section("Usage and cost")
    .locator("div", { has: page.getByText(title, { exact: true }) })
    .last()
    .locator("tbody tr")
    .evaluateAll((rows) =>
      rows.map((row) =>
        [...row.querySelectorAll("td")].map((cell) => cell.textContent ?? ""),
      ),
    );

const auditRows = () =>
  page
    .locator("main tbody tr")
    .evaluateAll((rows) =>
      rows
        .filter((row) => row.querySelectorAll("td").length === 5)
        .map((row) =>
          [...row.querySelectorAll("td")].map((cell) => cell.textContent ?? ""),
        ),
    );

/** Chooses an option of an audit filter and waits until the rows of the new filters are shown. */
async function filter(label: string, option: string): Promise<void> {
  const answered = page.waitForResponse(
    (response) =>
      response.url().includes("/api/v1/audit-events") &&
      response.request().method() === "GET",
  );
  await page.getByLabel(label, { exact: true }).selectOption({ label: option });
  const total = ((await (await answered).json()) as { total: number }).total;
  await expect(page.getByText(/^\d+ events?$/)).toHaveText(
    total === 1 ? "1 event" : `${total} events`,
  );
  await expect(page.locator("main tbody tr").first()).toBeAttached({
    attached: total > 0,
  });
}

async function showAll(): Promise<void> {
  const more = button(page.locator("main"), "Show more");
  while ((await more.count()) > 0) {
    const before = await page.locator("main tbody tr").count();
    await more.click();
    await expect(page.locator("main tbody tr")).not.toHaveCount(before);
  }
}

test("SL-A2-05 SB-D03", TAG, async () => {
  const deadline = Date.now() + 15 * MINUTE;
  while (!existsSync(DONE)) {
    expect(existsSync(FAILED), "the storm driver failed").toBe(false);
    expect(Date.now(), "storm-driver-done within 15 min").toBeLessThan(
      deadline,
    );
    await new Promise((resolve) => setTimeout(resolve, 2000));
  }
  await signedIn();

  // Step 2: the local model removed from Incident investigation.
  await openAi();
  expect(await providerLines("SL-T-1")).toEqual([
    `1. ${CLAUDE}`,
    `2. ${OPENAI}`,
    `3. ${LOCAL}`,
  ]);
  await button(block("SL-T-1").locator("li").nth(2), "Remove").click();
  await saveBlock("SL-T-1");
  expect(await providerLines("SL-T-1")).toEqual([
    `1. ${CLAUDE}`,
    `2. ${OPENAI}`,
  ]);

  // Step 3: the re-run is unavailable above the earlier result; routing by rules is unchanged.
  await openIncident();
  const header = page.locator("main h1 + div > span");
  await expect(header).toContainText([
    "Severity: P1",
    "Owner: Database Operations",
  ]);
  await rerun();
  const warning = aiSection().locator('[role="note"]');
  await expect(warning).toHaveText(UNAVAILABLE, { timeout: RERUN_WAIT });
  const texts = await aiSection().locator("p").allTextContents();
  const warningAt = texts.findIndex((text) => UNAVAILABLE.test(text));
  const providerAt = texts.indexOf(`Provider: ${CLAUDE}`);
  expect(warningAt).toBeGreaterThan(0);
  expect(providerAt).toBeGreaterThan(warningAt);
  await expect(header).toContainText([
    "Severity: P1",
    "Owner: Database Operations",
  ]);
  await expect(
    aiSection().getByRole("link", {
      name: "AI usage of the latest investigation",
    }),
  ).toBeVisible();
  await shot(aiSection(), "p39-workspace-ai-section");

  // Step 4: the order Claude, OpenAI, local model restored; the local model answers.
  await openAi();
  await block("SL-T-1")
    .getByLabel("Add provider", { exact: true })
    .selectOption({ label: LOCAL });
  expect(await providerLines("SL-T-1")).toEqual([
    `1. ${CLAUDE}`,
    `2. ${OPENAI}`,
    `3. ${LOCAL}`,
  ]);
  await saveBlock("SL-T-1");
  await shot(section("Providers per task"), "p39-ai-providers");
  await rerun();
  await expect(
    aiSection().getByText(`Provider: ${LOCAL}`, { exact: true }),
  ).toBeVisible({
    timeout: RERUN_WAIT,
  });
  await expect(
    aiSection().getByText(
      new RegExp(`^${TIME} · Re-run by Platform Administrator$`),
    ),
  ).toBeVisible();
  await expect(aiSection().locator('[role="note"]')).toHaveCount(0);
  await aiSection()
    .getByRole("link", { name: "AI usage of the latest investigation" })
    .click();
  await expect(page).toHaveURL(/\/ai\?request_group_id=[0-9a-f-]{36}$/);
  const log = section("Usage log");
  await expect(
    log.getByText(
      new RegExp(`^One investigation of ${STORM}, started ${TIME}$`),
    ),
  ).toBeVisible();
  await expect(
    log.getByText("Requests to external providers: 2", { exact: true }),
  ).toBeVisible();
  const rows = await logRows();
  expect(rows).toHaveLength(3);
  expect(rows.map((row) => [row[2], row[3], row[4], row[8]])).toEqual([
    [`${LOCAL} In-house`, "fallback 2", "Succeeded", STORM],
    [`${OPENAI} External`, "fallback 1", "Unreachable", STORM],
    [`${CLAUDE} External`, "chosen", "Unreachable", STORM],
  ]);
  await shot(log, "p39-ai-usage-log-filtered");
});

test("SL-A2-07 SB-D04", TAG, async () => {
  await openAi();
  for (const task of ["SL-T-1", "SL-T-2"]) {
    while ((await block(task).locator("li").count()) > 1) {
      const first = (await providerLines(task))[0];
      const index = first === `1. ${LOCAL}` ? 1 : 0;
      await button(block(task).locator("li").nth(index), "Remove").click();
    }
    expect(await providerLines(task)).toEqual([`1. ${LOCAL}`]);
    await saveBlock(task);
  }
  await rerun();
  await expect(
    aiSection().getByText(`Provider: ${LOCAL}`, { exact: true }),
  ).toBeVisible();
  await aiSection()
    .getByRole("link", { name: "AI usage of the latest investigation" })
    .click();
  const log = section("Usage log");
  await expect(
    log.getByText("Requests to external providers: 0", { exact: true }),
  ).toBeVisible();
  const rows = await logRows();
  expect(rows.length).toBeGreaterThanOrEqual(1);
  for (const row of rows) {
    expect(row[2]).toMatch(/ In-house$/);
  }
});

test("SL-A2-02 SB-D05", TAG, async () => {
  await openAi();
  await expect(block("SL-T-1").locator("p").nth(1)).toHaveText(
    "Allowed: Claude, Local model, OpenAI",
  );
  await expect(block("SL-T-2").locator("p").nth(1)).toHaveText(
    "Allowed: Claude, Local model, OpenAI",
  );
  await expect(block("SL-T-3").locator("p").nth(1)).toHaveText(
    "Allowed: Local embedding model, OpenAI",
  );
  const routing = section("Data routing");
  const columns = await routing
    .locator("thead th")
    .evaluateAll((cells) =>
      cells.map((cell) => cell.querySelector("span")?.textContent ?? ""),
    );
  const history = routing.locator("tbody tr", { hasText: "Incident history" });
  const boxes = history.getByRole("checkbox", { name: "allowed" });
  const keep = [EMBED, LOCAL];
  for (let i = 1; i < columns.length; i++) {
    const box = boxes.nth(i - 1);
    if (keep.includes(columns[i])) {
      await box.check();
    } else {
      await box.uncheck();
    }
  }
  await button(routing, "Save").click();
  await expect(routing.getByText("Saved.", { exact: true })).toBeVisible();
  const checked = await boxes.evaluateAll((items) =>
    items.map((item) => (item as HTMLInputElement).checked),
  );
  expect(columns.slice(1).filter((_, i) => checked[i])).toEqual([EMBED, LOCAL]);
  const providers = await usageRows("By provider");
  const row = (name: string) =>
    providers.find((cells) => cells[0].startsWith(name))!;
  const openai = row(OPENAI);
  expect(openai[0]).toBe(`${OPENAI} External`);
  expect(openai[2]).toBe("0");
  expect(Number(openai[3].replace(/,/g, ""))).toBeGreaterThanOrEqual(2);
  expect(openai[8]).toBe("0.0000");
  expect(row(LOCAL)[8]).toBe("0.0000");
  expect(row(EMBED)[8]).toBe("0.0000");
  expect(Number(row(CLAUDE)[8])).toBeGreaterThan(0);
  expect(providers.at(-1)![0]).toBe("Total");
  await shot(section("Usage and cost"), "p39-ai-usage-tables");
});

test("SL-A2-08 SB-D06", TAG, async () => {
  await openAudit();
  await filter("Incident", STORM);
  await filter("Event", "Alert grouped");
  await expect(page.getByText("126 events", { exact: true })).toBeVisible();
  for (const event of [
    "Incident created",
    "Incident acknowledged",
    "Approval requested",
    "Approval decided",
    "Action executed",
    "Recovery verified",
    "Incident state changed",
  ]) {
    await filter("Event", event);
    await expect(page.getByText(/^\d+ events?$/)).not.toHaveText("0 events");
    const rows = await auditRows();
    expect(rows.length, event).toBeGreaterThan(0);
    expect(rows.every((cells) => cells[2] === event)).toBe(true);
    expect(rows.every((cells) => FULL_TIME.test(cells[0]))).toBe(true);
    if (event === "Incident acknowledged") {
      expect(rows.map((cells) => cells[1])).toContain("Hira Baig (NOC L1)");
    }
  }
  await filter("Event", "All");
  await expect(page.getByText(/^\d+ events$/)).toBeVisible();
  await shot(page.locator("main"), "p39-audit-inc-0002");

  await filter("Incident", "All");
  await filter("Event", "Configuration changed");
  await expect(page.getByText(/^\d+ events?$/)).not.toHaveText("0 events");
  await showAll();
  const rows = await auditRows();
  expect(rows.some((cells) => cells[3] === "Seed import")).toBe(true);
  expect(
    rows.some(
      (cells) =>
        cells[3] === "Routing rules" &&
        cells[1] === "Platform Administrator" &&
        cells[4].startsWith("Routing rules saved as revision 2:"),
    ),
  ).toBe(true);
  const ai = rows.filter((cells) => cells[3] === "AI settings");
  expect(ai.length).toBeGreaterThanOrEqual(5);
  expect(ai.every((cells) => cells[1] === "Platform Administrator")).toBe(true);
  expect(ai.every((cells) => FULL_TIME.test(cells[0]))).toBe(true);
  expect(ai.map((cells) => cells[4])).toContain(
    "AI settings: data routing of Incident history changed.",
  );
  expect(ai.map((cells) => cells[4])).toContain(
    "AI settings: provider order of Incident investigation changed to Claude, OpenAI.",
  );
  expect(ai.map((cells) => cells[4])).toContain(
    "AI settings: provider order of Incident summary changed to Local model.",
  );
  const change = page.locator("main tbody tr", {
    hasText:
      "AI settings: provider order of Incident investigation changed to Claude, OpenAI.",
  });
  await change.first().click();
  const details = page
    .locator("main tbody tr")
    .filter({ has: page.locator("td[colspan]") });
  await expect(details.locator("p").first()).toHaveText("AI settings");
  await expect(details.getByText("Before", { exact: true })).toBeVisible();
  await expect(details.getByText("After", { exact: true })).toBeVisible();
  await expect(details.locator('[data-marked="true"]')).toHaveText([
    "provider_keys: claude, openai, local-llm",
    "provider_keys: claude, openai",
  ]);
  await shot(details, "p39-audit-configuration-details");
});

test("SL-A4-09 the AI settings screen", TAG, async () => {
  await openAi();
  await expect(page.locator("main h2")).toHaveText([
    "Providers per task",
    "Data routing",
    "Usage and cost",
    "Usage log",
  ]);
  await expect(page.locator("[data-task] > p:first-child")).toHaveText([
    "Incident investigation",
    "Incident summary",
    "Similar-incident search",
  ]);
  await expect(button(page, "Refresh")).toBeEnabled();
});

test("SL-A4-11 the audit trail screen", TAG, async () => {
  await openAudit();
  await expect(page.locator("main label")).toHaveText([
    "Incident",
    "Event",
    "Who",
    "From",
    "To",
  ]);
  await expect(page.locator("main thead th")).toHaveText([
    "Time",
    "Who",
    "Event",
    "Subject",
    "Summary",
  ]);
  await expect(page.locator("main tbody tr")).toHaveCount(50);
  await expect(button(page, "Show more")).toBeVisible();
  const who = await page
    .getByLabel("Who", { exact: true })
    .locator("option")
    .allTextContents();
  expect(who[0]).toBe("All");
  expect(who.at(-1)).toBe("Techfinity (automatic)");
  expect(who).toContain("Hira Baig (NOC L1)");
  await filter("Who", "Hira Baig (NOC L1)");
  const rows = await auditRows();
  expect(rows.length).toBeGreaterThan(0);
  expect(rows.every((cells) => cells[1] === "Hira Baig (NOC L1)")).toBe(true);
  const future = new Date(Date.now() + 24 * 3600 * 1000);
  const value = `${future.getFullYear()}-${String(future.getMonth() + 1).padStart(2, "0")}-${String(future.getDate()).padStart(2, "0")}T00:00:00`;
  await page.getByLabel("From", { exact: true }).fill(value);
  await expect(page.getByText("0 events", { exact: true })).toBeVisible();
  await expect(
    page.getByText("No events match the filters.", { exact: true }),
  ).toBeVisible();
});

test(
  "DC-S09-02 a save with no provider is refused with DC-TX-11's text",
  TAG,
  async () => {
    await openAi();
    while ((await block("SL-T-2").locator("li").count()) > 0) {
      await button(block("SL-T-2").locator("li").first(), "Remove").click();
    }
    await button(block("SL-T-2"), "Save").click();
    await expect(block("SL-T-2").locator('[role="alert"]')).toHaveText([
      "Incident summary: at least one provider is needed.",
    ]);
    // "Refresh" drops the unsaved list (spec 6.7 item 1).
    await button(page, "Refresh").click();
    await expect(block("SL-T-2").locator("li")).toHaveCount(1);
    expect(await providerLines("SL-T-2")).toEqual([`1. ${LOCAL}`]);
  },
);

test("DC-S03-09 presenter sees no re-run control", TAG, async ({ browser }) => {
  const presenter = await browser.newPage({
    viewport: { width: 1280, height: 720 },
  });
  await signIn(presenter, "presenter");
  await openIncident(presenter);
  await expect(
    button(aiSection(presenter), "Re-run AI investigation"),
  ).toHaveCount(0);
  await expect(
    aiSection(presenter).getByRole("link", {
      name: "AI usage of the latest investigation",
    }),
  ).toBeVisible();
  await presenter.close();
});

test(
  "DC-S09-01 presenter sees the AI settings without controls",
  TAG,
  async ({ browser }) => {
    const presenter = await browser.newPage({
      viewport: { width: 1280, height: 720 },
    });
    await signIn(presenter, "presenter");
    await presenter.goto("/ai");
    await expect(presenter.locator("main h2")).toHaveText([
      "Providers per task",
      "Data routing",
      "Usage and cost",
      "Usage log",
    ]);
    await expect(presenter.locator("main").getByRole("button")).toHaveText([
      "Refresh",
    ]);
    await expect(presenter.locator("main select")).toHaveCount(0);
    const boxes = presenter.getByRole("checkbox", { name: "allowed" });
    await expect(boxes).toHaveCount(30);
    for (const box of await boxes.all()) {
      await expect(box).toBeDisabled();
    }
    await expect(presenter.locator('[data-task="SL-T-3"]')).toContainText(
      `Provider: ${EMBED}`,
    );
    await presenter.close();
  },
);

test("DC-S11-01 presenter sees the audit trail", TAG, async ({ browser }) => {
  const presenter = await browser.newPage({
    viewport: { width: 1280, height: 720 },
  });
  await signIn(presenter, "presenter");
  await presenter.goto("/audit");
  await expect(
    presenter.getByRole("heading", { name: "Audit trail" }),
  ).toBeVisible();
  await expect(presenter.getByText(/^\d+ events$/)).toBeVisible();
  await expect(presenter.locator("main tbody tr").first()).toBeVisible();
  await presenter.close();
});

test("DC-U-15 the tab titles AI settings and Audit trail", TAG, async () => {
  await openAi();
  await expect(page).toHaveTitle("AI settings — Techfinity");
  await openAudit();
  await expect(page).toHaveTitle("Audit trail — Techfinity");
  await expect(
    page.getByRole("navigation", { name: "Navigation" }).getByRole("link"),
  ).toHaveText([
    "Incidents",
    "Dashboard",
    "Workflow",
    "Routing rules",
    "AI settings",
    "Setup",
    "Audit trail",
  ]);
});

const boxOf = async (target: Locator) => (await target.boundingBox())!;

test(
  "VD-L-11 the AI settings screen's parts in their places",
  TAG,
  async () => {
    await openAi();
    const heading = await boxOf(
      page.getByRole("heading", { name: "AI settings" }),
    );
    const refresh = await boxOf(button(page, "Refresh"));
    expect(refresh.x).toBeGreaterThan(1100);
    expect(
      Math.abs(
        refresh.y + refresh.height / 2 - (heading.y + heading.height / 2),
      ),
    ).toBeLessThan(4);
    const sections = await page.locator("main section").evaluateAll((items) =>
      items.map((item) => {
        const box = item.getBoundingClientRect();
        return { y: box.y, bottom: box.bottom };
      }),
    );
    expect(sections).toHaveLength(4);
    for (let i = 1; i < sections.length; i++) {
      expect(sections[i].y - sections[i - 1].bottom).toBeCloseTo(16, 0);
    }
    const blocks = await page.locator("[data-task]").evaluateAll((items) =>
      items.map((item) => {
        const box = item.getBoundingClientRect();
        return { y: box.y, bottom: box.bottom, width: box.width };
      }),
    );
    expect(blocks).toHaveLength(3);
    for (let i = 1; i < blocks.length; i++) {
      expect(blocks[i].y - blocks[i - 1].bottom).toBeCloseTo(16, 0);
      expect(blocks[i].width).toBeCloseTo(blocks[0].width, 0);
    }
    await expect(page.locator("main h2").first()).toHaveCSS(
      "font-size",
      "16px",
    );
    const h2 = await boxOf(page.locator("main h2").first());
    expect(blocks[0].y - h2.y - h2.height).toBeCloseTo(12, 0);
    await expect(
      page
        .locator("main [data-task] li span")
        .filter({ hasText: /^chosen$/ })
        .first(),
    ).toHaveCSS("color", "rgb(24, 70, 171)");
  },
);

test(
  "VD-L-12 the audit trail screen's parts in their places",
  TAG,
  async () => {
    await openAudit();
    const heading = await boxOf(
      page.getByRole("heading", { name: "Audit trail" }),
    );
    const refresh = await boxOf(button(page, "Refresh"));
    expect(refresh.x).toBeGreaterThan(1100);
    expect(
      Math.abs(
        refresh.y + refresh.height / 2 - (heading.y + heading.height / 2),
      ),
    ).toBeLessThan(4);
    const filters = await boxOf(
      page.locator("main label").first().locator("xpath=../.."),
    );
    const count = page.getByText(/^\d+ events?$/);
    const countBox = await boxOf(count);
    const rows = await boxOf(page.locator("main table").locator("xpath=.."));
    expect(countBox.y - filters.y - filters.height).toBeCloseTo(16, 0);
    expect(rows.y - countBox.y - countBox.height).toBeCloseTo(16, 0);
    await expect(count).toHaveCSS("font-size", "14px");
    await expect(count).toHaveCSS("font-weight", "600");
    // VD-C-53: the fields in a row that wraps, aligned at their bottom.
    const fields = await page.locator("main label").evaluateAll((items) =>
      items.map((item) => {
        const box = item.parentElement!.getBoundingClientRect();
        return { y: Math.round(box.y), bottom: Math.round(box.bottom) };
      }),
    );
    for (const field of fields) {
      const row = fields.filter((other) => Math.abs(other.y - field.y) < 30);
      expect(new Set(row.map((other) => other.bottom)).size).toBe(1);
    }
  },
);

test("VD-R-01 the texts of P-39's parts", TAG, async () => {
  await openAi();
  await expect(section("Data routing").locator("p").first()).toHaveText(
    "A request goes to a provider only if every kind of data in it is allowed for that provider.",
  );
  await expect(block("SL-T-3")).toContainText(
    "Similarity scores compare only within one provider. Changing it embeds all 50 past incidents again, and similar-incident search is unavailable until that finishes.",
  );
  await expect(block("SL-T-3")).toContainText("Embeddings: Ready");
  await expect(
    section("Usage and cost").locator("thead th").first(),
  ).toHaveText("Provider");
  await expect(
    section("Usage and cost").locator("thead").first().locator("th"),
  ).toHaveText([
    "Provider",
    "Requests",
    "Succeeded",
    "Unreachable",
    "Provider errors",
    "Not sent by data routing",
    "Input units",
    "Output units",
    "Cost (USD)",
  ]);
  await expect(section("Usage log").locator("thead th")).toHaveText([
    "Time",
    "Task",
    "Provider",
    "Position",
    "Outcome",
    "Input units",
    "Output units",
    "Cost",
    "Incident",
  ]);
  await block("SL-T-3")
    .getByLabel("Provider", { exact: true })
    .selectOption({ label: "OpenAI — text-embedding-3-small" });
  await button(block("SL-T-3"), "Save").click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.locator("p")).toHaveText(
    "Change the similar-incident search provider to OpenAI — text-embedding-3-small? All 50 past incidents are embedded again, and similar-incident search is unavailable until that finishes.",
  );
  await expect(dialog.getByRole("button")).toHaveText([
    "Cancel",
    "Change provider",
  ]);
  await button(dialog, "Cancel").click();
  await button(page, "Refresh").click();
  await expect(button(block("SL-T-3"), "Save")).toBeDisabled();
  await openIncident();
  await expect(button(aiSection(), "Re-run AI investigation")).toBeVisible();
  await openAudit();
  await expect(
    page.getByLabel("Event", { exact: true }).locator("option"),
  ).toHaveText([
    "All",
    "Incident created",
    "Alert grouped",
    "Hypothesis changed",
    "Assignment changed",
    "Incident acknowledged",
    "Incident escalated",
    "AI result accepted",
    "AI result rejected",
    "Policy check",
    "Approval requested",
    "Approval decided",
    "Action executed",
    "Action reconciled",
    "Recovery verified",
    "Incident state changed",
    "Notification sent",
    "Ticket changed",
    "Configuration changed",
  ]);
});

/** The contrast of every text under the selectors against its background (as P-38's VD-R-05). */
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
          ) &&
          !(el as HTMLButtonElement).disabled &&
          !el.closest("button:disabled") &&
          !el.closest("dialog:not([open])"),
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

test("VD-R-05 the text pairs of P-39's parts", TAG, async () => {
  await openAi();
  const aiPairs = await contrastPairs("main *");
  expect(aiPairs.length).toBeGreaterThan(50);
  await openAudit();
  await page.locator("main tbody tr").first().click();
  const auditPairs = await contrastPairs("main *");
  await openIncident();
  const sectionPairs = await contrastPairs("main section *");
  for (const pair of [...aiPairs, ...auditPairs, ...sectionPairs]) {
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
  await openAi();
  await noHorizontalScroll();
  await openAudit();
  await noHorizontalScroll();
  await filter("Event", "Configuration changed");
  await expect(page.getByText(/^\d+ events?$/)).not.toHaveText("0 events");
  await page.locator("main tbody tr").first().click();
  await noHorizontalScroll();
});
