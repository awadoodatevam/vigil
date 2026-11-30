// DC-S08 The routing rules screen's content (P-38 spec Section 6.6; VD-L-10, VD-C-45 to VD-C-47): the heading row with
// "Refresh" in Viewing mode; the header card; one card per rule, or in Editing mode one form per rule.
import { useId } from "react";
import { SeverityBadge } from "../badges/Badges";
import { ComparisonRow } from "../editor/Branches";
import { ROUTING_FIELDS, type EditorReference } from "../editor/fields";
import { viewerTime } from "../format/time";
import { Loading, PageError } from "../states/states";
import styles from "./routing.module.css";
import {
  DEFAULT_RULE,
  EXPLANATION,
  addRule,
  changeRule,
  informedText,
  moveRule,
  newCondition,
  ownerText,
  placeKey,
  removeRule,
  whenText,
  type FormRule,
  type Place,
  type Rule,
  type RuleSet,
} from "./rules";

export interface RulesViewProps {
  /** The latest answer of AR-I-55. */
  data: RuleSet | undefined;
  /** The latest answer of AR-I-50. */
  reference: EditorReference | undefined;
  /** Whether a read runs. */
  fetching: boolean;
  /** The reason when a read failed and no read runs. */
  failure: string | null;
  onRefresh: () => void;
  product: string;
  /** Whether the user holds `manage_routing`. */
  canEdit: boolean;
  /** The form's rules in Editing mode; null in Viewing mode. */
  form: FormRule[] | null;
  onEdit: () => void;
  onChange: (rules: FormRule[]) => void;
  onSave: () => void;
  onCancel: () => void;
  saving: boolean;
  /** "Saved as revision {r}." for 5 s after a save. */
  savedRevision: number | null;
  /** The problems of the last refused save by place key. */
  problems: ReadonlyMap<string, readonly string[]>;
  /** The line under "Save" when a save failed. */
  saveFailure: string | null;
  now?: Date;
  zone?: string;
}

export function RulesView(props: RulesViewProps) {
  const { data, reference } = props;
  if (!props.fetching && props.failure !== null) {
    return <PageError reason={props.failure} onTryAgain={props.onRefresh} />;
  }
  const editing = props.form !== null;
  return (
    <>
      <div className={styles.headingRow}>
        <h1>Routing rules</h1>
        {!editing && (
          <button
            type="button"
            className={styles.refresh}
            onClick={props.onRefresh}
            disabled={props.fetching}
          >
            Refresh
          </button>
        )}
      </div>
      {data === undefined || reference === undefined ? (
        <div className={styles.loadingCard}>
          <Loading />
        </div>
      ) : (
        <div className={styles.parts}>
          <HeaderCard {...props} data={data} />
          {props.form === null
            ? data.rules.map((rule, index) => (
                <RuleCard
                  key={rule.rule_key}
                  rule={rule}
                  position={index + 1}
                  last={index === data.rules.length - 1}
                  reference={reference}
                />
              ))
            : props.form.map((rule, index, rules) => (
                <RuleForm
                  key={index}
                  rule={rule}
                  index={index}
                  count={rules.length}
                  reference={reference}
                  problems={props.problems}
                  onChange={(change) =>
                    props.onChange(changeRule(rules, index, change))
                  }
                  onMove={(by) => props.onChange(moveRule(rules, index, by))}
                  onRemove={() => props.onChange(removeRule(rules, index))}
                />
              ))}
        </div>
      )}
    </>
  );
}

/** "{display name}", or "{product} (automatic)" for a module (DC-U-06). */
function actorText(rules: RuleSet, product: string): string {
  return rules.saved_by.kind === "module"
    ? `${product} (automatic)`
    : (rules.saved_by.display_name ?? "");
}

function Problems({ lines }: { lines: readonly string[] | undefined }) {
  return (lines ?? []).map((line, index) => (
    <p key={index} className={styles.problem} role="alert">
      {line}
    </p>
  ));
}

