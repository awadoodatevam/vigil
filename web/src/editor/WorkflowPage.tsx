// DC-S06 Workflow editor, viewing and editing (SL-A4-06, SL-WE-01 to SL-WE-07; P-37 spec Section 6): the route
// `/workflow` for `view`. Viewing mode shows the active version read-only; Editing mode the open draft with the palette
// and the editable panel, for `edit_workflow`. Reads AR-I-40, AR-I-41, AR-I-50 and, in Editing mode, AR-I-42, and
// re-reads on the topic `workflow`; writes through AR-I-43 and AR-I-44. No "Refresh" and no live-interrupted line
// (CTX-D-105 (2)). P-45 (P-45 spec Sections 6.3 to 6.7): "Test replay" with its dialog (AR-I-47, AR-I-48) and panel
// (AR-I-49 on the topic `test-replay:{id}`), "Publish" (AR-I-45) with the validation display, "Versions" (AR-I-42) with
// rollback (AR-I-46), each asking first where DC-U-11 says so.
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { ReactFlowProvider, useReactFlow } from "@xyflow/react";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useBlocker } from "react-router";
import { ApiFailure, apiPost, apiPut, reasonOf } from "../api/client";
import type { components } from "../api/generated/vigil-api";
import type { StepType } from "../api/types";
import {
  MAX_ZOOM,
  MIN_ZOOM,
  moveDuration,
  zoomIn,
  zoomOut,
} from "../canvas/follow";
import type { RunEdge, StepNode } from "../canvas/graph";
import { ConfirmDialog } from "../dialog/ConfirmDialog";
import { SignedInLayout } from "../layout/SignedInLayout";
import { sessionQuery, tenantQuery } from "../session/queries";
import {
  addStep,
  connect,
  deleteSelection,
  moveSteps,
  setBranches,
  setLabel,
  setParameter,
  type ChangeKind,
} from "./commands";
import {
  contentOf,
  newStep,
  newStepId,
  storedForm,
  usedStepIds,
  type EditorContent,
} from "./content";
import {
  EditorCanvas,
  NO_SELECTION,
  type Selection,
  type Size,
} from "./EditorCanvas";
import { EditorView, REFUSAL_TEXT } from "./EditorView";
import { autoLayout } from "./layout";
import { Panel } from "./Panel";
import { problemLines, Problems, stepProblems, violationsOf } from "./Problems";
import {
  candidatesQuery,
  editorTopics,
  referenceQuery,
  stepTypesQuery,
  testReplayQuery,
  versionsQuery,
  workflowQuery,
  type Violation,
  type Workflow,
} from "./queries";
import { ReplayDialog, type ReplaySubject } from "./ReplayDialog";
import { ReplayPanel } from "./ReplayPanel";
import { VersionsPanel } from "./VersionsPanel";
import {
  changed,
  hasUnsavedChanges,
  opened,
  redone,
  saved,
  undone,
  type EditingSession,
} from "./session";

/** The screen name of the tab title "Workflow — {product}" and of the page heading (DC-U-15). */
export const SCREEN_NAME = "Workflow";

export const LEAVE_QUESTION = "You have unsaved changes. Leave without saving?";
const SAVED_FOR_MS = 5_000;
const FORBIDDEN = "You do not have permission to do this.";

/** The question of Publish (DC-U-11): `n` is the active version's number plus one. */
export function publishQuestion(n: number): string {
  return `Publish the draft as version ${n}? New incidents will follow version ${n}. Runs that have started stay on their version.`;
}

/** The question of Roll back (DC-U-11): `k` is the active version's number plus one. */
export function rollbackQuestion(m: number, k: number): string {
  return `Roll back to version ${m}? This publishes version ${k} with the content of version ${m}.`;
}

/** The success notices of DC-S06-14 and DC-S06-15 (VD-C-41). */
export const publishedText = (n: number) => `Version ${n} published.`;
export const rolledBackText = (k: number, m: number) =>
  `Version ${k} published (rollback to version ${m}).`;

