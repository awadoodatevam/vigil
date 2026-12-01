// DC-S09 The AI settings screen's content (P-39 spec Section 6.7; VD-L-11, VD-C-48 to VD-C-52): the heading row with
// "Refresh", then "Providers per task", "Data routing", "Usage and cost" and "Usage log", each with Loading or
// PartError in its place.
import { useId, type ReactNode, type RefObject } from "react";
import type {
  AiProvider,
  AiSettings,
  AiTask,
  AiUsageCounts,
  AiUsageLine,
  AiUsageRecords,
  AiUsageSummary,
} from "../api/types";
import { ConfirmDialog } from "../dialog/ConfirmDialog";
import { incidentNumber } from "../format/names";
import { viewerTime } from "../format/time";
import { ActionFailed, Loading, PartError } from "../states/states";
import styles from "./ai.module.css";
import {
  NO_USAGE,
  ROUTING_SENTENCE,
  allowedText,
  categoryText,
  costText,
  countText,
  locationTag,
  noUsage,
  offered,
  outcomeName,
  positionText,
  providerName,
  providersByKey,
  routingColumns,
  selectable,
  similarityNote,
  similarityQuestion,
  taskName,
  unitsText,
} from "./texts";

export interface Part<T> {
  data: T | undefined;
  failure: string | null;
  onTryAgain: () => void;
}

/** The state of a save control: its request, "Saved.", its refusals and its action-failed line. */
export interface SaveState {
  saving: boolean;
  saved: boolean;
  problems: string[];
  /** The line under the control: "Could not save. {reason}" or the permission refusal. */
  failure: string | null;
}

export const IDLE_SAVE: SaveState = {
  saving: false,
  saved: false,
  problems: [],
  failure: null,
};

export interface UsageLog {
  /** The pages read so far; undefined before the first answer. */
  pages: AiUsageRecords[] | undefined;
  failure: string | null;
  onTryAgain: () => void;
  /** Whether the address filters the log by a request group. */
  filtered: boolean;
  hasMore: boolean;
  loadingMore: boolean;
  moreFailure: string | null;
  onShowMore: () => void;
  onShowAll: () => void;
  /** The log card, scrolled into view when the screen opens filtered. */
  sectionRef?: RefObject<HTMLElement | null>;
}

export type OrderTask = "SL-T-1" | "SL-T-2";

export interface AiSettingsViewProps {
  settings: Part<AiSettings>;
  summary: Part<AiUsageSummary>;
  log: UsageLog;
  /** Whether a read runs ("Refresh" disabled). */
  fetching: boolean;
  onRefresh: () => void;
  product: string;
  /** Whether the user holds `manage_ai_settings`. */
  canManage: boolean;
  /** The SL-T-1 and SL-T-2 blocks' lists as edited, and their saves. */
  lists: Record<OrderTask, readonly string[]>;
  orderSaves: Record<OrderTask, SaveState>;
  onMove: (task: OrderTask, index: number, by: -1 | 1) => void;
  onRemove: (task: OrderTask, index: number) => void;
  onAdd: (task: OrderTask, providerKey: string) => void;
  onSaveOrder: (task: OrderTask) => void;
  /** The SL-T-3 selection, its save and its confirmation. */
  similarity: string;
  similaritySave: SaveState;
  confirming: boolean;
  onSelectSimilarity: (providerKey: string) => void;
  onSaveSimilarity: () => void;
  onConfirmSimilarity: () => void;
  onCancelSimilarity: () => void;
  /** The data routing table's checked active providers by category, and its save. */
  checks: ReadonlyMap<string, ReadonlySet<string>>;
  routingSave: SaveState;
  onToggle: (category: string, providerKey: string) => void;
  onSaveRouting: () => void;
  now?: Date;
  zone?: string;
}

function partContent<T>(
  part: Part<T>,
  render: (data: T) => ReactNode,
): ReactNode {
  if (part.failure !== null) {
    return <PartError reason={part.failure} onTryAgain={part.onTryAgain} />;
  }
  return part.data === undefined ? (
    <div className={styles.loadingCard}>
      <Loading />
    </div>
  ) : (
    render(part.data)
  );
}

