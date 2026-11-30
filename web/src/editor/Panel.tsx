// The parameter panel (DC-S06-08, DC-TX-05, DC-TX-07, VD-C-33; P-37 spec Section 6.6): "Label" and the parameters of the
// selected step's type with their display names (AR-I-41), the inputs and read-only notes of DC-TX-05, and in Editing
// mode "Delete". A value is checked when it leaves its input; a refused value shows its message and is not applied.
import { useId, type ReactNode } from "react";
import type { ContentStep } from "../canvas/summaries";
import { listText } from "../format/names";
import { Branches, type Branch } from "./Branches";
import { checkDuration, checkLabel, DURATION_BOUNDS } from "./checks";
import styles from "./editor.module.css";
import type { EditorReference } from "./fields";
import { Check, Refused, useEntry } from "./inputs";
import type { StepTypeDefinition } from "./queries";

export interface PanelProps {
  step: ContentStep;
  /** The step type of AR-I-41, for the display names. */
  definition: StepTypeDefinition | undefined;
  reference: EditorReference;
  /** Editing mode; in Viewing mode every input is disabled and there is no "Delete". */
  editable: boolean;
  onLabel: (label: string) => void;
  onParameter: (name: string, value: unknown) => void;
  onBranches: (
    branches: Branch[],
    renamed: { from: string; to: string } | null,
  ) => void;
  onDelete: () => void;
}

/** The read-only notes of DC-TX-05 (complete list); the Escalation note is composed. */
const NOTES: Partial<Record<ContentStep["type"], string>> = {
  approval:
    "The approver must differ from the approvers of earlier Approval steps in the run.",
  action:
    "Runs the action proposed for this incident, only after an approval in this run, and checks the conditions again first.",
  recovery_check:
    "Uses the recovery check linked to the action that ran, or the default recovery check when no action ran.",
  notification: "The message carries a link to the Acknowledge page.",
};

/** "Escalation levels (routing configuration): level 1: NOC Shift Lead; level 2: NOC Management" (CTX-D-105 (5)). */
export function escalationNote(reference: EditorReference): string {
  const levels = reference.escalation_levels.map(
    (level) =>
      `level ${level.level}: ${listText(level.teams.map((team) => team.name))}`,
  );
  return `Escalation levels (routing configuration): ${levels.length === 0 ? "none" : levels.join("; ")}`;
}

const RECIPIENTS = ["owner_team", "informed_parties", "named_teams"];

const list = (value: unknown): string[] =>
  Array.isArray(value) ? value.map(String) : [];

function Field(props: {
  label: string;
  htmlFor?: string;
  message?: string | null;
  children: ReactNode;
}) {
  return (
    <div className={styles.field}>
      {props.htmlFor === undefined ? (
        <span className={styles.fieldLabel}>{props.label}</span>
      ) : (
        <label className={styles.fieldLabel} htmlFor={props.htmlFor}>
          {props.label}
        </label>
      )}
      {props.children}
      <Refused message={props.message ?? null} />
    </div>
  );
}

function Group(props: { label: string; children: ReactNode }) {
  return (
    <fieldset className={styles.group}>
      <legend className={styles.fieldLabel}>{props.label}</legend>
      {props.children}
    </fieldset>
  );
}

