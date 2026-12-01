// The branches editor of a Condition step (DC-TX-05, DC-TX-06, DM-V-04; P-37 spec Section 6.6 item 5): per branch its
// "Branch name" and "Conditions" (field, operator, value), "Add condition", "Move up", "Move down" and "Remove";
// "Add branch" under the branches; then the note. Every change is one parameter change.
import { useId } from "react";
import { checkBranchName, checkInteger, type Checked } from "./checks";
import styles from "./editor.module.css";
import {
  FIELDS,
  OPERATORS,
  fieldValues,
  isListed,
  operatorText,
  type EditorReference,
  type Field,
} from "./fields";
import { Check, Refused, useEntry } from "./inputs";

export interface Comparison {
  field: string;
  operator: string;
  value: unknown;
}

export interface Branch {
  label: string;
  comparisons: Comparison[];
}

export const BRANCHES_NOTE =
  "Branches are tested from top to bottom; 'otherwise' is taken when none matches.";

/** A new branch: `branch-{n}` with the smallest n not used, no condition. */
export function newBranch(branches: readonly Branch[]): Branch {
  const used = new Set(branches.map((branch) => branch.label));
  let n = 1;
  while (used.has(`branch-${n}`)) {
    n++;
  }
  return { label: `branch-${n}`, comparisons: [] };
}

/** A new comparison: the first field of DC-TX-06's list, its first operator and no value. */
export function newComparison(): Comparison {
  const field = FIELDS[0];
  return { field: field.key, operator: OPERATORS[field.type][0], value: null };
}

/** A changed field resets the operator to the field's first and clears the value. */
export function withField(
  key: string,
  fields: readonly Field[] = FIELDS,
): Comparison {
  const field = fields.find((f) => f.key === key) ?? fields[0];
  return { field: field.key, operator: OPERATORS[field.type][0], value: null };
}

/** A changed operator keeps the value unless it changes between one value and several. */
export function withOperator(
  comparison: Comparison,
  operator: string,
): Comparison {
  return {
    ...comparison,
    operator,
    value:
      isListed(operator) === isListed(comparison.operator)
        ? comparison.value
        : null,
  };
}

interface BranchesProps {
  label: string;
  branches: Branch[];
  reference: EditorReference;
  editable: boolean;
  onChange: (
    branches: Branch[],
    renamed: { from: string; to: string } | null,
  ) => void;
}

export function Branches(props: BranchesProps) {
  const { branches, editable } = props;
  const set = (index: number, branch: Branch) =>
    props.onChange(
      branches.map((b, k) => (k === index ? branch : b)),
      null,
    );
  const moved = (from: number, to: number) => {
    const next = [...branches];
    const [item] = next.splice(from, 1);
    next.splice(to, 0, item);
    props.onChange(next, null);
  };
  return (
    <fieldset className={styles.group}>
      <legend className={styles.fieldLabel}>{props.label}</legend>
      {branches.map((branch, index) => (
        <BranchBox
          key={`${index}:${branch.label}`}
          branch={branch}
          others={branches.filter((_, k) => k !== index).map((b) => b.label)}
          reference={props.reference}
          editable={editable}
          onChange={(next) => set(index, next)}
          onRename={(to) =>
            props.onChange(
              branches.map((b, k) => (k === index ? { ...b, label: to } : b)),
              { from: branch.label, to },
            )
          }
          first={index === 0}
          last={index === branches.length - 1}
          onMoveUp={() => moved(index, index - 1)}
          onMoveDown={() => moved(index, index + 1)}
          onRemove={() =>
            props.onChange(
              branches.filter((_, k) => k !== index),
              null,
            )
          }
        />
      ))}
      {editable && (
        <div>
          <button
            type="button"
            className={styles.small}
            onClick={() =>
              props.onChange([...branches, newBranch(branches)], null)
            }
          >
            Add branch
          </button>
        </div>
      )}
      <p className={styles.note}>{BRANCHES_NOTE}</p>
    </fieldset>
  );
}

function BranchBox(props: {
  branch: Branch;
  others: string[];
  reference: EditorReference;
  editable: boolean;
  first: boolean;
  last: boolean;
  onChange: (branch: Branch) => void;
  onRename: (label: string) => void;
  onMoveUp: () => void;
  onMoveDown: () => void;
  onRemove: () => void;
}) {
  const { branch, editable } = props;
  const id = useId();
  const name = useEntry(
    branch.label,
    (text) => checkBranchName(text, props.others),
    (label) => {
      if (label !== branch.label) {
        props.onRename(label);
      }
    },
  );
  const comparisons = Array.isArray(branch.comparisons)
    ? branch.comparisons
    : [];
  const setComparison = (index: number, comparison: Comparison) =>
    props.onChange({
      ...branch,
      comparisons: comparisons.map((c, k) => (k === index ? comparison : c)),
    });
  return (
    <div className={styles.box} data-testid="branch">
      <div className={styles.field}>
        <label className={styles.fieldLabel} htmlFor={id}>
          Branch name
        </label>
        <input
          id={id}
          type="text"
          className={styles.input}
          disabled={!editable}
          {...name.input}
        />
        <Refused message={name.message} />
      </div>
      <div className={styles.field}>
        <span className={styles.fieldLabel}>Conditions</span>
        {comparisons.map((comparison, index) => (
          <ComparisonRow
            key={index}
            comparison={comparison}
            reference={props.reference}
            editable={editable}
            onChange={(next) => setComparison(index, next)}
            onRemove={() =>
              props.onChange({
                ...branch,
                comparisons: comparisons.filter((_, k) => k !== index),
              })
            }
          />
        ))}
      </div>
      {editable && (
        <div className={styles.boxControls}>
          <button
            type="button"
            className={styles.small}
            onClick={() =>
              props.onChange({
                ...branch,
                comparisons: [...comparisons, newComparison()],
              })
            }
          >
            Add condition
          </button>
          <button
            type="button"
            className={styles.small}
            disabled={props.first}
            onClick={props.onMoveUp}
          >
            Move up
          </button>
          <button
            type="button"
            className={styles.small}
            disabled={props.last}
            onClick={props.onMoveDown}
          >
            Move down
          </button>
          <button
            type="button"
            className={styles.small}
            onClick={props.onRemove}
          >
            Remove
          </button>
        </div>
      )}
    </div>
  );
}

