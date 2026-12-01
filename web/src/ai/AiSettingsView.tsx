// DC-S09 The AI settings screen's content (P-39 spec Section 6.7; VD-L-11, VD-C-48 to VD-C-52): the heading row with
// "Refresh", then "Providers per task", "Data routing", "Usage and cost" and "Usage log", each with Loading or
// PartError in its place.
import {
  useId,
  type ButtonHTMLAttributes,
  type ReactNode,
  type RefObject,
} from "react";
import type {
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

/** A save control's state: its request, "Saved.", its refusals and its action-failed line. */
export interface SaveState {
  saving: boolean;
  saved: boolean;
  problems: string[];
  /** "Could not save. {reason}" or the permission refusal. */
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
  /** The log's section, scrolled into view when the screen opens filtered. */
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

type BlockProps = AiSettingsViewProps & { task: AiTask; config: AiSettings };

function Button({
  kind,
  ...rest
}: { kind: string } & ButtonHTMLAttributes<HTMLButtonElement>) {
  return <button type="button" className={kind} {...rest} />;
}

function partContent<T>(part: Part<T>, render: (data: T) => ReactNode) {
  if (part.failure !== null) {
    return <PartError reason={part.failure} onTryAgain={part.onTryAgain} />;
  }
  if (part.data === undefined) {
    return (
      <div className={styles.loadingCard}>
        <Loading />
      </div>
    );
  }
  return render(part.data);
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
  const { log } = props;
  const logPart = {
    data: log.pages,
    failure: log.failure,
    onTryAgain: log.onTryAgain,
  };
  return (
    <>
      <div className={styles.headingRow}>
        <h1>AI settings</h1>
        <Button
          kind={styles.refresh}
          onClick={props.onRefresh}
          disabled={props.fetching}
        >
          Refresh
        </Button>
      </div>
      <div className={styles.sections}>
        <Section heading="Providers per task">
          {partContent(props.settings, (config) => (
            <div className={styles.blocks}>
              {config.tasks.map((task) =>
                task.task === "SL-T-3" ? (
                  <SimilarityBlock
                    key={task.task}
                    {...props}
                    task={task}
                    config={config}
                  />
                ) : (
                  <OrderBlock
                    key={task.task}
                    {...props}
                    task={task}
                    config={config}
                  />
                ),
              )}
            </div>
          ))}
        </Section>
        <Section heading="Data routing">
          {partContent(props.settings, (config) => (
            <RoutingCard {...props} config={config} />
          ))}
        </Section>
        <Section heading="Usage and cost">
          {partContent(props.summary, (summary) => (
            <UsageTables summary={summary} />
          ))}
        </Section>
        <Section heading="Usage log" sectionRef={log.sectionRef}>
          {partContent(logPart, (pages) => (
            <UsageLogCard {...props} pages={pages} />
          ))}
        </Section>
      </div>
    </>
  );
}

/** "Save" with "Saved." next to it, then the refusals and the action-failed line under the row (VD-C-15). */
function SaveRow(props: {
  save: SaveState;
  shown: boolean;
  disabled?: boolean;
  onSave: () => void;
  children?: ReactNode;
}) {
  const { save } = props;
  return (
    <>
      {props.shown && (
        <div className={styles.controls}>
          {props.children}
          <Button
            kind={styles.primary}
            disabled={save.saving || props.disabled}
            onClick={props.onSave}
          >
            Save
          </Button>
          {save.saved && <span className={styles.saved}>Saved.</span>}
        </div>
      )}
      {[...save.problems, ...(save.failure === null ? [] : [save.failure])].map(
        (line, index) => (
          <p key={index} className={styles.problem} role="alert">
            {line}
          </p>
        ),
      )}
    </>
  );
}

/** A panel field: the label above its select. */
function Field(props: {
  label: string;
  className?: string;
  children: (id: string) => ReactNode;
}) {
  const id = useId();
  return (
    <span className={`${styles.field} ${props.className ?? ""}`}>
      <label className={styles.fieldLabel} htmlFor={id}>
        {props.label}
      </label>
      {props.children(id)}
    </span>
  );
}

function BlockHead({ task }: { task: AiTask }) {
  return (
    <>
      <p className={styles.taskName}>{taskName(task.task)}</p>
      <p className={styles.allowed}>{allowedText(task)}</p>
    </>
  );
}

function OrderBlock(props: BlockProps) {
  const { task, config, canManage } = props;
  const key = task.task as OrderTask;
  const keys = props.lists[key] ?? task.provider_keys;
  const providers = providersByKey(config);
  const options = offered(task, keys, config.providers);
  const move = (index: number, by: -1 | 1) => () =>
    props.onMove(key, index, by);
  return (
    <div className={styles.card} data-task={task.task}>
      <BlockHead task={task} />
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
                  <Button
                    kind={styles.small}
                    disabled={index === 0}
                    onClick={move(index, -1)}
                  >
                    Move up
                  </Button>
                  <Button
                    kind={styles.small}
                    disabled={index === keys.length - 1}
                    onClick={move(index, 1)}
                  >
                    Move down
                  </Button>
                  <Button
                    kind={styles.small}
                    onClick={() => props.onRemove(key, index)}
                  >
                    Remove
                  </Button>
                </span>
              )}
            </li>
          );
        })}
      </ol>
      <SaveRow
        save={props.orderSaves[key]}
        shown={canManage}
        onSave={() => props.onSaveOrder(key)}
      >
        {options.length > 0 && (
          <Field label="Add provider">
            {(id) => (
              <select
                id={id}
                className={styles.select}
                value=""
                onChange={(event) =>
                  event.target.value !== "" &&
                  props.onAdd(key, event.target.value)
                }
              >
                <option value=""></option>
                {options.map((option) => (
                  <option key={option.provider_key} value={option.provider_key}>
                    {providerName(option)}
                  </option>
                ))}
              </select>
            )}
          </Field>
        )}
      </SaveRow>
    </div>
  );
}