export function Panel(props: PanelProps) {
  const { step, definition, reference, editable } = props;
  const p = step.parameters;
  const name = (parameter: string) =>
    definition?.parameters.find((d) => d.name === parameter)?.display_name ??
    parameter;
  const values = (parameter: string) =>
    definition?.parameters.find((d) => d.name === parameter)?.allowed_values ??
    [];
  const valueText = (parameter: string, value: unknown) =>
    values(parameter).find((v) => v.value === value)?.display_text ??
    String(value ?? "");

  const fixed = (parameter: string) => (
    <Field label={name(parameter)}>
      <p className={styles.fixed}>{valueText(parameter, p[parameter])}</p>
    </Field>
  );
  const choice = (parameter: string) => (
    <Choice
      label={name(parameter)}
      value={String(p[parameter] ?? "")}
      options={values(parameter).map((v) => ({
        value: v.value,
        text: v.display_text,
      }))}
      disabled={!editable}
      onChange={(value) => props.onParameter(parameter, value)}
    />
  );
  const seconds = (parameter: string) => (
    <Seconds
      label={name(parameter)}
      value={p[parameter]}
      bounds={DURATION_BOUNDS[parameter]}
      disabled={!editable}
      onApply={(value) => props.onParameter(parameter, value)}
    />
  );
  const teams = (parameter: string) => (
    <Teams
      label={name(parameter)}
      chosen={list(p[parameter])}
      reference={reference}
      disabled={!editable}
      onChange={(value) => props.onParameter(parameter, value)}
    />
  );

  let fields: ReactNode;
  switch (step.type) {
    case "trigger":
      fields = fixed("event");
      break;
    case "condition":
      fields = (
        <Branches
          label={name("branches")}
          branches={(Array.isArray(p.branches) ? p.branches : []) as Branch[]}
          reference={reference}
          editable={editable}
          onChange={props.onBranches}
        />
      );
      break;
    case "diagnostic":
      fields = (
        <>
          <Diagnostics
            label={name("diagnostics")}
            chosen={list(p.diagnostics)}
            reference={reference}
            editable={editable}
            onChange={(value) => props.onParameter("diagnostics", value)}
          />
          {fixed("target")}
        </>
      );
      break;
    case "ai_task":
      fields = choice("task");
      break;
    case "approval":
      fields = (
        <>
          {teams("eligible_teams")}
          {seconds("expiry")}
        </>
      );
      break;
    case "action":
      fields = null;
      break;
    case "recovery_check":
      fields = seconds("max_wait");
      break;
    case "escalation":
      fields = (
        <>
          {choice("mode")}
          {p.mode === "wait_for_acknowledgement" && seconds("timer")}
        </>
      );
      break;
    case "notification": {
      const recipients = list(p.recipients);
      fields = (
        <>
          <Group label={name("recipients")}>
            {RECIPIENTS.map((value) => (
              <Check
                key={value}
                text={valueText("recipients", value)}
                checked={recipients.includes(value)}
                disabled={!editable}
                onChange={(checked) =>
                  props.onParameter(
                    "recipients",
                    RECIPIENTS.filter((r) =>
                      r === value ? checked : recipients.includes(r),
                    ),
                  )
                }
              />
            ))}
          </Group>
          {recipients.includes("named_teams") && teams("named_teams")}
        </>
      );
      break;
    }
    case "ticket":
      fields = choice("operation");
      break;
    case "wait":
      fields = (
        <>
          {choice("mode")}
          {p.mode === "duration" && seconds("duration")}
          {p.mode === "until_event" && (
            <>
              {fixed("event")}
              {seconds("timeout")}
            </>
          )}
        </>
      );
      break;
  }

  const note =
    step.type === "escalation" ? escalationNote(reference) : NOTES[step.type];
  return (
    <div className={styles.panel} data-testid="parameter-panel">
      <Label
        current={step.label}
        disabled={!editable}
        onApply={props.onLabel}
      />
      {fields}
      {note !== undefined && <p className={styles.note}>{note}</p>}
      {editable && (
        <div className={styles.deleteRow}>
          <button
            type="button"
            className={styles.small}
            onClick={props.onDelete}
          >
            Delete
          </button>
        </div>
      )}
    </div>
  );
}

function Label(props: {
  current: string;
  disabled: boolean;
  onApply: (label: string) => void;
}) {
  const id = useId();
  const entry = useEntry(props.current, checkLabel, props.onApply);
  return (
    <Field label="Label" htmlFor={id} message={entry.message}>
      <input
        id={id}
        type="text"
        className={styles.input}
        disabled={props.disabled}
        {...entry.input}
      />
    </Field>
  );
}

