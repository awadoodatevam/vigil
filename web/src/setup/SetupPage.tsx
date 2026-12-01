// DC-S07 Setup and sources (SL-A4-07), for `view` (P-38 spec Section 6.8): no topic of its own, the live-interrupted
// line on (DC-U-08), its "Last update" the last successful poll. AR-I-70 and AR-I-75 are read every 3 s, AR-I-73 when
// the screen opens and after an import. "Test connection", "Edit address" and the import need `manage_setup`.
import {
  useQuery,
  useQueryClient,
  type QueryClient,
} from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import {
  ApiFailure,
  apiPost,
  apiPostForm,
  apiPut,
  reasonOf,
} from "../api/client";
import { SignedInLayout } from "../layout/SignedInLayout";
import { sessionQuery, tenantQuery } from "../session/queries";
import { useNow } from "../workspace/useNow";
import {
  POLLED_KEYS,
  TOPICS,
  gapsQuery,
  serviceMapQuery,
  sourcesQuery,
} from "./queries";
import {
  IDLE,
  SetupView,
  type ImportState,
  type SourceControls,
} from "./SetupView";
import { importedText } from "./texts";

/** "Saved." stands 5 s (DC-U-16). */
export const SAVED_FOR_MS = 5_000;
const FORBIDDEN = "You do not have permission to do this.";

export function SetupPage() {
  return (
    <SignedInLayout
      access="view"
      screen="Setup"
      topics={TOPICS}
      live
      updateKeys={POLLED_KEYS}
    >
      <SetupScreen />
    </SignedInLayout>
  );
}

/** The line of a failed action: 403's text, else "Could not {action}. {reason}" (DC-U-05, DC-U-09). */
function failureLine(action: string, error: unknown): string {
  return error instanceof ApiFailure && error.status === 403
    ? FORBIDDEN
    : `Could not ${action}. ${reasonOf(error)}`;
}

/** Shows "Saved." for the source and hides it 5 s later (an earlier timer of the source is replaced). */
export function showSaved(
  key: string,
  update: (key: string, change: Partial<SourceControls>) => void,
  timers: Map<string, ReturnType<typeof setTimeout>>,
): void {
  update(key, { saved: true });
  clearTimeout(timers.get(key));
  timers.set(
    key,
    setTimeout(() => update(key, { saved: false }), SAVED_FOR_MS),
  );
}

/** After a connection test or an address save: AR-I-70 and AR-I-75 at once. */
export function rereadSources(client: QueryClient) {
  return Promise.all([
    client.refetchQueries({ queryKey: sourcesQuery.queryKey, exact: true }),
    client.refetchQueries({ queryKey: gapsQuery.queryKey, exact: true }),
  ]);
}

/** After an import: AR-I-73 and AR-I-75. */
export function rereadAfterImport(client: QueryClient) {
  return Promise.all([
    client.refetchQueries({ queryKey: serviceMapQuery.queryKey, exact: true }),
    client.refetchQueries({ queryKey: gapsQuery.queryKey, exact: true }),
  ]);
}

function SetupScreen() {
  const client = useQueryClient();
  const user = useQuery(sessionQuery).data;
  const product = useQuery(tenantQuery).data?.product_display_name ?? "";
  const sources = useQuery(sourcesQuery);
  const gaps = useQuery(gapsQuery);
  const serviceMap = useQuery(serviceMapQuery);
  const now = useNow(true);
  const [controls, setControls] = useState<Record<string, SourceControls>>({});
  const savedTimers = useRef(new Map<string, ReturnType<typeof setTimeout>>());
  const file = useRef<File | null>(null);
  const [importState, setImportState] = useState<ImportState>({
    chosen: false,
    importing: false,
    notice: null,
    failure: null,
    inputKey: 0,
  });

  useEffect(() => {
    const timers = savedTimers.current;
    return () => timers.forEach((timer) => clearTimeout(timer));
  }, []);

  const update = (key: string, change: Partial<SourceControls>) =>
    setControls((all) => ({
      ...all,
      [key]: { ...(all[key] ?? IDLE), ...change },
    }));

  const test = async (key: string) => {
    update(key, { testing: true, testFailure: null });
    try {
      await apiPost("/api/v1/setup/sources/{source_key}/connection-tests", {
        params: { source_key: key },
      });
      await rereadSources(client);
      update(key, { testing: false });
    } catch (error) {
      update(key, {
        testing: false,
        testFailure: failureLine("test connection", error),
      });
    }
  };

  const save = async (key: string) => {
    const text = controls[key]?.editing ?? "";
    update(key, { saving: true, refusal: null, saveFailure: null });
    try {
      await apiPut("/api/v1/setup/sources/{source_key}/address", {
        params: { source_key: key },
        body: { address: text },
      });
      update(key, { saving: false, editing: null });
      showSaved(key, update, savedTimers.current);
      void rereadSources(client);
    } catch (error) {
      if (error instanceof ApiFailure && error.status === 422) {
        update(key, { saving: false, refusal: error.reason });
      } else {
        update(key, { saving: false, saveFailure: failureLine("save", error) });
      }
    }
  };

  const importFile = async () => {
    const chosen = file.current;
    if (chosen === null) {
      return;
    }
    setImportState((state) => ({ ...state, importing: true, failure: null }));
    try {
      const form = new FormData();
      form.append("file", chosen, chosen.name);
      const generation = await apiPostForm("/api/v1/setup/service-map", form);
      file.current = null;
      setImportState((state) => ({
        chosen: false,
        importing: false,
        notice: { kind: "success", text: importedText(generation) },
        failure: null,
        inputKey: state.inputKey + 1,
      }));
      void rereadAfterImport(client);
    } catch (error) {
      if (error instanceof ApiFailure && error.status === 422) {
        const problems = Array.isArray(error.details?.problems)
          ? (error.details.problems as unknown[]).map(String)
          : [];
        setImportState((state) => ({
          ...state,
          importing: false,
          notice: { kind: "refusal", problems },
        }));
      } else {
        setImportState((state) => ({
          ...state,
          importing: false,
          failure: failureLine("import", error),
        }));
      }
    }
  };

  return (
    <SetupView
      sources={{
        data: sources.data?.items,
        failure: sources.isError ? reasonOf(sources.error) : null,
        onTryAgain: () => void sources.refetch(),
      }}
      serviceMap={{
        data: serviceMap.data,
        failure: serviceMap.isError ? reasonOf(serviceMap.error) : null,
        onTryAgain: () => void serviceMap.refetch(),
      }}
      gaps={{
        data: gaps.data?.items,
        failure: gaps.isError ? reasonOf(gaps.error) : null,
        onTryAgain: () => void gaps.refetch(),
      }}
      product={product}
      canManage={user?.permissions.includes("manage_setup") ?? false}
      controls={controls}
      onTest={(key) => void test(key)}
      onEdit={(key) => {
        const source = sources.data?.items.find((s) => s.source_key === key);
        update(key, {
          editing: source?.address ?? "",
          refusal: null,
          saveFailure: null,
        });
      }}
      onAddressText={(key, text) => update(key, { editing: text })}
      onSave={(key) => void save(key)}
      onCancel={(key) =>
        update(key, { editing: null, refusal: null, saveFailure: null })
      }
      importState={importState}
      onChoose={(chosen) => {
        file.current = chosen;
        setImportState((state) => ({ ...state, chosen: chosen !== null }));
      }}
      onImport={() => void importFile()}
      now={now}
    />
  );
}