function SimilarityBlock(props: BlockProps) {
  const { task, config, canManage } = props;
  const providers = providersByKey(config);
  const stored = task.provider_keys[0] ?? "";
  const n = config.embedding.past_incidents;
  const name = (key: string) => {
    const provider = providers.get(key);
    return provider ? providerName(provider) : key;
  };
  const ready = config.embedding.state === "ready";
  return (
    <div className={styles.card} data-task={task.task}>
      <BlockHead task={task} />
      {canManage ? (
        <Field label="Provider" className={styles.below}>
          {(id) => (
            <select
              id={id}
              className={styles.select}
              value={props.similarity}
              onChange={(event) => props.onSelectSimilarity(event.target.value)}
            >
              {selectable(task, config.providers).map((option) => (
                <option key={option.provider_key} value={option.provider_key}>
                  {providerName(option)}
                </option>
              ))}
            </select>
          )}
        </Field>
      ) : (
        <p className={`${styles.line} ${styles.below}`}>
          <span className={styles.label}>Provider:</span> {name(stored)}
        </p>
      )}
      <p className={styles.note}>{similarityNote(n)}</p>
      <p className={styles.embedding}>
        <span className={styles.embeddingLabel}>Embeddings:</span>{" "}
        <span className={ready ? styles.ready : styles.busy}>
          {ready ? "Ready" : "Re-embedding"}
        </span>
      </p>
      <SaveRow
        save={props.similaritySave}
        shown={canManage}
        disabled={props.similarity === stored}
        onSave={props.onSaveSimilarity}
      />
      {canManage && (
        <ConfirmDialog
          question={similarityQuestion(name(props.similarity), n)}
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
  const columns = routingColumns(props.config.providers);
  return (
    <div className={styles.card}>
      <p className={styles.sentence}>{ROUTING_SENTENCE}</p>
      <div className={styles.tableWrap}>
        <table className={styles.table}>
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
            {props.config.data_routing.map(({ data_category: category }) => {
              const text = categoryText(category, props.product);
              return (
                <tr key={category}>
                  <td>
                    <span className={styles.categoryName}>{text.name}</span>
                    <span className={styles.description}>
                      {text.description}
                    </span>
                  </td>
                  {columns.map(({ provider_key: key }) => (
                    <td key={key} className={styles.center}>
                      <input
                        type="checkbox"
                        aria-label="allowed"
                        className={styles.checkbox}
                        checked={props.checks.get(category)?.has(key) ?? false}
                        disabled={!props.canManage}
                        onChange={() => props.onToggle(category, key)}
                      />
                    </td>
                  ))}
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      <SaveRow
        save={props.routingSave}
        shown={props.canManage}
        onSave={props.onSaveRouting}
      />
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
];

function CountCells({ counts: c }: { counts: AiUsageCounts }) {
  const units = (n: number) =>
    c.units_not_reported ? (
      <span className={styles.notReported}>{unitsText(c, n)}</span>
    ) : (
      unitsText(c, n)
    );
  const counts = [
    c.requests,
    c.succeeded,
    c.unreachable,
    c.provider_errors,
    c.not_sent,
  ];
  const cells = [
    ...counts.map(countText),
    units(c.input_units),
    units(c.output_units),
    costText(c.cost),
  ];
  return cells.map((cell, index) => (
    <td key={index} className={styles.number}>
      {cell}
    </td>
  ));
}

function UsageTable(props: {
  title: string;
  first: string;
  rows: { key: string; head: ReactNode; counts: AiUsageCounts }[];
  total: AiUsageCounts;
}) {
  const rows = [...props.rows, { key: "", head: "Total", counts: props.total }];
  return (
    <div>
      <p className={styles.tableTitle}>{props.title}</p>
      <div className={styles.tableWrap}>
        <table className={styles.table}>
          <thead>
            <tr>
              <th>{props.first}</th>
              {USAGE_COLUMNS.map((column) => (
                <th key={column} className={styles.number}>
                  {column}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.key} className={row.key ? undefined : styles.total}>
                <td>{row.head}</td>
                <CountCells counts={row.counts} />
              </tr>
            ))}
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
];
const NUMBER_COLUMNS = ["Input units", "Output units", "Cost"];

function LogLine(props: { line: AiUsageLine; now?: Date; zone?: string }) {
  const { line } = props;
  const chosen = line.fallback_position === 1;
  return (
    <tr>
      <td className={styles.time}>
        {viewerTime(line.started_at, props.now, props.zone)}
      </td>
      <td>{taskName(line.task)}</td>
      <td>
        {line.provider_kind === null
          ? line.model_name
          : providerName({ ...line, provider_kind: line.provider_kind })}{" "}
        <span className={styles.tag}>{locationTag(line.location)}</span>
      </td>
      <td className={chosen ? styles.chosen : styles.fallback}>
        {positionText(line.fallback_position)}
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

export function UsageLogCard(
  props: AiSettingsViewProps & { pages: AiUsageRecords[] },
) {
  const { log, now, zone } = props;
  const lines = props.pages.flatMap((page) => page.items);
  const group = props.pages[0]?.group ?? null;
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
          <Button
            kind={`${styles.small} ${styles.showAll}`}
            onClick={log.onShowAll}
          >
            Show all
          </Button>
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
                    NUMBER_COLUMNS.includes(column) ? styles.number : undefined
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
          <Button kind="" onClick={log.onShowMore} disabled={log.loadingMore}>
            Show more
          </Button>
          {log.moreFailure !== null && (
            <ActionFailed action="show more" reason={log.moreFailure} />
          )}
        </div>
      )}
    </div>
  );
}
