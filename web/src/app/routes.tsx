// The routes of P-28, the incident workspace of P-29, the mobile pages of P-30, the dashboard of P-33, the workflow
// editor of P-37, the routing rules and setup screens of P-38 and the AI settings and audit trail screens of P-39
// (AR-W-01, complete list): every other path shows the not-found state (CTX-D-085 (1)). The workspace, the mobile pages and the workflow editor load as lazy screens, so a
// mobile page loads only the code it needs (AR-W-07, CTX-D-091 (3)); the dashboard, the routing rules, the setup,
// the AI settings and the audit trail screens are not lazy.
import { lazy, Suspense, type ReactNode } from "react";
import { Navigate, type RouteObject } from "react-router";
import type { TenantSettings } from "../api/types";
import { AiSettingsPage } from "../ai/AiSettingsPage";
import { AuditPage } from "../audit/AuditPage";
import { DashboardPage } from "../dashboard/DashboardPage";
import { IncidentsPage } from "../incidents/IncidentsPage";
import { LoginPage } from "../login/LoginPage";
import { NoAccessPage } from "../login/NoAccessPage";
import { RoutingPage } from "../routing/RoutingPage";
import { SetupPage } from "../setup/SetupPage";
import { Loading } from "../states/states";
import { NotFoundPage } from "./NotFoundPage";

export type Screen =
  | "login"
  | "no-access"
  | "incidents"
  | "workspace"
  | "acknowledge"
  | "approve"
  | "dashboard"
  | "workflow"
  | "routing"
  | "setup"
  | "ai"
  | "audit"
  | "to-incidents"
  | "not-found";

/** The route table: path and screen. */
export const ROUTE_TABLE: readonly { path: string; screen: Screen }[] = [
  { path: "/login", screen: "login" },
  { path: "/no-access", screen: "no-access" },
  { path: "/incidents", screen: "incidents" },
  { path: "/incidents/:incidentId", screen: "workspace" },
  { path: "/m/acknowledge/:incidentId", screen: "acknowledge" },
  { path: "/m/approve/:requestId", screen: "approve" },
  { path: "/dashboard", screen: "dashboard" },
  { path: "/workflow", screen: "workflow" },
  { path: "/routing", screen: "routing" },
  { path: "/ai", screen: "ai" },
  { path: "/audit", screen: "audit" },
  { path: "/setup", screen: "setup" },
  { path: "/", screen: "to-incidents" },
  { path: "*", screen: "not-found" },
];

/** The screens loaded with React.lazy (complete list). */
export const LAZY_SCREENS = [
  "workspace",
  "acknowledge",
  "approve",
  "workflow",
] as const;

const WorkspacePage = lazy(() =>
  import("../workspace/WorkspacePage").then((m) => ({
    default: m.WorkspacePage,
  })),
);
const AcknowledgePage = lazy(() =>
  import("../mobile/AcknowledgePage").then((m) => ({
    default: m.AcknowledgePage,
  })),
);
const ApprovalPage = lazy(() =>
  import("../mobile/ApprovalPage").then((m) => ({ default: m.ApprovalPage })),
);

const WorkflowPage = lazy(() =>
  import("../editor/WorkflowPage").then((m) => ({ default: m.WorkflowPage })),
);

function Lazy({ children }: { children: ReactNode }) {
  return <Suspense fallback={<Loading />}>{children}</Suspense>;
}

function element(screen: Screen, branding: TenantSettings) {
  switch (screen) {
    case "login":
      return <LoginPage branding={branding} />;
    case "no-access":
      return <NoAccessPage />;
    case "incidents":
      return <IncidentsPage />;
    case "workspace":
      return (
        <Lazy>
          <WorkspacePage />
        </Lazy>
      );
    case "acknowledge":
      return (
        <Lazy>
          <AcknowledgePage />
        </Lazy>
      );
    case "approve":
      return (
        <Lazy>
          <ApprovalPage />
        </Lazy>
      );
    case "dashboard":
      return <DashboardPage />;
    case "workflow":
      return (
        <Lazy>
          <WorkflowPage />
        </Lazy>
      );
    case "routing":
      return <RoutingPage />;
    case "setup":
      return <SetupPage />;
    case "ai":
      return <AiSettingsPage />;
    case "audit":
      return <AuditPage />;
    case "to-incidents":
      return <Navigate to="/incidents" replace />;
    case "not-found":
      return <NotFoundPage />;
  }
}

export function routes(branding: TenantSettings): RouteObject[] {
  return ROUTE_TABLE.map(({ path, screen }) => ({
    path,
    element: element(screen, branding),
    id: screen,
  }));
}
