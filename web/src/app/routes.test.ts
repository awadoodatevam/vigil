import { matchRoutes } from "react-router";
import { expect, it } from "vitest";
import type { Answer } from "../api/client";
import { apiGet } from "../api/client";
import type { components } from "../api/generated/vigil-api";
import { SCREEN_NAME } from "../editor/WorkflowPage";
import { LAZY_SCREENS, ROUTE_TABLE, routes } from "./routes";
import { titleOf } from "./title";

const BRANDING = {
  product_display_name: "Techfinity",
  customer_name: "Jazz",
  has_logo: false,
  environment_label: "Demo environment — fictional data",
};

function screenOf(path: string): string | undefined {
  const matches = matchRoutes(routes(BRANDING), path);
  return matches?.[matches.length - 1].route.id;
}

it("AR-W-01 the route table of P-28", () => {
  expect(ROUTE_TABLE.map((route) => route.path)).toEqual([
    "/login",
    "/no-access",
    "/incidents",
    "/incidents/:incidentId",
    "/m/acknowledge/:incidentId",
    "/m/approve/:requestId",
    "/dashboard",
    "/workflow",
    "/routing",
    "/ai",
    "/audit",
    "/setup",
    "/",
    "*",
  ]);
  expect(screenOf("/login")).toBe("login");
  expect(screenOf("/no-access")).toBe("no-access");
  expect(screenOf("/incidents")).toBe("incidents");
  expect(screenOf("/")).toBe("to-incidents");
});

it("AR-W-01 every other path, the paths not built yet included, shows the not-found state", () => {
  for (const path of ["/anything/else"]) {
    expect(screenOf(path), path).toBe("not-found");
  }
});

it("AR-W-01 /incidents/:incidentId is the workspace", () => {
  expect(ROUTE_TABLE).toContainEqual({
    path: "/incidents/:incidentId",
    screen: "workspace",
  });
  expect(ROUTE_TABLE.at(-1)).toEqual({ path: "*", screen: "not-found" });
});

it("AR-I-100 the incident address /incidents/{incident id} opens the workspace screen", () => {
  const id = "0192f1a2-7b3c-7d4e-8f50-6a7b8c9d0e1f";
  expect(screenOf(`/incidents/${id}`)).toBe("workspace");
  const matches = matchRoutes(routes(BRANDING), `/incidents/${id}`);
  expect(matches?.[0].params.incidentId).toBe(id);
  expect(screenOf(`/incidents/${id}/more`)).toBe("not-found");
});

const ID = "00000000-0000-4000-8000-000000000000";

it("AR-W-01 the mobile routes", () => {
  expect(ROUTE_TABLE).toContainEqual({
    path: "/m/acknowledge/:incidentId",
    screen: "acknowledge",
  });
  expect(ROUTE_TABLE).toContainEqual({
    path: "/m/approve/:requestId",
    screen: "approve",
  });
  const paths = ROUTE_TABLE.map((route) => route.path);
  expect(paths.indexOf("/m/acknowledge/:incidentId")).toBe(
    paths.indexOf("/incidents/:incidentId") + 1,
  );
  expect(paths.indexOf("/m/approve/:requestId")).toBe(
    paths.indexOf("/dashboard") - 1,
  );
  expect(screenOf("/m/acknowledge")).toBe("not-found");
  expect(screenOf("/m/approve")).toBe("not-found");
  expect(screenOf(`/m/acknowledge/${ID}/more`)).toBe("not-found");
});

it("SL-A4-10 /dashboard is the dashboard", () => {
  expect(screenOf("/dashboard")).toBe("dashboard");
  expect(screenOf("/dashboard/more")).toBe("not-found");
});

it("AR-W-01 /dashboard follows /m/approve/:requestId and is not lazy", () => {
  const paths = ROUTE_TABLE.map((route) => route.path);
  expect(paths.indexOf("/dashboard")).toBe(
    paths.indexOf("/m/approve/:requestId") + 1,
  );
  expect(paths.indexOf("/dashboard")).toBe(paths.indexOf("/workflow") - 1);
  expect(ROUTE_TABLE).toContainEqual({
    path: "/dashboard",
    screen: "dashboard",
  });
  expect(LAZY_SCREENS as readonly string[]).not.toContain("dashboard");
  const route = routes(BRANDING).find((r) => r.id === "dashboard")!;
  const element = route.element as { type?: { name?: string } };
  expect(element.type?.name).toBe("DashboardPage");
});

