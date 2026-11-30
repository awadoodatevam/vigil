// The editing canvas (DC-S06-04 to DC-S06-07, DC-S06-10, AR-W-03, VD-C-32; P-37 spec Section 6.5): the run canvas's
// step cards and connections on @xyflow/react, with a drop from the palette, connecting, selecting, moving, deleting,
// wheel zoom in steps of 10 % and panning. In Viewing mode nothing can be moved, connected or deleted.
import {
  ReactFlow,
  useReactFlow,
  type Connection,
  type EdgeChange,
  type NodeChange,
} from "@xyflow/react";
import { useEffect, useMemo, useRef, useState } from "react";
import type { StepType, TeamName } from "../api/types";
// RunCanvas imports the library's structural stylesheet before the canvas module (VD-R-14).
import { NO_TEXTS } from "../canvas/RunCanvas";
import canvasStyles from "../canvas/canvas.module.css";
import { MAX_ZOOM, MIN_ZOOM, zoomIn, zoomOut } from "../canvas/follow";
import { contentCardData, type RunEdge, type StepNode } from "../canvas/graph";
import { nodeTypes } from "../canvas/nodes";
import { connectionId, type EditorContent } from "./content";
import styles from "./editor.module.css";
import type { StepProblem } from "./Problems";

/** The data type of a palette item dragged onto the canvas. */
export const STEP_TYPE_DATA = "application/x-vigil-step-type";

const NO_LABEL = null as unknown as string;

export interface Selection {
  steps: readonly string[];
  connections: readonly string[];
}

export const NO_SELECTION: Selection = { steps: [], connections: [] };

export type Size = { width: number; height: number };

export interface EditorCanvasProps {
  content: EditorContent;
  teams: readonly TeamName[];
  editable: boolean;
  selection: Selection;
  /** Changes the selection from the current one (node and edge changes of one click arrive separately). */
  onSelection: (update: (selection: Selection) => Selection) => void;
  /** The rendered card sizes, as the library measured them. */
  onSizes: (sizes: ReadonlyMap<string, Size>) => void;
  onMove: (positions: ReadonlyMap<string, { x: number; y: number }>) => void;
  onConnect: (connection: {
    from_step_id: string;
    from_output: string;
    to_step_id: string;
  }) => void;
  onDrop: (type: StepType, position: { x: number; y: number }) => void;
  onDelete: () => void;
  /** The validation display's steps (DC-S06-12, P-45): red outlines and the messages on hover. */
  problems?: ReadonlyMap<string, StepProblem>;
}

const isStepType = (value: string): value is StepType =>
  Object.hasOwn(nodeTypes, value);

