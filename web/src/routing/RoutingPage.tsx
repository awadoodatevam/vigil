// DC-S08 Routing rules (SL-A4-08), for `view` (P-38 spec Section 6.6): no topic of its own and no live-interrupted line;
// AR-I-55 and AR-I-50 are read when the screen opens and on "Refresh". "Edit rules" (manage_routing) turns the cards
// into forms; "Save" sends AR-I-56.
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import { ApiFailure, apiPut, reasonOf } from "../api/client";
import { referenceQuery } from "../editor/queries";
import { SignedInLayout } from "../layout/SignedInLayout";
import { sessionQuery, tenantQuery } from "../session/queries";
import { rulesQuery, TOPICS } from "./queries";
import { problemsByPlace, saveRequest, toForm, type FormRule } from "./rules";
import { RulesView } from "./RulesView";

/** "Saved as revision {r}." stands 5 s (DC-U-16's time). */
const SAVED_FOR_MS = 5_000;
const FORBIDDEN = "You do not have permission to do this.";

export function RoutingPage() {
  return (
    <SignedInLayout
      access="view"
      screen="Routing rules"
      topics={TOPICS}
      live={false}
    >
      <RoutingScreen />
    </SignedInLayout>
  );
}

function RoutingScreen() {
  const client = useQueryClient();
  const user = useQuery(sessionQuery).data;
  const product = useQuery(tenantQuery).data?.product_display_name ?? "";
  const rules = useQuery(rulesQuery);
  const reference = useQuery({ ...referenceQuery, refetchOnMount: "always" });
  const [form, setForm] = useState<FormRule[] | null>(null);
  const [saving, setSaving] = useState(false);
  const [savedRevision, setSavedRevision] = useState<number | null>(null);
  const [problems, setProblems] = useState<ReadonlyMap<string, string[]>>(
    new Map(),
  );
  const [saveFailure, setSaveFailure] = useState<string | null>(null);

  useEffect(() => {
    if (savedRevision === null) {
      return;
    }
    const timer = setTimeout(() => setSavedRevision(null), SAVED_FOR_MS);
    return () => clearTimeout(timer);
  }, [savedRevision]);

  const failed = rules.isError
    ? rules.error
    : reference.isError
      ? reference.error
      : null;
  const fetching = rules.isFetching || reference.isFetching;

  const leaveEditing = () => {
    setForm(null);
    setProblems(new Map());
    setSaveFailure(null);
  };

  const save = async () => {
    if (form === null || rules.data === undefined) {
      return;
    }
    setProblems(new Map());
    setSaveFailure(null);
    setSaving(true);
    try {
      const saved = await apiPut("/api/v1/routing/rules", {
        body: saveRequest(rules.data.revision, form),
      });
      client.setQueryData(rulesQuery.queryKey, saved);
      leaveEditing();
      setSavedRevision(saved.revision);
    } catch (error) {
      if (error instanceof ApiFailure && error.status === 422) {
        setProblems(problemsByPlace(error.details));
      } else if (error instanceof ApiFailure && error.status === 403) {
        setSaveFailure(FORBIDDEN);
      } else {
        setSaveFailure(`Could not save. ${reasonOf(error)}`);
      }
    } finally {
      setSaving(false);
    }
  };

  return (
    <RulesView
      data={rules.data}
      reference={reference.data}
      fetching={fetching}
      failure={failed === null ? null : reasonOf(failed)}
      onRefresh={() => {
        void rules.refetch();
        void reference.refetch();
      }}
      product={product}
      canEdit={user?.permissions.includes("manage_routing") ?? false}
      form={form}
      onEdit={() => {
        if (rules.data !== undefined) {
          setSavedRevision(null);
          setForm(toForm(rules.data.rules));
        }
      }}
      onChange={setForm}
      onSave={() => void save()}
      onCancel={leaveEditing}
      saving={saving}
      savedRevision={savedRevision}
      problems={problems}
      saveFailure={saveFailure}
    />
  );
}
