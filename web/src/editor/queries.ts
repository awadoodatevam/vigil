// The editor's reads (AR-W-02; P-37 spec Section 6.2 item 2): AR-I-40, AR-I-41, AR-I-50 and, in Editing mode, AR-I-42;
// the topic `workflow` re-reads AR-I-40 and AR-I-42 (live/useLiveTopics.ts).
import { queryOptions } from "@tanstack/react-query";
import { apiGet } from "../api/client";
import type { components } from "../api/generated/vigil-api";

type Schemas = components["schemas"];
export type Workflow = Schemas["Workflow"];
export type WorkflowDraft = Schemas["WorkflowDraft"];
export type StepTypeDefinition = Schemas["StepTypes"]["step_types"][number];
export type WorkflowVersions = Schemas["WorkflowVersions"];
export type { EditorReference } from "./fields";

export const workflowQuery = queryOptions({
  queryKey: ["workflow"],
  queryFn: ({ signal }) => apiGet("/api/v1/workflow", { signal }),
});

export const stepTypesQuery = queryOptions({
  queryKey: ["workflow-step-types"],
  queryFn: ({ signal }) => apiGet("/api/v1/workflow/step-types", { signal }),
});

export const referenceQuery = queryOptions({
  queryKey: ["editor-reference"],
  queryFn: ({ signal }) => apiGet("/api/v1/reference/editor", { signal }),
});

export const versionsQuery = queryOptions({
  queryKey: ["workflow-versions"],
  queryFn: ({ signal }) => apiGet("/api/v1/workflow/versions", { signal }),
});

/** The editor's live topics besides the layout's `tenant` (AR-I-04). */
export const TOPICS: readonly string[] = ["workflow"];