function Section({
  heading,
  children,
  sectionRef,
}: {
  heading: string;
  children: ReactNode;
  sectionRef?: RefObject<HTMLElement | null>;
}) {
  return (
    <section className={styles.section} ref={sectionRef}>
      <h2 className={styles.heading}>{heading}</h2>
      {children}
    </section>
  );
}

export function AiSettingsView(props: AiSettingsViewProps) {
  return (
    <>
      <div className={styles.headingRow}>
        <h1>AI settings</h1>
        <button
          type="button"
          className={styles.refresh}
          onClick={props.onRefresh}
          disabled={props.fetching}
        >
          Refresh
        </button>
      </div>
      <div className={styles.sections}>
        <Section heading="Providers per task">
          {partContent(props.settings, (settings) => (
            <div className={styles.blocks}>
              {settings.tasks.map((task) =>
                task.task === "SL-T-3" ? (
                  <SimilarityBlock
                    key={task.task}
                    task={task}
                    config={settings}
                    {...props}
                  />
                ) : (
                  <OrderBlock
                    key={task.task}
                    task={task}
                    config={settings}
                    {...props}
                  />
                ),
              )}
            </div>
          ))}
        </Section>
        <Section heading="Data routing">
          {partContent(props.settings, (settings) => (
            <RoutingCard {...props} config={settings} />
          ))}
        </Section>
        <Section heading="Usage and cost">
          {partContent(props.summary, (summary) => (
            <UsageTables summary={summary} />
          ))}
        </Section>
        <Section heading="Usage log" sectionRef={props.log.sectionRef}>
          {partContent(
            {
              data: props.log.pages,
              failure: props.log.failure,
              onTryAgain: props.log.onTryAgain,
            },
            (pages) => (
              <UsageLogCard
                pages={pages}
                log={props.log}
                now={props.now}
                zone={props.zone}
              />
            ),
          )}
        </Section>
      </div>
    </>
  );
}

/** The refusals, one per line, and the action-failed line of a save (VD-C-15). */
function SaveLines({ save }: { save: SaveState }) {
  return (
    <>
      {save.problems.map((problem, index) => (
        <p key={index} className={styles.problem} role="alert">
          {problem}
        </p>
      ))}
      {save.failure !== null && (
        <p className={styles.problem} role="alert">
          {save.failure}
        </p>
      )}
    </>
  );
}

function OrderBlock(
  props: AiSettingsViewProps & { task: AiTask; config: AiSettings },
) {
  const { task, config: settings, canManage } = props;
  const key = task.task as OrderTask;
  const keys = props.lists[key] ?? task.provider_keys;
  const providers = providersByKey(settings);
  const options = offered(task, keys, settings.providers);
  const save = props.orderSaves[key];
  const selectId = useId();
  return (
    <div className={styles.card} data-task={task.task}>
      <p className={styles.taskName}>{taskName(task.task)}</p>
      <p className={styles.allowed}>{allowedText(task)}</p>
      <ol className={styles.list}>
        {keys.map((providerKey, index) => {
          const provider = providers.get(providerKey);
          return (
            <li key={providerKey + index} className={styles.providerRow}>
              <span className={styles.providerName}>
                {index + 1}. {provider ? providerName(provider) : providerKey}
              </span>
              {provider && (
                <span className={styles.tag}>
                  {locationTag(provider.location)}
                </span>
              )}
              <span className={index === 0 ? styles.chosen : styles.fallback}>
                {positionText(index + 1)}
              </span>
              {canManage && (
                <span className={styles.rowControls}>
                  <button
                    type="button"
                    className={styles.small}
                    disabled={index === 0}
                    onClick={() => props.onMove(key, index, -1)}
                  >
                    Move up
                  </button>
                  <button
                    type="button"
                    className={styles.small}
                    disabled={index === keys.length - 1}
                    onClick={() => props.onMove(key, index, 1)}
                  >
                    Move down
                  </button>
                  <button
                    type="button"
                    className={styles.small}
                    onClick={() => props.onRemove(key, index)}
                  >
                    Remove
                  </button>
                </span>
              )}
            </li>
          );
        })}
      </ol>
      {canManage && (
        <div className={styles.controls}>
          {options.length > 0 && (
            <span className={styles.field}>
              <label className={styles.fieldLabel} htmlFor={selectId}>
                Add provider
              </label>
              <select
                id={selectId}
                className={styles.select}
                value=""
                onChange={(event) => {
                  if (event.target.value !== "") {
                    props.onAdd(key, event.target.value);
                  }
                }}
              >
                <option value=""></option>
                {options.map((option) => (
                  <option key={option.provider_key} value={option.provider_key}>
                    {providerName(option)}
                  </option>
                ))}
              </select>
            </span>
          )}
          <button
            type="button"
            className={styles.primary}
            disabled={save.saving}
            onClick={() => props.onSaveOrder(key)}
          >
            Save
          </button>
          {save.saved && <span className={styles.saved}>Saved.</span>}
        </div>
      )}
      <SaveLines save={save} />
    </div>
  );
}

