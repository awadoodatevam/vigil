// DC-S09 AI settings (SL-A4-09) at /ai, for `view` (P-39 spec Section 6.7): no topic of its own and no live-interrupted
// line; AR-I-60, AR-I-63 and AR-I-64 are read when the screen opens and on "Refresh", which drops the blocks' unsaved
// changes. The saves need `manage_ai_settings` (AR-I-61, AR-I-62); `request_group_id` in the address filters the log.
import {
  useInfiniteQuery,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import { useSearchParams } from "react-router";
import { ApiFailure, apiPut, reasonOf } from "../api/client";
import type { AiSettings } from "../api/types";
import { SignedInLayout } from "../layout/SignedInLayout";
import { sessionQuery, tenantQuery } from "../session/queries";
import {
  AiSettingsView,
  IDLE_SAVE,
  type OrderTask,
  type SaveState,
} from "./AiSettingsView";
import { recordsQuery, settingsQuery, summaryQuery, TOPICS } from "./queries";
import {
  FORBIDDEN,
  checksOf,
  moved,
  orderRequest,
  problemsOf,
  removed,
  routingRequest,
} from "./texts";

/** "Saved." stands 5 s (DC-U-16). */
export const SAVED_FOR_MS = 5_000;

export function AiSettingsPage() {
  return (
    <SignedInLayout
      access="view"
      screen="AI settings"
      topics={TOPICS}
      live={false}
    >
      <AiSettingsScreen />
    </SignedInLayout>
  );
}

/** The state after a failed save (Section 6.1): the refusals of a 422, the permission text, or the action failure. */
export function failedSave(error: unknown): SaveState {
  if (error instanceof ApiFailure && error.status === 422) {
    return { ...IDLE_SAVE, problems: problemsOf(error.details) };
  }
  if (error instanceof ApiFailure && error.status === 403) {
    return { ...IDLE_SAVE, failure: FORBIDDEN };
  }
  return { ...IDLE_SAVE, failure: `Could not save. ${reasonOf(error)}` };
}

/** A save state with "Saved." that clears itself after 5 s. */
function useSave(): [SaveState, (state: SaveState) => void] {
  const [state, setState] = useState<SaveState>(IDLE_SAVE);
  useEffect(() => {
    if (!state.saved) {
      return;
    }
    const timer = setTimeout(
      () => setState((current) => ({ ...current, saved: false })),
      SAVED_FOR_MS,
    );
    return () => clearTimeout(timer);
  }, [state.saved]);
  return [state, setState];
}

function AiSettingsScreen() {
  const client = useQueryClient();
  const user = useQuery(sessionQuery).data;
  const product = useQuery(tenantQuery).data?.product_display_name ?? "";
  const [params, setParams] = useSearchParams();
  const group = params.get("request_group_id");
  const settings = useQuery(settingsQuery);
  const summary = useQuery(summaryQuery);
  const records = useInfiniteQuery(recordsQuery(group));
  const [lists, setLists] = useState<Partial<Record<OrderTask, string[]>>>({});
  const [similarity, setSimilarity] = useState<string | null>(null);
  const [checks, setChecks] = useState<Map<string, Set<string>> | null>(null);
  const [confirming, setConfirming] = useState(false);
  const saves = {
    "SL-T-1": useSave(),
    "SL-T-2": useSave(),
    "SL-T-3": useSave(),
    routing: useSave(),
  };
  const logRef = useRef<HTMLElement | null>(null);
  const scrolled = useRef(false);
  const logLoaded = records.data !== undefined;

  useEffect(() => {
    if (group !== null && logLoaded && !scrolled.current) {
      scrolled.current = true;
      logRef.current?.scrollIntoView();
    }
  }, [group, logLoaded]);

  const data = settings.data;
  const stored = (task: string) =>
    data?.tasks.find((t) => t.task === task)?.provider_keys ?? [];
  const current = (task: OrderTask) => lists[task] ?? stored(task);
  const shownChecks: Map<string, Set<string>> = checks ??
  (data
    ? checksOf(data.data_routing, data.providers)
    : new Map<string, Set<string>>());

  const updateSettings = (change: (old: AiSettings) => AiSettings) =>
    client.setQueryData(settingsQuery.queryKey, (old) =>
      old === undefined ? old : change(old),
    );

  /** Sends a save; "Saved." after it, or its refusals or failure (Section 6.1). */
  const submit = async (key: keyof typeof saves, send: () => Promise<void>) => {
    const set = saves[key][1];
    set({ ...IDLE_SAVE, saving: true });
    try {
      await send();
      set({ ...IDLE_SAVE, saved: true });
    } catch (error) {
      set(failedSave(error));
    }
  };

  const saveOrder = (task: OrderTask) =>
    submit(task, async () => {
      const saved = await apiPut("/api/v1/ai/task-assignments/{task}", {
        params: { task },
        body: orderRequest(current(task)),
      });
      updateSettings((old) => ({
        ...old,
        tasks: old.tasks.map((t) => (t.task === task ? saved : t)),
      }));
      setLists((old) => ({ ...old, [task]: undefined }));
    });

  const saveSimilarity = () => {
    setConfirming(false);
    return submit("SL-T-3", async () => {
      await apiPut("/api/v1/ai/task-assignments/{task}", {
        params: { task: "SL-T-3" },
        body: orderRequest([similarity ?? stored("SL-T-3")[0]]),
      });
      setSimilarity(null);
      void settings.refetch();
    });
  };

  const saveDataRouting = () =>
    submit("routing", async () => {
      const saved = await apiPut("/api/v1/ai/data-routing", {
        body: routingRequest(data!.data_routing, data!.providers, shownChecks),
      });
      updateSettings((old) => ({ ...old, data_routing: saved.data_routing }));
      setChecks(null);
    });

  const fetching =
    settings.isFetching || summary.isFetching || records.isFetching;
  const recordsFailed = records.isError && !records.isFetchNextPageError;
  return (
    <AiSettingsView
      settings={{
        data,
        failure: settings.isError ? reasonOf(settings.error) : null,
        onTryAgain: () => void settings.refetch(),
      }}
      summary={{
        data: summary.data,
        failure: summary.isError ? reasonOf(summary.error) : null,
        onTryAgain: () => void summary.refetch(),
      }}
      log={{
        pages: records.data?.pages,
        failure: recordsFailed ? reasonOf(records.error) : null,
        onTryAgain: () => void records.refetch(),
        filtered: group !== null,
        hasMore: records.hasNextPage,
        loadingMore: records.isFetchingNextPage,
        moreFailure: records.isFetchNextPageError
          ? reasonOf(records.error)
          : null,
        onShowMore: () => void records.fetchNextPage(),
        onShowAll: () => setParams({}),
        sectionRef: logRef,
      }}
      fetching={fetching}
      onRefresh={() => {
        setLists({});
        setSimilarity(null);
        setChecks(null);
        void settings.refetch();
        void summary.refetch();
        void records.refetch();
      }}
      product={product}
      canManage={user?.permissions.includes("manage_ai_settings") ?? false}
      lists={{ "SL-T-1": current("SL-T-1"), "SL-T-2": current("SL-T-2") }}
      orderSaves={{
        "SL-T-1": saves["SL-T-1"][0],
        "SL-T-2": saves["SL-T-2"][0],
      }}
      onMove={(task, index, by) =>
        setLists((old) => ({ ...old, [task]: moved(current(task), index, by) }))
      }
      onRemove={(task, index) =>
        setLists((old) => ({ ...old, [task]: removed(current(task), index) }))
      }
      onAdd={(task, key) =>
        setLists((old) => ({ ...old, [task]: [...current(task), key] }))
      }
      onSaveOrder={(task) => {
        void saveOrder(task);
      }}
      similarity={similarity ?? stored("SL-T-3")[0] ?? ""}
      similaritySave={saves["SL-T-3"][0]}
      confirming={confirming}
      onSelectSimilarity={setSimilarity}
      onSaveSimilarity={() => setConfirming(true)}
      onConfirmSimilarity={() => void saveSimilarity()}
      onCancelSimilarity={() => setConfirming(false)}
      checks={shownChecks}
      routingSave={saves.routing[0]}
      onToggle={(category, key) => {
        const next = new Map<string, Set<string>>(
          [...shownChecks].map(([c, set]) => [c, new Set(set)]),
        );
        const set = next.get(category) ?? new Set<string>();
        if (set.has(key)) {
          set.delete(key);
        } else {
          set.add(key);
        }
        next.set(category, set);
        setChecks(next);
      }}
      onSaveRouting={() => void saveDataRouting()}
    />
  );
}