it("AR-W-01 /workflow is the workflow editor", () => {
  expect(screenOf("/workflow")).toBe("workflow");
  expect(screenOf("/workflow/more")).toBe("not-found");
  const paths = ROUTE_TABLE.map((route) => route.path);
  expect(paths.indexOf("/workflow")).toBe(paths.indexOf("/routing") - 1);
  expect(LAZY_SCREENS as readonly string[]).toContain("workflow");
});

it("SL-A4-04 /m/acknowledge/{id} is the Acknowledge page", () => {
  expect(screenOf(`/m/acknowledge/${ID}`)).toBe("acknowledge");
});

it("SL-A4-05 /m/approve/{id} is the Approval page", () => {
  expect(screenOf(`/m/approve/${ID}`)).toBe("approve");
});

it("AR-I-101 the Acknowledge address takes an incident id", () => {
  const matches = matchRoutes(routes(BRANDING), `/m/acknowledge/${ID}`);
  expect(matches?.[0].params).toEqual({ incidentId: ID });
});

it("AR-I-102 the Approval address takes a request id", () => {
  const matches = matchRoutes(routes(BRANDING), `/m/approve/${ID}`);
  expect(matches?.[0].params).toEqual({ requestId: ID });
});

it("AR-W-07 the workspace and the mobile pages are the lazy screens", () => {
  expect([...LAZY_SCREENS]).toEqual([
    "workspace",
    "acknowledge",
    "approve",
    "workflow",
  ]);
  for (const route of routes(BRANDING)) {
    const lazy = (LAZY_SCREENS as readonly string[]).includes(route.id!);
    const element = route.element as {
      props?: { children?: { type?: { $$typeof?: symbol } } };
    };
    const child = element.props?.children?.type?.$$typeof;
    expect(child === Symbol.for("react.lazy"), route.id).toBe(lazy);
  }
});

// A type-level test: `tsc --noEmit` (npm run typecheck) fails when the client's types are not the generated ones.
type Strip = Answer<"/api/v1/alerts/strip", "get">;
type Page = Answer<"/api/v1/incidents", "get">;
const stripIsGenerated: Strip extends components["schemas"]["AlertStrip"]
  ? true
  : false = true;
const pageIsGenerated: Page extends components["schemas"]["IncidentPage"]
  ? true
  : false = true;
const logoutHasNoBody: Answer<"/api/v1/session", "delete"> extends undefined
  ? true
  : false = true;

export function contractChecks() {
  // @ts-expect-error a path that the contract does not have
  void apiGet("/api/v1/not-in-the-contract");
  // @ts-expect-error a query parameter that the operation does not take
  void apiGet("/api/v1/incidents", { query: { page: "2" } });
}

it("BP-R-13 the API client uses the generated types", () => {
  expect([stripIsGenerated, pageIsGenerated, logoutHasNoBody]).toEqual([
    true,
    true,
    true,
  ]);
});

it("DC-U-15 the tab title Workflow — {product}", () => {
  expect(SCREEN_NAME).toBe("Workflow");
  expect(titleOf(SCREEN_NAME, "Techfinity")).toBe("Workflow — Techfinity");
});

it("AR-W-01 /routing and /setup", () => {
  expect(screenOf("/routing")).toBe("routing");
  expect(screenOf("/setup")).toBe("setup");
  expect(screenOf("/routing/more")).toBe("not-found");
  expect(screenOf("/setup/more")).toBe("not-found");
  const paths = ROUTE_TABLE.map((route) => route.path);
  expect(paths.indexOf("/routing")).toBe(paths.indexOf("/workflow") + 1);
  expect(paths.indexOf("/setup")).toBe(paths.indexOf("/") - 1);
  expect(LAZY_SCREENS as readonly string[]).not.toContain("routing");
  expect(LAZY_SCREENS as readonly string[]).not.toContain("setup");
  for (const [id, name] of [
    ["routing", "RoutingPage"],
    ["setup", "SetupPage"],
  ]) {
    const route = routes(BRANDING).find((r) => r.id === id)!;
    const element = route.element as { type?: { name?: string } };
    expect(element.type?.name).toBe(name);
  }
});

it("AR-W-01 /ai and /audit", () => {
  expect(ROUTE_TABLE).toContainEqual({ path: "/ai", screen: "ai" });
  expect(ROUTE_TABLE).toContainEqual({ path: "/audit", screen: "audit" });
  expect(screenOf("/ai")).toBe("ai");
  expect(
    screenOf("/ai?request_group_id=00000000-0000-4000-8000-000000000000"),
  ).toBe("ai");
  expect(screenOf("/audit")).toBe("audit");
  expect(screenOf("/audit/more")).toBe("not-found");
  expect(LAZY_SCREENS).not.toContain("ai");
  expect(LAZY_SCREENS).not.toContain("audit");
});
