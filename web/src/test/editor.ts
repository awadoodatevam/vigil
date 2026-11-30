// Fixtures of the workflow editor's tests (P-37): the step type catalogue of AR-I-41 as P-35 serves it, the editor
// reference lists of AR-I-50 with demo values, and the workflow of AR-I-40 at version 1.
import { isValidElement, type ReactNode } from "react";
import type { EditorReference } from "../editor/fields";
import type {
  StepTypeDefinition,
  TestReplay,
  Workflow,
  WorkflowVersion,
} from "../editor/queries";
import { CONTENT } from "./content";

type Parameter = StepTypeDefinition["parameters"][number];

const parameter = (
  name: string,
  display_name: string,
  value_type: Parameter["value_type"],
  values: [string, string][] = [],
  over: Partial<Parameter> = {},
): Parameter => ({
  name,
  display_name,
  value_type,
  required: true,
  required_when: null,
  allowed_values: values.map(([value, display_text]) => ({
    value,
    display_text,
  })),
  min: null,
  max: null,
  min_items: 0,
  ...over,
});

const outputs = (...pairs: [string, string][]) =>
  pairs.map(([key, display_text]) => ({ key, display_text }));

export const STEP_TYPES: StepTypeDefinition[] = [
  {
    type: "trigger",
    display_name: "Trigger",
    parameters: [
      parameter("event", "Event", "enum", [
        ["incident_created_or_reopened", "Incident created or reopened"],
      ]),
    ],
    outputs: outputs(["next", "next"]),
  },
  {
    type: "condition",
    display_name: "Condition",
    parameters: [parameter("branches", "Branches", "condition_branches")],
    outputs: outputs(["otherwise", "otherwise"]),
  },
  {
    type: "diagnostic",
    display_name: "Diagnostic",
    parameters: [
      parameter("diagnostics", "Diagnostics", "key_list"),
      parameter("target", "Target", "enum", [
        ["hypothesis_component", "Hypothesis component's server"],
      ]),
    ],
    outputs: outputs(["done", "done"], ["failed", "failed"]),
  },
  {
    type: "ai_task",
    display_name: "AI task",
    parameters: [
      parameter("task", "Task", "enum", [
        ["SL-T-1", "Incident investigation"],
        ["SL-T-2", "Incident summary"],
        ["SL-T-3", "Similar-incident search"],
      ]),
    ],
    outputs: outputs(["done", "done"], ["unavailable", "unavailable"]),
  },
  {
    type: "approval",
    display_name: "Approval",
    parameters: [
      parameter("eligible_teams", "Eligible teams", "key_set"),
      parameter("expiry", "Expiry", "duration", [], { min: 60, max: 86400 }),
    ],
    outputs: outputs(
      ["approved", "approved"],
      ["rejected", "rejected"],
      ["expired", "expired"],
    ),
  },
  {
    type: "action",
    display_name: "Action",
    parameters: [],
    outputs: outputs(["succeeded", "succeeded"], ["failed", "failed"]),
  },
  {
    type: "recovery_check",
    display_name: "Recovery check",
    parameters: [
      parameter("max_wait", "Maximum wait", "duration", [], {
        min: 60,
        max: 86400,
      }),
    ],
    outputs: outputs(
      ["recovered", "recovered"],
      ["not_recovered", "not recovered"],
    ),
  },
  {
    type: "escalation",
    display_name: "Escalation",
    parameters: [
      parameter("mode", "Mode", "enum", [
        ["wait_for_acknowledgement", "Wait for acknowledgement"],
        ["escalate_now", "Escalate now"],
      ]),
      parameter("timer", "Timer", "duration", [], {
        min: 30,
        max: 86400,
        required: false,
      }),
    ],
    outputs: outputs(["next", "next"]),
  },
  {
    type: "notification",
    display_name: "Notification",
    parameters: [
      parameter("recipients", "Recipients", "enum_set", [
        ["owner_team", "Owner team"],
        ["informed_parties", "Informed teams"],
        ["named_teams", "Named teams"],
      ]),
      parameter("named_teams", "Named teams", "key_set", [], {
        required: false,
      }),
    ],
    outputs: outputs(["sent", "sent"], ["failed", "failed"]),
  },
  {
    type: "ticket",
    display_name: "Ticket",
    parameters: [
      parameter("operation", "Operation", "enum", [
        ["create", "Create"],
        ["resolve", "Resolve"],
      ]),
    ],
    outputs: outputs(["done", "done"], ["failed", "failed"]),
  },
  {
    type: "wait",
    display_name: "Wait",
    parameters: [
      parameter("mode", "Mode", "enum", [
        ["duration", "For a duration"],
        ["until_event", "Until an event"],
      ]),
      parameter("duration", "Duration", "duration", [], {
        min: 1,
        max: 86400,
        required: false,
      }),
      parameter(
        "event",
        "Event",
        "enum",
        [["incident_acknowledged", "Incident acknowledged"]],
        {
          required: false,
        },
      ),
      parameter("timeout", "Timeout", "duration", [], {
        min: 1,
        max: 86400,
        required: false,
      }),
    ],
    outputs: outputs(
      ["event_received", "event received"],
      ["timed_out", "timed out"],
    ),
  },
];