/** The state of a read shown in a part: its answer, else its failure, else loading. */
const partState = (query: { data?: unknown; isError: boolean }) =>
  query.data !== undefined ? "ready" : query.isError ? "failed" : "loading";

/**
 * The editing session after a read of AR-I-40 (Section 6.7 item 3): a viewer without `edit_workflow` never edits; with
 * no open draft the session ends; another draft id opens that draft; the same draft keeps the canvas.
 */
export function nextSession(
  session: EditingSession | null,
  workflow: Workflow,
  canEdit: boolean,
): EditingSession | null {
  const draft = workflow.draft;
  if (!canEdit || draft === null) {
    return null;
  }
  if (session !== null && session.draftId === draft.id) {
    return session;
  }
  return opened(draft.id, draft.revision, contentOf(draft.content));
}

/** The line under a control whose action failed: the refusal of DC-U-05, or "Could not {action}. {reason}". */
export function failureText(action: string, error: unknown): string {
  if (error instanceof ApiFailure && error.status === 403) {
    return FORBIDDEN;
  }
  return `Could not ${action}. ${reasonOf(error)}`;
}

const reducedMotion = () =>
  window.matchMedia("(prefers-reduced-motion: reduce)").matches;

const isTextInput = (target: EventTarget | null) =>
  target instanceof HTMLTextAreaElement ||
  (target instanceof HTMLInputElement &&
    target.type !== "checkbox" &&
    target.type !== "radio");

export function WorkflowPage() {
  // The replay the test replay panel shows: its topic is subscribed while the panel is open (AR-I-04).
  const [replayId, setReplayId] = useState<string | null>(null);
  return (
    <SignedInLayout
      access="view"
      screen={SCREEN_NAME}
      topics={editorTopics(replayId)}
      live={false}
    >
      <ReactFlowProvider>
        <WorkflowScreen replayId={replayId} onReplay={setReplayId} />
      </ReactFlowProvider>
    </SignedInLayout>
  );
}