function Seconds(props: {
  label: string;
  value: unknown;
  bounds: { min: number; max: number };
  disabled: boolean;
  onApply: (value: number) => void;
}) {
  const id = useId();
  const entry = useEntry(
    props.value === undefined || props.value === null
      ? ""
      : String(props.value),
    (text) => checkDuration(props.label, text, props.bounds),
    props.onApply,
  );
  return (
    <Field label={props.label} htmlFor={id} message={entry.message}>
      <span className={styles.seconds}>
        <input
          id={id}
          type="number"
          step={1}
          className={styles.secondsInput}
          disabled={props.disabled}
          {...entry.input}
        />
        <span className={styles.unit}>s</span>
      </span>
    </Field>
  );
}

function Choice(props: {
  label: string;
  value: string;
  options: { value: string; text: string }[];
  disabled: boolean;
  onChange: (value: string) => void;
}) {
  const id = useId();
  return (
    <Field label={props.label} htmlFor={id}>
      <select
        id={id}
        className={styles.input}
        value={props.value}
        disabled={props.disabled}
        onChange={(event) => props.onChange(event.target.value)}
      >
        {props.options.map((option) => (
          <option key={option.value} value={option.value}>
            {option.text}
          </option>
        ))}
      </select>
    </Field>
  );
}

/** "Choice of several active teams": checkboxes of the active teams of AR-I-50 by name. */
function Teams(props: {
  label: string;
  chosen: string[];
  reference: EditorReference;
  disabled: boolean;
  onChange: (value: string[]) => void;
}) {
  return (
    <Group label={props.label}>
      {props.reference.teams.map((team) => (
        <Check
          key={team.team_key}
          text={team.name}
          checked={props.chosen.includes(team.team_key)}
          disabled={props.disabled}
          onChange={(checked) =>
            props.onChange(
              checked
                ? [...props.chosen, team.team_key]
                : props.chosen.filter((key) => key !== team.team_key),
            )
          }
        />
      ))}
    </Group>
  );
}

/** The chosen diagnostic definitions in order, each with "Move up", "Move down" and "Remove", then "Add" (CTX-D-105 (6)). */
function Diagnostics(props: {
  label: string;
  chosen: string[];
  reference: EditorReference;
  editable: boolean;
  onChange: (value: string[]) => void;
}) {
  const { chosen } = props;
  const nameOf = (key: string) =>
    props.reference.diagnostics.find((d) => d.diagnostic_key === key)?.name ??
    key;
  const moved = (from: number, to: number) => {
    const next = [...chosen];
    const [item] = next.splice(from, 1);
    next.splice(to, 0, item);
    return next;
  };
  const addable = props.reference.diagnostics.filter(
    (d) => !chosen.includes(d.diagnostic_key),
  );
  return (
    <Group label={props.label}>
      {chosen.map((key, index) => (
        <div key={key} className={styles.box}>
          <span className={styles.boxName}>{nameOf(key)}</span>
          {props.editable && (
            <span className={styles.boxControls}>
              <button
                type="button"
                className={styles.small}
                disabled={index === 0}
                onClick={() => props.onChange(moved(index, index - 1))}
              >
                Move up
              </button>
              <button
                type="button"
                className={styles.small}
                disabled={index === chosen.length - 1}
                onClick={() => props.onChange(moved(index, index + 1))}
              >
                Move down
              </button>
              <button
                type="button"
                className={styles.small}
                onClick={() =>
                  props.onChange(chosen.filter((item) => item !== key))
                }
              >
                Remove
              </button>
            </span>
          )}
        </div>
      ))}
      {props.editable && (
        <select
          className={styles.input}
          value=""
          onChange={(event) => {
            if (event.target.value !== "") {
              props.onChange([...chosen, event.target.value]);
            }
          }}
        >
          <option value="">Add</option>
          {addable.map((d) => (
            <option key={d.diagnostic_key} value={d.diagnostic_key}>
              {d.name}
            </option>
          ))}
        </select>
      )}
    </Group>
  );
}