const DB_OPS = { team_key: "db-ops", name: "Database Operations" };
const NOC_L1 = { team_key: "noc-l1", name: "NOC L1" };
const SHIFT_LEAD = { team_key: "noc-shift-lead", name: "NOC Shift Lead" };
const MANAGEMENT = { team_key: "noc-management", name: "NOC Management" };

export const REFERENCE: EditorReference = {
  teams: [DB_OPS, MANAGEMENT, NOC_L1, SHIFT_LEAD],
  diagnostics: [
    { diagnostic_key: "disk_growth", name: "Disk growth" },
    { diagnostic_key: "disk_usage", name: "Disk usage" },
    { diagnostic_key: "largest_folders", name: "Largest folders" },
  ],
  escalation_levels: [
    { level: 1, teams: [SHIFT_LEAD] },
    { level: 2, teams: [MANAGEMENT] },
  ],
  services: [{ service_key: "prepaid-charging", name: "Prepaid charging" }],
  components: [{ component_key: "srv-db-01", name: "Subscriber DB server" }],
  alert_types: [{ alert_type: "disk_full", display_name: "Disk full" }],
};

export const DRAFT_ID = "00000000-0000-4000-8000-000000000037";

export function workflow(over: Partial<Workflow> = {}): Workflow {
  return {
    name: "Incident handling",
    active_version: {
      number: 1,
      content: CONTENT as unknown as Workflow["active_version"]["content"],
    },
    draft: null,
    ...over,
  };
}

export function withDraft(revision = 1, active = 1): Workflow {
  return workflow({
    active_version: { ...workflow().active_version, number: active },
    draft: {
      id: DRAFT_ID,
      revision,
      base_version_number: 1,
      content: CONTENT as unknown as Workflow["active_version"]["content"],
    },
  });
}

// P-45: the versions of AR-I-42 after SB-D02 steps 4 and 9, a test replay result of AR-I-49 and the buttons of an
// element tree.
const ADMIN = {
  kind: "user" as const,
  user_id: "00000000-0000-4000-8000-0000000000ad",
  display_name: "Platform Administrator",
};

export const VERSIONS: WorkflowVersion[] = [
  {
    number: 3,
    active: true,
    origin: "rollback",
    rollback_of_number: 1,
    published_by: ADMIN,
    published_at: "2026-10-10T09:30:00.000Z",
    change_list: [
      {
        step_id: "s-approve-2",
        change: "removed",
        details: "Removed 'DB Ops second approval'",
      },
    ],
  },
  {
    number: 2,
    active: false,
    origin: "draft",
    rollback_of_number: null,
    published_by: ADMIN,
    published_at: "2026-10-09T16:20:00.000Z",
    change_list: [
      {
        step_id: "s-approve-2",
        change: "added",
        details: "Added 'DB Ops second approval'",
      },
      {
        step_id: "s-wait-ack",
        change: "changed",
        details: "Changed 'Wait for acknowledgement' (timer 600 s → 120 s)",
      },
      {
        step_id: "s-approve",
        change: "changed",
        details: "Changed 'DB Ops approval' (outgoing connections)",
      },
    ],
  },
  {
    number: 1,
    active: false,
    origin: "seed",
    rollback_of_number: null,
    published_by: { kind: "module", user_id: null, display_name: null },
    published_at: "2026-10-01T08:00:00.000Z",
    change_list: [],
  },
];