function SimilarityBlock(
  props: AiSettingsViewProps & { task: AiTask; config: AiSettings },
) {
  const { task, config: settings, canManage } = props;
  const providers = providersByKey(settings);
  const stored = task.provider_keys[0] ?? "";
  const storedProvider = providers.get(stored);
  const options = selectable(task, settings.providers);
  const selectId = useId();
  const n = settings.embedding.past_incidents;
  const chosen = providers.get(props.similarity);
  const save = props.similaritySave;
  return (
    <div className={styles.card} data-task={task.task}>
      <p className={styles.taskName}>{taskName(task.task)}</p>
      <p className={styles.allowed}>{allowedText(task)}</p>
      {canManage ? (
        <span className={`${styles.field} ${styles.below}`}>
          <label className={styles.fieldLabel} htmlFor={selectId}>
            Provider
          </label>
          <select
            id={selectId}
            className={styles.select}
            value={props.similarity}
            onChange={(event) => props.onSelectSimilarity(event.target.value)}
          >
            {options.map((option) => (
              <option key={option.provider_key} value={option.provider_key}>
                {providerName(option)}
              </option>
            ))}
          </select>
        </span>
      ) : (
        <p className={`${styles.line} ${styles.below}`}>
          <span className={styles.label}>Provider:</span>{" "}
          {storedProvider ? providerName(storedProvider) : stored}
        </p>
      )}
      <p className={styles.note}>{similarityNote(n)}</p>
      <p className={styles.embedding}>
        <span className={styles.embeddingLabel}>Embeddings:</span>{" "}
        <span
          className={
            settings.embedding.state === "ready" ? styles.ready : styles.busy
          }
        >
          {settings.embedding.state === "ready" ? "Ready" : "Re-embedding"}
        </span>
      </p>
      {canManage && (
        <div className={styles.controls}>
          <button
            type="button"
            className={styles.primary}
            disabled={save.saving || props.similarity === stored}
            onClick={props.onSaveSimilarity}
          >
            Save
          </button>
          {save.saved && <span className={styles.saved}>Saved.</span>}
        </div>
      )}
      <SaveLines save={save} />
      {canManage && (
        <ConfirmDialog
          question={similarityQuestion(
            chosen ? providerName(chosen) : props.similarity,
            n,
          )}
          confirmLabel="Change provider"
          tone="primary"
          open={props.confirming}
          onConfirm={props.onConfirmSimilarity}
          onCancel={props.onCancelSimilarity}
        />
      )}
    </div>
  );
}