function HeaderCard(props: RulesViewProps & { data: RuleSet }) {
  const { data } = props;
  const form = props.form;
  return (
    <section
      className={`${styles.card} ${styles.header}`}
      data-testid="routing-header"
    >
      <p className={styles.explanation}>{EXPLANATION}</p>
      <p className={styles.revision}>
        Revision {data.revision}, saved by {actorText(data, props.product)} at{" "}
        <span className={styles.time}>
          {viewerTime(data.saved_at, props.now, props.zone)}
        </span>
        .
      </p>
      {(props.canEdit || form !== null) && (
        <div className={styles.controls}>
          {form === null ? (
            <>
              <button
                type="button"
                className={styles.primary}
                onClick={props.onEdit}
              >
                Edit rules
              </button>
              {props.savedRevision !== null && (
                <span className={styles.saved}>
                  Saved as revision {props.savedRevision}.
                </span>
              )}
            </>
          ) : (
            <>
              <button
                type="button"
                className={styles.small}
                onClick={() => props.onChange(addRule(form))}
              >
                Add rule
              </button>
              <button
                type="button"
                className={styles.primary}
                onClick={props.onSave}
                disabled={props.saving}
              >
                Save
              </button>
              <button
                type="button"
                className={styles.small}
                onClick={props.onCancel}
              >
                Cancel
              </button>
            </>
          )}
        </div>
      )}
      {form !== null && (
        <>
          <Problems lines={props.problems.get(placeKey({ kind: "list" }))} />
          {props.saveFailure !== null && (
            <p className={styles.problem} role="alert">
              {props.saveFailure}
            </p>
          )}
        </>
      )}
    </section>
  );
}

function RuleCard(props: {
  rule: Rule;
  position: number;
  last: boolean;
  reference: EditorReference;
}) {
  const { rule, reference } = props;
  return (
    <section className={styles.card} data-testid="rule-card">
      <div className={styles.first}>
        <span className={styles.position}>{props.position}</span>
        <span className={styles.name}>{rule.name}</span>
      </div>
      <div className={styles.lines}>
        {props.last ? (
          <p className={styles.always}>{DEFAULT_RULE}</p>
        ) : (
          <p>
            <span className={styles.label}>When:</span>{" "}
            {whenText(rule, false, reference)}
          </p>
        )}
        <p>
          <span className={styles.label}>Severity:</span>{" "}
          <SeverityBadge severity={rule.severity} />
        </p>
        <p>
          <span className={styles.label}>Owner:</span>{" "}
          {ownerText(rule, reference)}
        </p>
        <p>
          <span className={styles.label}>Informed:</span>{" "}
          {informedText(rule, reference)}
        </p>
      </div>
    </section>
  );
}