/**
 * A comparison row: field, operator, value and "Remove". `fields` are the fields offered (default FIELDS);
 * `entryChecks` false turns off DC-TX-07's integer entry check, so a typed value is kept as it is (P-38).
 */
export function ComparisonRow(props: {
  comparison: Comparison;
  reference: EditorReference;
  editable: boolean;
  onChange: (comparison: Comparison) => void;
  onRemove: () => void;
  fields?: readonly Field[];
  entryChecks?: boolean;
}) {
  const { comparison, editable } = props;
  const fields = props.fields ?? FIELDS;
  const field = fields.find((f) => f.key === comparison.field) ?? fields[0];
  return (
    <div className={styles.comparison} data-testid="comparison">
      <select
        className={styles.input}
        value={field.key}
        disabled={!editable}
        onChange={(event) =>
          props.onChange(withField(event.target.value, fields))
        }
      >
        {fields.map((f) => (
          <option key={f.key} value={f.key}>
            {f.name}
          </option>
        ))}
      </select>
      <select
        className={styles.input}
        value={comparison.operator}
        disabled={!editable}
        onChange={(event) =>
          props.onChange(withOperator(comparison, event.target.value))
        }
      >
        {OPERATORS[field.type].map((operator) => (
          <option key={operator} value={operator}>
            {operatorText(field.type, operator)}
          </option>
        ))}
      </select>
      <ValueInput
        field={field}
        comparison={comparison}
        reference={props.reference}
        editable={editable}
        entryChecks={props.entryChecks ?? true}
        onValue={(value) => props.onChange({ ...comparison, value })}
      />
      {editable && (
        <button type="button" className={styles.small} onClick={props.onRemove}>
          Remove
        </button>
      )}
    </div>
  );
}

/** Without entry checks: empty is no value, a whole number its number, any other text as typed. */
function unchecked(text: string): Checked<number | string | null> {
  const trimmed = text.trim();
  if (trimmed === "") {
    return { ok: true, value: null };
  }
  return {
    ok: true,
    value:
      /^\d+$/.test(trimmed) && Number.isSafeInteger(Number(trimmed))
        ? Number(trimmed)
        : text,
  };
}

function ValueInput(props: {
  field: Field;
  comparison: Comparison;
  reference: EditorReference;
  editable: boolean;
  entryChecks: boolean;
  onValue: (value: unknown) => void;
}) {
  const { field, comparison, editable } = props;
  const value = comparison.value;
  const integer = useEntry<number | string | null>(
    typeof value === "number" || typeof value === "string" ? String(value) : "",
    (text) =>
      props.entryChecks ? checkInteger(field.name, text) : unchecked(text),
    props.onValue,
  );
  if (field.type === "integer") {
    return (
      <span className={styles.valueCell}>
        <input
          type="number"
          step={1}
          className={styles.input}
          disabled={!editable}
          {...integer.input}
        />
        <Refused message={integer.message} />
      </span>
    );
  }
  if (field.type === "boolean") {
    return (
      <select
        className={styles.input}
        value={value === true ? "yes" : value === false ? "no" : ""}
        disabled={!editable}
        onChange={(event) =>
          props.onValue(
            event.target.value === "" ? null : event.target.value === "yes",
          )
        }
      >
        <option value="" />
        <option value="yes">Yes</option>
        <option value="no">No</option>
      </select>
    );
  }
  const options = fieldValues(field, props.reference);
  if (isListed(comparison.operator)) {
    const chosen = Array.isArray(value) ? value.map(String) : [];
    return (
      <span className={styles.valueCell}>
        {options.map((option) => (
          <Check
            key={option.value}
            text={option.text}
            checked={chosen.includes(option.value)}
            disabled={!editable}
            onChange={(checked) =>
              props.onValue(
                options
                  .map((o) => o.value)
                  .filter((v) =>
                    v === option.value ? checked : chosen.includes(v),
                  ),
              )
            }
          />
        ))}
      </span>
    );
  }
  return (
    <select
      className={styles.input}
      value={typeof value === "string" ? value : ""}
      disabled={!editable}
      onChange={(event) =>
        props.onValue(event.target.value === "" ? null : event.target.value)
      }
    >
      <option value="" />
      {options.map((option) => (
        <option key={option.value} value={option.value}>
          {option.text}
        </option>
      ))}
    </select>
  );
}