function RoutingCard(props: AiSettingsViewProps & { config: AiSettings }) {
  const { config: settings, canManage } = props;
  const columns = routingColumns(settings.providers);
  return (
    <div className={styles.card}>
      <p className={styles.sentence}>{ROUTING_SENTENCE}</p>
      <div className={styles.tableWrap}>
        <table className={`${styles.table} ${styles.routing}`}>
          <thead>
            <tr>
              <th></th>
              {columns.map((provider) => (
                <th key={provider.provider_key} className={styles.center}>
                  <span className={styles.columnName}>
                    {providerName(provider)}
                  </span>
                  <span className={styles.tag}>
                    {locationTag(provider.location)}
                  </span>
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {settings.data_routing.map((rule) => {
              const text = categoryText(rule.data_category, props.product);
              const checked = props.checks.get(rule.data_category);
              return (
                <tr key={rule.data_category}>
                  <td>
                    <span className={styles.categoryName}>{text.name}</span>
                    <span className={styles.description}>
                      {text.description}
                    </span>
                  </td>
                  {columns.map((provider) => (
                    <td key={provider.provider_key} className={styles.center}>
                      <input
                        type="checkbox"
                        aria-label="allowed"
                        className={styles.checkbox}
                        checked={checked?.has(provider.provider_key) ?? false}
                        disabled={!canManage}
                        onChange={() =>
                          props.onToggle(
                            rule.data_category,
                            provider.provider_key,
                          )
                        }
                      />
                    </td>
                  ))}
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      {canManage && (
        <div className={styles.controls}>
          <button
            type="button"
            className={styles.primary}
            disabled={props.routingSave.saving}
            onClick={props.onSaveRouting}
          >
            Save
          </button>
          {props.routingSave.saved && (
            <span className={styles.saved}>Saved.</span>
          )}
        </div>
      )}
      <SaveLines save={props.routingSave} />
    </div>
  );
}

const USAGE_COLUMNS = [
  "Requests",
  "Succeeded",
  "Unreachable",
  "Provider errors",
  "Not sent by data routing",
  "Input units",
  "Output units",
  "Cost (USD)",
] as const;

function countCells(counts: AiUsageCounts) {
  return (
    <>
      <td className={styles.number}>{countText(counts.requests)}</td>
      <td className={styles.number}>{countText(counts.succeeded)}</td>
      <td className={styles.number}>{countText(counts.unreachable)}</td>
      <td className={styles.number}>{countText(counts.provider_errors)}</td>
      <td className={styles.number}>{countText(counts.not_sent)}</td>
      <UnitsCell counts={counts} units={counts.input_units} />
      <UnitsCell counts={counts} units={counts.output_units} />
      <td className={styles.number}>{costText(counts.cost)}</td>
    </>
  );
}

function UnitsCell({
  counts,
  units,
}: {
  counts: AiUsageCounts;
  units: number;
}) {
  return (
    <td className={styles.number}>
      {counts.units_not_reported ? (
        <span className={styles.notReported}>{unitsText(counts, units)}</span>
      ) : (
        unitsText(counts, units)
      )}
    </td>
  );
}

function UsageTable({
  title,
  first,
  rows,
  total,
}: {
  title: string;
  first: string;
  rows: { key: string; head: ReactNode; counts: AiUsageCounts }[];
  total: AiUsageCounts;
}) {
  return (
    <div className={styles.usageTable}>
      <p className={styles.tableTitle}>{title}</p>
      <div className={styles.tableWrap}>
        <table className={styles.table}>
          <thead>
            <tr>
              <th>{first}</th>
              {USAGE_COLUMNS.map((column) => (
                <th key={column} className={styles.number}>
                  {column}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.key}>
                <td>{row.head}</td>
                {countCells(row.counts)}
              </tr>
            ))}
            <tr className={styles.total}>
              <td>Total</td>
              {countCells(total)}
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  );
}

export function UsageTables({ summary }: { summary: AiUsageSummary }) {
  if (noUsage(summary.total)) {
    return (
      <div className={styles.card}>
        <p className={styles.empty}>{NO_USAGE}</p>
      </div>
    );
  }
  return (
    <div className={`${styles.card} ${styles.usage}`}>
      <UsageTable
        title="By provider"
        first="Provider"
        rows={summary.by_provider.map((row) => ({
          key: row.provider_key,
          head: (
            <>
              {providerName(row)}{" "}
              <span className={styles.tag}>{locationTag(row.location)}</span>
            </>
          ),
          counts: row,
        }))}
        total={summary.total}
      />
      <UsageTable
        title="By task"
        first="Task"
        rows={summary.by_task.map((row) => ({
          key: row.task,
          head: taskName(row.task),
          counts: row,
        }))}
        total={summary.total}
      />
    </div>
  );
}

function LogLine({
  line,
  now,
  zone,
}: {
  line: AiUsageLine;
  now?: Date;
  zone?: string;
}) {
  const position = positionText(line.fallback_position);
  return (
    <tr>
      <td className={styles.time}>{viewerTime(line.started_at, now, zone)}</td>
      <td>{taskName(line.task)}</td>
      <td>
        {line.provider_kind === null
          ? line.model_name
          : providerName({
              provider_kind: line.provider_kind,
              model_name: line.model_name,
            })}{" "}
        <span className={styles.tag}>{locationTag(line.location)}</span>
      </td>
      <td
        className={
          line.fallback_position === 1 ? styles.chosen : styles.fallback
        }
      >
        {position}
      </td>
      <td className={styles.outcome} data-outcome={line.outcome}>
        {outcomeName(line.outcome)}
      </td>
      <td className={styles.number}>{countText(line.input_units)}</td>
      <td className={styles.number}>{countText(line.output_units)}</td>
      <td className={styles.number}>{costText(line.cost)}</td>
      <td className={styles.incident}>
        {line.incident_number === null
          ? ""
          : incidentNumber(line.incident_number)}
      </td>
    </tr>
  );
}

const LOG_COLUMNS = [
  "Time",
  "Task",
  "Provider",
  "Position",
  "Outcome",
  "Input units",
  "Output units",
  "Cost",
  "Incident",
] as const;

export function UsageLogCard({
  pages,
  log,
  now,
  zone,
}: {
  pages: AiUsageRecords[];
  log: UsageLog;
  now?: Date;
  zone?: string;
}) {
  const lines = pages.flatMap((page) => page.items);
  const group = pages[0]?.group ?? null;
  return (
    <div className={styles.tableCard}>
      {log.filtered && (
        <div className={styles.groupHeader}>
          {group !== null && (
            <>
              <span className={styles.groupTitle}>
                One investigation of{" "}
                {group.incident_number === null
                  ? ""
                  : incidentNumber(group.incident_number)}
                , started{" "}
                <span className={styles.time}>
                  {viewerTime(group.started_at, now, zone)}
                </span>
              </span>
              <span className={styles.external}>
                Requests to external providers: {group.external_requests}
              </span>
            </>
          )}
          <button
            type="button"
            className={`${styles.small} ${styles.showAll}`}
            onClick={log.onShowAll}
          >
            Show all
          </button>
        </div>
      )}
      {lines.length === 0 ? (
        <p className={styles.logEmpty}>{NO_USAGE}</p>
      ) : (
        <table className={`${styles.table} ${styles.log}`}>
          <thead>
            <tr>
              {LOG_COLUMNS.map((column) => (
                <th
                  key={column}
                  className={
                    column === "Input units" ||
                    column === "Output units" ||
                    column === "Cost"
                      ? styles.number
                      : undefined
                  }
                >
                  {column}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {lines.map((line, index) => (
              <LogLine key={index} line={line} now={now} zone={zone} />
            ))}
          </tbody>
        </table>
      )}
      {log.hasMore && (
        <div className={styles.more}>
          <button
            type="button"
            onClick={log.onShowMore}
            disabled={log.loadingMore}
          >
            Show more
          </button>
          {log.moreFailure !== null && (
            <ActionFailed action="show more" reason={log.moreFailure} />
          )}
        </div>
      )}
    </div>
  );
}

export type { AiProvider };