function RuleForm(props: {
  rule: FormRule;
  index: number;
  count: number;
  reference: EditorReference;
  problems: ReadonlyMap<string, readonly string[]>;
  onChange: (change: Partial<FormRule>) => void;
  onMove: (by: -1 | 1) => void;
  onRemove: () => void;
}) {
  const { rule, index, reference } = props;
  const id = useId();
  const last = index === props.count - 1;
  const at = (place: Place) => props.problems.get(placeKey(place));
  return (
    <section className={styles.card} data-testid="rule-form">
      <div className={styles.first}>
        <span className={styles.position}>{index + 1}</span>
      </div>
      <div className={styles.fields}>
        <div className={styles.field}>
          <label className={styles.fieldLabel} htmlFor={`${id}-name`}>
            Name
          </label>
          <input
            id={`${id}-name`}
            type="text"
            className={`${styles.input} ${styles.nameInput}`}
            maxLength={100}
            value={rule.name}
            onChange={(event) => props.onChange({ name: event.target.value })}
          />
          <Problems lines={at({ kind: "name", rule: index })} />
        </div>
        <div className={styles.field}>
          <span className={styles.fieldLabel}>Conditions</span>
          {last ? (
            <p className={styles.always}>{DEFAULT_RULE}</p>
          ) : (
            <>
              {rule.conditions.map((comparison, k) => (
                <div key={k} className={styles.box}>
                  <ComparisonRow
                    comparison={comparison}
                    reference={reference}
                    editable
                    fields={ROUTING_FIELDS}
                    entryChecks={false}
                    onChange={(next) =>
                      props.onChange({
                        conditions: rule.conditions.map((c, j) =>
                          j === k ? next : c,
                        ),
                      })
                    }
                    onRemove={() =>
                      props.onChange({
                        conditions: rule.conditions.filter((_, j) => j !== k),
                      })
                    }
                  />
                  <Problems
                    lines={at({ kind: "condition", rule: index, condition: k })}
                  />
                </div>
              ))}
              <div>
                <button
                  type="button"
                  className={styles.small}
                  onClick={() =>
                    props.onChange({
                      conditions: [...rule.conditions, newCondition()],
                    })
                  }
                >
                  Add condition
                </button>
              </div>
            </>
          )}
          <Problems lines={at({ kind: "conditions", rule: index })} />
        </div>
        <div className={styles.row}>
          <div className={`${styles.field} ${styles.severity}`}>
            <label className={styles.fieldLabel} htmlFor={`${id}-severity`}>
              Severity
            </label>
            <select
              id={`${id}-severity`}
              className={styles.input}
              value={rule.severity}
              onChange={(event) =>
                props.onChange({ severity: event.target.value })
              }
            >
              {["P1", "P2", "P3", "P4"].map((severity) => (
                <option key={severity} value={severity}>
                  {severity}
                </option>
              ))}
            </select>
          </div>
          <div className={`${styles.field} ${styles.wide}`}>
            <label className={styles.fieldLabel} htmlFor={`${id}-owner`}>
              Owner
            </label>
            <select
              id={`${id}-owner`}
              className={styles.input}
              value={rule.ownerMode}
              onChange={(event) =>
                props.onChange({
                  ownerMode:
                    event.target.value === "fixed_team"
                      ? "fixed_team"
                      : "hypothesis_component_owner",
                })
              }
            >
              <option value="fixed_team">Fixed team</option>
              <option value="hypothesis_component_owner">
                Owner of the hypothesis component
              </option>
            </select>
          </div>
          <div className={`${styles.field} ${styles.wide}`}>
            <label className={styles.fieldLabel} htmlFor={`${id}-team`}>
              {rule.ownerMode === "fixed_team" ? "Team" : "Fallback team"}
            </label>
            <select
              id={`${id}-team`}
              className={styles.input}
              value={rule.ownerTeamKey}
              onChange={(event) =>
                props.onChange({ ownerTeamKey: event.target.value })
              }
            >
              <option value="" />
              {reference.teams.map((team) => (
                <option key={team.team_key} value={team.team_key}>
                  {team.name}
                </option>
              ))}
            </select>
            <Problems lines={at({ kind: "team", rule: index })} />
          </div>
        </div>
        <fieldset className={styles.group}>
          <legend className={styles.fieldLabel}>Informed teams</legend>
          <div className={styles.checks}>
            {reference.teams.map((team) => (
              <label key={team.team_key} className={styles.check}>
                <input
                  type="checkbox"
                  checked={rule.informedTeamKeys.includes(team.team_key)}
                  onChange={(event) =>
                    props.onChange({
                      informedTeamKeys: event.target.checked
                        ? [...rule.informedTeamKeys, team.team_key]
                        : rule.informedTeamKeys.filter(
                            (key) => key !== team.team_key,
                          ),
                    })
                  }
                />
                {team.name}
              </label>
            ))}
          </div>
          <Problems lines={at({ kind: "informed", rule: index })} />
        </fieldset>
        <label className={styles.check}>
          <input
            type="checkbox"
            checked={rule.informOwners}
            onChange={(event) =>
              props.onChange({ informOwners: event.target.checked })
            }
          />
          Also inform the owners of affected services
        </label>
        {!last && (
          <div className={styles.ruleControls}>
            <button
              type="button"
              className={styles.small}
              disabled={index === 0}
              onClick={() => props.onMove(-1)}
            >
              Move up
            </button>
            <button
              type="button"
              className={styles.small}
              disabled={index === props.count - 2}
              onClick={() => props.onMove(1)}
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
    </section>
  );
}