function WorkflowScreen({
  replayId,
  onReplay,
}: {
  replayId: string | null;
  onReplay: (id: string | null) => void;
}) {
  const client = useQueryClient();
  const flow = useReactFlow<StepNode, RunEdge>();
  const user = useQuery(sessionQuery).data;
  const canEdit = user?.permissions.includes("edit_workflow") ?? false;
  const canReplay = user?.permissions.includes("run_test_replay") ?? false;
  const canPublish = user?.permissions.includes("publish_workflow") ?? false;
  const product = useQuery(tenantQuery).data?.product_display_name ?? "";
  const workflow = useQuery(workflowQuery);
  const stepTypes = useQuery(stepTypesQuery);
  const reference = useQuery(referenceQuery);
  const [session, setSession] = useState<EditingSession | null>(null);
  const [versionsOpen, setVersionsOpen] = useState(false);
  const [dialogOpen, setDialogOpen] = useState(false);
  const versions = useQuery({
    ...versionsQuery,
    enabled: session !== null || versionsOpen || dialogOpen,
  });
  const candidates = useQuery({ ...candidatesQuery, enabled: dialogOpen });
  const replay = useQuery({
    ...testReplayQuery(replayId ?? ""),
    enabled: replayId !== null,
  });
  // The validation display (Section 6.4 item 3) and the notices under the top bar (items 2 and 4).
  const [problems, setProblems] = useState<readonly Violation[]>([]);
  const [publishRefusal, setPublishRefusal] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);
  const [confirm, setConfirm] = useState<
    { kind: "publish" } | { kind: "rollback"; number: number } | null
  >(null);
  const [publishing, setPublishing] = useState(false);
  const [publishFailure, setPublishFailure] = useState<string | null>(null);
  const [rollingBack, setRollingBack] = useState(false);
  const [rollbackFailure, setRollbackFailure] = useState<{
    number: number;
    text: string;
  } | null>(null);
  const [startingReplay, setStartingReplay] = useState(false);
  const [startFailure, setStartFailure] = useState<string | null>(null);
  const [selection, setSelection] = useState<Selection>(NO_SELECTION);
  const [refused, setRefused] = useState(false);
  const [starting, setStarting] = useState(false);
  const [editFailure, setEditFailure] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [saveFailure, setSaveFailure] = useState<string | null>(null);
  const [savedRevision, setSavedRevision] = useState<{ r: number } | null>(
    null,
  );
  const sizes = useRef<ReadonlyMap<string, Size>>(new Map());
  // The zoom an animated zoom step is heading for: a step pressed during the animation starts from it.
  const zoomGoal = useRef<{ zoom: number; until: number } | null>(null);
  const zoomBy = (step: (zoom: number) => number) => {
    const goal = zoomGoal.current;
    const now = Date.now();
    const zoom = step(
      goal !== null && now < goal.until ? goal.zoom : flow.getZoom(),
    );
    const duration = moveDuration("zoom", reducedMotion());
    zoomGoal.current = { zoom, until: now + duration + 50 };
    void flow.zoomTo(zoom, { duration });
  };

  // Each read of AR-I-40 (Section 6.2 item 2, Section 6.7 item 3); it also clears the refusal of DC-S06-11.
  const [seen, setSeen] = useState(0);
  if (workflow.data !== undefined && workflow.dataUpdatedAt !== seen) {
    setSeen(workflow.dataUpdatedAt);
    setRefused(false);
    const next = nextSession(session, workflow.data, canEdit);
    if (next !== session) {
      setSession(next);
      setSelection(NO_SELECTION);
    }
  }

  const active = useMemo(
    () =>
      workflow.data ? contentOf(workflow.data.active_version.content) : null,
    [workflow.data],
  );
  const content = session?.content ?? active;
  const unsaved = session !== null && hasUnsavedChanges(session);

  const change = (
    kind: ChangeKind,
    edit: (content: EditorContent) => EditorContent,
  ) => setSession((s) => (s === null ? s : changed(s, kind, edit(s.content))));

  // Undo and redo by the keys, not while a text input has focus (Section 6.3 item 2).
  const editing = session !== null;
  useEffect(() => {
    if (!editing) {
      return;
    }
    const onKey = (event: KeyboardEvent) => {
      if (
        !(event.ctrlKey || event.metaKey) ||
        event.key.toLowerCase() !== "z" ||
        isTextInput(event.target)
      ) {
        return;
      }
      event.preventDefault();
      setSession((s) =>
        s === null ? s : event.shiftKey ? redone(s) : undone(s),
      );
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [editing]);

  // The browser's own leave warning, only while there are unsaved changes (Section 6.7 item 2).
  useEffect(() => {
    if (!unsaved) {
      return;
    }
    const onBeforeUnload = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = "";
    };
    window.addEventListener("beforeunload", onBeforeUnload);
    return () => window.removeEventListener("beforeunload", onBeforeUnload);
  }, [unsaved]);

  // Following a navigation item or a link inside Vigil with unsaved changes asks first; signing out does not.
  const blocker = useBlocker(
    ({ currentLocation, nextLocation }) =>
      unsaved &&
      currentLocation.pathname !== nextLocation.pathname &&
      nextLocation.pathname !== "/login",
  );

  useEffect(() => {
    if (savedRevision === null) {
      return;
    }
    const timer = setTimeout(() => setSavedRevision(null), SAVED_FOR_MS);
    return () => clearTimeout(timer);
  }, [savedRevision]);

  const onSizes = useCallback((measured: ReadonlyMap<string, Size>) => {
    sizes.current = measured;
  }, []);

  const failed = [workflow, stepTypes, reference].find((q) => q.isError);
  const state = failed
    ? "failed"
    : workflow.data && stepTypes.data && reference.data
      ? "ready"
      : "loading";

  async function editDraft() {
    setStarting(true);
    setEditFailure(null);
    try {
      const draft = await apiPost("/api/v1/workflow/draft");
      client.setQueryData(workflowQuery.queryKey, (old) =>
        old === undefined ? old : { ...old, draft },
      );
      setSession(opened(draft.id, draft.revision, contentOf(draft.content)));
      setSelection(NO_SELECTION);
      void client.invalidateQueries({ queryKey: ["workflow"] });
    } catch (error) {
      setEditFailure(failureText("edit draft", error));
    } finally {
      setStarting(false);
    }
  }

  async function saveDraft() {
    if (session === null) {
      return;
    }
    const sent = storedForm(session.content);
    const draftId = session.draftId;
    setSaving(true);
    setSaveFailure(null);
    setSavedRevision(null);
    setSuccess(null);
    try {
      const answer = await apiPut("/api/v1/workflow/draft", {
        body: {
          revision: session.revision,
          content: sent as unknown as components["schemas"]["WorkflowContent"],
        },
      });
      setSession((s) =>
        s !== null && s.draftId === draftId
          ? saved(s, answer.revision, sent)
          : s,
      );
      setSavedRevision({ r: answer.revision });
      void client.invalidateQueries({ queryKey: ["workflow"] });
    } catch (error) {
      if (error instanceof ApiFailure && error.status === 409) {
        setRefused(true);
      } else {
        setSaveFailure(failureText("save draft", error));
      }
    } finally {
      setSaving(false);
    }
  }

  const rereadWorkflow = () => {
    void client.invalidateQueries({ queryKey: workflowQuery.queryKey });
    void client.invalidateQueries({ queryKey: versionsQuery.queryKey });
  };

  async function publish() {
    if (session === null) {
      return;
    }
    setConfirm(null);
    setPublishing(true);
    setPublishFailure(null);
    setSuccess(null);
    try {
      const answer = await apiPost("/api/v1/workflow/draft/publish", {
        body: { revision: session.revision },
      });
      setProblems([]);
      setPublishRefusal(null);
      setSuccess(publishedText(answer.version_number));
      rereadWorkflow();
    } catch (error) {
      if (error instanceof ApiFailure && error.status === 422) {
        setPublishRefusal(error.reason);
        setProblems(violationsOf(error.details));
      } else if (error instanceof ApiFailure && error.status === 409) {
        setRefused(true);
      } else {
        setPublishFailure(failureText("publish", error));
      }
    } finally {
      setPublishing(false);
    }
  }

  async function rollBack(number: number) {
    setConfirm(null);
    setRollingBack(true);
    setRollbackFailure(null);
    setSuccess(null);
    try {
      const answer = await apiPost(
        "/api/v1/workflow/versions/{number}/rollback",
        { params: { number: String(number) } },
      );
      setSuccess(rolledBackText(answer.version_number, number));
      rereadWorkflow();
    } catch (error) {
      if (
        error instanceof ApiFailure &&
        (error.status === 404 || error.status === 409)
      ) {
        setRefused(true);
      } else {
        setRollbackFailure({ number, text: failureText("roll back", error) });
      }
    } finally {
      setRollingBack(false);
    }
  }

  const openDialog = () => {
    client.removeQueries({ queryKey: candidatesQuery.queryKey, exact: true });
    setStartFailure(null);
    setDialogOpen(true);
  };

  async function startReplay(incidentId: string, subject: ReplaySubject) {
    setStartingReplay(true);
    setStartFailure(null);
    setSuccess(null);
    let id: string;
    try {
      const answer = await apiPost("/api/v1/test-replays", {
        body:
          subject.kind === "draft"
            ? {
                incident_id: incidentId,
                subject_kind: "draft",
                draft_revision: subject.revision,
              }
            : {
                incident_id: incidentId,
                subject_kind: "version",
                version_number: subject.number,
              },
      });
      id = answer.test_replay_id;
    } catch (error) {
      setStartFailure(
        error instanceof ApiFailure && error.status === 409
          ? REFUSAL_TEXT
          : failureText("start", error),
      );
      setStartingReplay(false);
      return;
    }
    setStartingReplay(false);
    setDialogOpen(false);
    onReplay(id);
    if (subject.kind === "draft") {
      // A draft replay is a validation: its violations replace the validation display (Section 6.5 item 2).
      try {
        const result = await client.fetchQuery(testReplayQuery(id));
        setProblems(result.violations);
        setPublishRefusal(null);
      } catch {
        // The panel shows its own read and its failure.
      }
    }
  }

  const deleteSelected = () => {
    const steps = new Set(selection.steps);
    const connections = new Set(selection.connections);
    change("delete_selection", (c) => deleteSelection(c, steps, connections));
    setSelection(NO_SELECTION);
  };

  const onDrop = (type: StepType, position: { x: number; y: number }) => {
    if (session === null || active === null) {
      return;
    }
    const id = newStepId(
      usedStepIds(session.content, active, versions.data?.versions ?? []),
    );
    change("add_step", (c) => addStep(c, newStep(type, id, position)));
  };

  const typeNames = new Map(
    (stepTypes.data?.step_types ?? []).map((t) => [t.type, t.display_name]),
  );

  // The panel: exactly one step selected and no connection (Section 6.6 item 1).
  const selectedSteps =
    content?.steps.filter((s) => selection.steps.includes(s.step_id)) ?? [];
  const selectedConnections = selection.connections.filter((id) =>
    content?.connections.some(
      (c) => `${c.from_step_id}--${c.from_output}` === id,
    ),
  );
  const panelStep =
    selectedSteps.length === 1 && selectedConnections.length === 0
      ? selectedSteps[0]
      : null;

  const data = workflow.data;
  const activeNumber = data?.active_version.number ?? 0;
  const shownProblems =
    session === null || content === null || problems.length === 0
      ? null
      : problems;
  return (
    <>
      <EditorView
        state={state}
        failure={failed ? reasonOf(failed.error) : null}
        onTryAgain={() => {
          for (const query of [workflow, stepTypes, reference]) {
            if (query.isError) {
              void query.refetch();
            }
          }
        }}
        bar={
          data === undefined
            ? null
            : {
                name: data.name,
                activeNumber: data.active_version.number,
                revision: session?.revision ?? null,
                unsaved,
                canEdit,
                starting,
                editFailure,
                saving,
                savedRevision: savedRevision?.r ?? null,
                saveFailure,
                canUndo: (session?.stack.done.length ?? 0) > 0,
                canRedo: (session?.stack.undone.length ?? 0) > 0,
                onEditDraft: () => void editDraft(),
                onSave: () => void saveDraft(),
                onUndo: () => setSession((s) => (s === null ? s : undone(s))),
                onRedo: () => setSession((s) => (s === null ? s : redone(s))),
                onAutoLayout: () => {
                  if (session === null) {
                    return;
                  }
                  void autoLayout(session.content, sizes.current).then(
                    (positions) =>
                      change("auto_layout", (c) => moveSteps(c, positions)),
                  );
                },
                onZoomIn: () => zoomBy(zoomIn),
                onZoomOut: () => zoomBy(zoomOut),
                onFit: () =>
                  void flow.fitView({
                    padding: 0.1,
                    minZoom: MIN_ZOOM,
                    maxZoom: MAX_ZOOM,
                    duration: moveDuration("fit", reducedMotion()),
                  }),
                onTestReplay: canReplay ? openDialog : undefined,
                publish: canPublish
                  ? {
                      publishing,
                      failure: publishFailure,
                      onPublish: () => setConfirm({ kind: "publish" }),
                    }
                  : undefined,
                versions: {
                  open: versionsOpen,
                  onToggle: () => setVersionsOpen((open) => !open),
                },
              }
        }
        base={
          session === null ? null : (data?.draft?.base_version_number ?? null)
        }
        refused={refused}
        typeNames={typeNames}
        canvas={
          content === null ? null : (
            <EditorCanvas
              content={content}
              teams={reference.data?.teams ?? []}
              editable={session !== null}
              selection={selection}
              onSelection={setSelection}
              onSizes={onSizes}
              onMove={(positions) =>
                change("move", (c) => moveSteps(c, positions))
              }
              onConnect={(connection) =>
                setSession((s) => {
                  if (s === null) {
                    return s;
                  }
                  const result = connect(s.content, connection);
                  return changed(s, result.kind, result.content);
                })
              }
              onDrop={onDrop}
              onDelete={deleteSelected}
              problems={
                shownProblems === null ? undefined : stepProblems(shownProblems)
              }
            />
          )
        }
        success={success}
        publishRefusal={session === null ? null : publishRefusal}
        problems={
          shownProblems === null || content === null ? null : (
            <Problems
              lines={problemLines(shownProblems, content)}
              onSelect={(stepId) =>
                setSelection({ steps: [stepId], connections: [] })
              }
            />
          )
        }
        versions={
          versionsOpen ? (
            <VersionsPanel
              state={partState(versions)}
              failure={versions.isError ? reasonOf(versions.error) : null}
              onTryAgain={() => void versions.refetch()}
              versions={versions.data?.versions ?? []}
              product={product}
              canRollBack={canPublish}
              rollingBack={rollingBack}
              rollbackFailure={rollbackFailure}
              onRollBack={(number) => setConfirm({ kind: "rollback", number })}
              onClose={() => setVersionsOpen(false)}
            />
          ) : null
        }
        replay={
          replayId === null ? null : (
            <ReplayPanel
              id={replayId}
              state={partState(replay)}
              failure={replay.isError ? reasonOf(replay.error) : null}
              onTryAgain={() => void replay.refetch()}
              result={replay.data ?? null}
              onClose={() => onReplay(null)}
            />
          )
        }
        panel={
          panelStep === null || reference.data === undefined ? null : (
            <Panel
              key={panelStep.step_id}
              step={panelStep}
              definition={stepTypes.data?.step_types.find(
                (t) => t.type === panelStep.type,
              )}
              reference={reference.data}
              editable={session !== null}
              onLabel={(label) =>
                change("label", (c) => setLabel(c, panelStep.step_id, label))
              }
              onParameter={(name, value) =>
                change("parameter", (c) =>
                  setParameter(c, panelStep.step_id, name, value),
                )
              }
              onBranches={(branches, renamed) =>
                change("parameter", (c) =>
                  setBranches(c, panelStep.step_id, branches, renamed),
                )
              }
              onDelete={deleteSelected}
            />
          )
        }
      />
      {dialogOpen && (
        <ReplayDialog
          state={
            candidates.isError || versions.isError
              ? "failed"
              : candidates.data && versions.data
                ? "ready"
                : "loading"
          }
          failure={
            candidates.isError
              ? reasonOf(candidates.error)
              : versions.isError
                ? reasonOf(versions.error)
                : null
          }
          onTryAgain={() => {
            for (const query of [candidates, versions]) {
              if (query.isError) {
                void query.refetch();
              }
            }
          }}
          incidents={candidates.data?.incidents ?? []}
          draft={
            data?.draft
              ? {
                  revision: session?.revision ?? data.draft.revision,
                  unsaved,
                }
              : null
          }
          versions={(versions.data?.versions ?? []).map((v) => v.number)}
          active={activeNumber}
          starting={startingReplay}
          startFailure={startFailure}
          onStart={(incidentId, subject) =>
            void startReplay(incidentId, subject)
          }
          onCancel={() => setDialogOpen(false)}
        />
      )}
      <ConfirmDialog
        question={
          confirm?.kind === "rollback"
            ? rollbackQuestion(confirm.number, activeNumber + 1)
            : publishQuestion(activeNumber + 1)
        }
        confirmLabel={confirm?.kind === "rollback" ? "Roll back" : "Publish"}
        tone="primary"
        open={confirm !== null}
        onConfirm={() => {
          if (confirm?.kind === "rollback") {
            void rollBack(confirm.number);
          } else {
            void publish();
          }
        }}
        onCancel={() => setConfirm(null)}
      />
      <ConfirmDialog
        question={LEAVE_QUESTION}
        confirmLabel="Leave"
        cancelLabel="Stay"
        tone="destructive"
        open={blocker.state === "blocked"}
        onConfirm={() => blocker.proceed?.()}
        onCancel={() => blocker.reset?.()}
      />
    </>
  );
}