const DB_OPS_NAME = { team_key: "db-ops", name: "Database Operations" };

export function replayResult(over: Partial<TestReplay> = {}): TestReplay {
  return {
    test_replay_id: "00000000-0000-4000-8000-000000000045",
    incident_id: "00000000-0000-4000-8000-000000000002",
    incident_number: 2,
    subject_kind: "draft",
    version_number: null,
    draft_revision: 2,
    state: "completed",
    failure_reason: null,
    routing: {
      rule_set_revision: 1,
      severity: "P1",
      owner_team: DB_OPS_NAME,
      informed_teams: [
        { team_key: "vas-service-owners", name: "VAS Service Owners" },
      ],
    },
    path: [
      {
        position: 1,
        step_id: "s-trigger",
        label: "Incident created or reopened",
        step_type: "trigger",
        step_type_display_name: "Trigger",
        named_output: "next",
        named_output_display_text: "next",
        simulated_at: "2026-10-10T09:00:00.000Z",
        offset_s: 0,
        note: null,
      },
      {
        position: 7,
        step_id: "s-notify",
        label: "Notify teams",
        step_type: "notification",
        step_type_display_name: "Notification",
        named_output: "sent",
        named_output_display_text: "sent",
        simulated_at: "2026-10-10T09:00:00.000Z",
        offset_s: 0,
        note: "Simulated: would notify Database Operations, NOC L1, VAS Service Owners.",
      },
      {
        position: 8,
        step_id: "s-wait-ack",
        label: "Wait for acknowledgement",
        step_type: "escalation",
        step_type_display_name: "Escalation",
        named_output: "next",
        named_output_display_text: "next",
        simulated_at: "2026-10-10T09:00:00.000Z",
        offset_s: 0,
        note: "Simulated escalation to level 1: NOC Shift Lead (not acknowledged within 120 s). Acknowledged at +3:20.",
      },
      {
        position: 10,
        step_id: "s-approve",
        label: "DB Ops approval",
        step_type: "approval",
        step_type_display_name: "Approval",
        named_output: "approved",
        named_output_display_text: "approved",
        simulated_at: "2026-10-10T09:03:25.000Z",
        offset_s: 205,
        note: "Simulated approval. Eligible: Database Operations.",
      },
      {
        position: 11,
        step_id: "s-approve-2",
        label: "DB Ops second approval",
        step_type: "approval",
        step_type_display_name: "Approval",
        named_output: "approved",
        named_output_display_text: "approved",
        simulated_at: "2026-10-10T09:03:25.000Z",
        offset_s: 205,
        note: "Simulated approval. Eligible: Database Operations. The approver must differ from the approvers of earlier Approval steps.",
      },
    ],
    started_by: ADMIN,
    started_at: "2026-10-10T10:00:00.000Z",
    finished_at: "2026-10-10T10:00:05.000Z",
    violations: [],
    ...over,
  };
}

/** The buttons of an element tree of host elements (a component without hooks, called as a function). */
export function elementButtons(
  node: ReactNode,
): { text: string; onClick: () => void }[] {
  const text = (n: ReactNode): string =>
    typeof n === "string" || typeof n === "number"
      ? String(n)
      : Array.isArray(n)
        ? n.map(text).join("")
        : isValidElement<{ children?: ReactNode }>(n)
          ? text(n.props.children)
          : "";
  if (Array.isArray(node)) {
    return node.flatMap(elementButtons);
  }
  if (!isValidElement<{ children?: ReactNode; onClick?: () => void }>(node)) {
    return [];
  }
  if (node.type === "button") {
    return [{ text: text(node.props.children), onClick: node.props.onClick! }];
  }
  return elementButtons(node.props.children);
}