export function EditorCanvas(props: EditorCanvasProps) {
  const { content, editable, selection, problems } = props;
  const flow = useReactFlow<StepNode, RunEdge>();
  const box = useRef<HTMLDivElement>(null);
  const [sizes, setSizes] = useState<Map<string, Size>>(new Map());
  const [dragged, setDragged] = useState<Map<string, { x: number; y: number }>>(
    new Map(),
  );
  const onSizes = props.onSizes;
  useEffect(() => onSizes(sizes), [sizes, onSizes]);

  const nodes: StepNode[] = useMemo(
    () =>
      content.steps.map((step) => {
        const size = sizes.get(step.step_id);
        const problem = problems?.get(step.step_id);
        const data = contentCardData(step, props.teams, editable);
        return {
          id: step.step_id,
          type: step.type,
          position: dragged.get(step.step_id) ?? step.position,
          data: problem
            ? {
                ...data,
                problem: problem.title,
                problemOutputs: problem.outputs,
              }
            : data,
          draggable: editable,
          connectable: editable,
          selectable: true,
          selected: selection.steps.includes(step.step_id),
          ...(size ? { measured: size } : {}),
        };
      }),
    [content, sizes, dragged, props.teams, editable, selection, problems],
  );
  const edges: RunEdge[] = useMemo(
    () =>
      content.connections.map((connection) => {
        const id = connectionId(connection);
        return {
          id,
          source: connection.from_step_id,
          sourceHandle: connection.from_output,
          target: connection.to_step_id,
          targetHandle: "in",
          ariaLabel: NO_LABEL,
          focusable: false,
          selectable: true,
          selected: selection.connections.includes(id),
          data: { taken: false },
        };
      }),
    [content, selection],
  );

  const select = (
    kind: "steps" | "connections",
    changes: { id: string; selected: boolean }[],
  ) => {
    if (changes.length === 0) {
      return;
    }
    props.onSelection((current) => {
      const chosen = new Set(current[kind]);
      for (const change of changes) {
        if (change.selected) {
          chosen.add(change.id);
        } else {
          chosen.delete(change.id);
        }
      }
      return { ...current, [kind]: [...chosen] };
    });
  };

  const onNodesChange = (changes: NodeChange<StepNode>[]) => {
    const measured = changes.flatMap((change) =>
      change.type === "dimensions" && change.dimensions
        ? [{ id: change.id, size: change.dimensions }]
        : [],
    );
    if (measured.length > 0) {
      setSizes((current) => {
        const next = new Map(current);
        for (const { id, size } of measured) {
          next.set(id, { width: size.width, height: size.height });
        }
        return next;
      });
    }
    const moved = changes.flatMap((change) =>
      change.type === "position" && change.position && change.dragging
        ? [{ id: change.id, position: change.position }]
        : [],
    );
    if (moved.length > 0) {
      setDragged((current) => {
        const next = new Map(current);
        for (const { id, position } of moved) {
          next.set(id, position);
        }
        return next;
      });
    }
    select(
      "steps",
      changes.flatMap((change) => (change.type === "select" ? [change] : [])),
    );
  };

  const onEdgesChange = (changes: EdgeChange<RunEdge>[]) =>
    select(
      "connections",
      changes.flatMap((change) => (change.type === "select" ? [change] : [])),
    );

  // Delete or Backspace delete the selection while the canvas has the focus: from a press of the pointer inside it until
  // a press outside it (the canvas itself is not a tab stop), not while a text input has the focus.
  const latest = useRef({ editable, onDelete: props.onDelete });
  const onDelete = props.onDelete;
  useEffect(() => {
    latest.current = { editable, onDelete };
  }, [editable, onDelete]);
  useEffect(() => {
    let inside = false;
    const onPointerDown = (event: PointerEvent) => {
      inside =
        box.current !== null &&
        event.target instanceof Node &&
        box.current.contains(event.target);
    };
    const onKeyDown = (event: KeyboardEvent) => {
      const target = event.target;
      if (
        inside &&
        latest.current.editable &&
        (event.key === "Delete" || event.key === "Backspace") &&
        !(target instanceof HTMLInputElement) &&
        !(target instanceof HTMLTextAreaElement) &&
        !(target instanceof HTMLSelectElement)
      ) {
        event.preventDefault();
        latest.current.onDelete();
      }
    };
    document.addEventListener("pointerdown", onPointerDown, true);
    window.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown, true);
      window.removeEventListener("keydown", onKeyDown);
    };
  }, []);

  // The mouse wheel zooms in steps of 10 % around the pointer (DC-S06-10); the page does not scroll.
  useEffect(() => {
    const element = box.current;
    if (element === null) {
      return;
    }
    const onWheel = (event: WheelEvent) => {
      event.preventDefault();
      event.stopPropagation();
      if (event.deltaY === 0) {
        return;
      }
      const viewport = flow.getViewport();
      const zoom =
        event.deltaY < 0 ? zoomIn(viewport.zoom) : zoomOut(viewport.zoom);
      const rect = element.getBoundingClientRect();
      const px = event.clientX - rect.left;
      const py = event.clientY - rect.top;
      const fx = (px - viewport.x) / viewport.zoom;
      const fy = (py - viewport.y) / viewport.zoom;
      void flow.setViewport({ x: px - fx * zoom, y: py - fy * zoom, zoom });
    };
    element.addEventListener("wheel", onWheel, {
      passive: false,
      capture: true,
    });
    return () =>
      element.removeEventListener("wheel", onWheel, { capture: true });
  }, [flow]);

  return (
    <div
      ref={box}
      className={`${canvasStyles.canvas} ${canvasStyles.editing} ${styles.canvas}`}
      data-mode={editable ? "editing" : "viewing"}
      data-testid="editor-canvas"
      onDragOver={(event) => {
        if (editable && event.dataTransfer.types.includes(STEP_TYPE_DATA)) {
          event.preventDefault();
          event.dataTransfer.dropEffect = "copy";
        }
      }}
      onDrop={(event) => {
        const type = event.dataTransfer.getData(STEP_TYPE_DATA);
        if (!editable || !isStepType(type)) {
          return;
        }
        event.preventDefault();
        props.onDrop(
          type,
          flow.screenToFlowPosition({ x: event.clientX, y: event.clientY }),
        );
      }}
    >
      <ReactFlow<StepNode, RunEdge>
        nodes={nodes}
        edges={edges}
        nodeTypes={nodeTypes}
        onNodesChange={onNodesChange}
        onEdgesChange={onEdgesChange}
        onNodeDragStop={(_event, _node, moved) => {
          const positions = new Map(
            moved.map((node) => [node.id, node.position]),
          );
          setDragged(new Map());
          props.onMove(positions);
        }}
        onConnect={(connection: Connection) => {
          if (connection.sourceHandle) {
            props.onConnect({
              from_step_id: connection.source,
              from_output: connection.sourceHandle,
              to_step_id: connection.target,
            });
          }
        }}
        minZoom={MIN_ZOOM}
        maxZoom={MAX_ZOOM}
        fitView
        fitViewOptions={{ padding: 0.1, minZoom: MIN_ZOOM, maxZoom: MAX_ZOOM }}
        panOnDrag
        zoomOnScroll={false}
        zoomOnPinch={false}
        zoomOnDoubleClick={false}
        panOnScroll={false}
        nodesDraggable={editable}
        nodesConnectable={editable}
        elementsSelectable
        selectNodesOnDrag={false}
        multiSelectionKeyCode="Shift"
        selectionKeyCode={null}
        deleteKeyCode={null}
        nodesFocusable={false}
        edgesFocusable={false}
        disableKeyboardA11y
        ariaLabelConfig={NO_TEXTS}
        proOptions={{ hideAttribution: true }}
      />
    </div>
  );
}
