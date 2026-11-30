// "Auto layout" (DC-S06-10, AR-W-04; P-37 spec Section 6.5 item 5): elkjs's layered algorithm with exactly the options
// of AR-W-04 on the rendered card sizes, run in the browser's main thread; positions rounded to whole pixels.
import type { ElkExtendedEdge, ElkNode } from "elkjs/lib/elk-api";
import { namedOutputs } from "../canvas/summaries";
import type { EditorContent } from "./content";

/** The options of AR-W-04 (complete list). */
export const LAYOUT_OPTIONS: Record<string, string> = {
  "elk.algorithm": "layered",
  "elk.direction": "RIGHT",
  "elk.layered.considerModelOrder.strategy": "NODES_AND_EDGES",
  "elk.layered.spacing.nodeNodeBetweenLayers": "80",
  "elk.spacing.nodeNode": "40",
  "elk.layered.nodePlacement.strategy": "NETWORK_SIMPLEX",
};

/** The port constraint of AR-W-04, on each node. */
export const NODE_OPTIONS: Record<string, string> = {
  "elk.portConstraints": "FIXED_ORDER",
};

export type Sizes = ReadonlyMap<string, { width: number; height: number }>;

/** Lays out a graph (elkjs's `layout`). */
export type Layouter = (graph: ElkNode) => Promise<ElkNode>;

/** elkjs, loaded when "Auto layout" is first pressed (its bundle is about 1.4 MB). */
const elkLayout: Layouter = async (graph) => {
  const { default: ELK } = await import("elkjs/lib/elk.bundled.js");
  return new ELK().layout(graph);
};

/**
 * The ELK graph of the content: one node per step at its rendered size, its source ports on the east side in handle
 * order and its target port on the west side (none on a Trigger), one edge per connection; all in content order.
 * `elk.port.index` numbers ports clockwise from the top: the east ports top to bottom, then the west port.
 */
export function graphOf(content: EditorContent, sizes: Sizes): ElkNode {
  const children: ElkNode[] = content.steps.map((step) => {
    const outputs = namedOutputs(step);
    const size = sizes.get(step.step_id) ?? { width: 180, height: 100 };
    return {
      id: step.step_id,
      width: size.width,
      height: size.height,
      layoutOptions: { ...NODE_OPTIONS },
      ports: [
        ...outputs.map((output, index) => ({
          id: `${step.step_id}::out::${output}`,
          width: 8,
          height: 8,
          layoutOptions: {
            "elk.port.side": "EAST",
            "elk.port.index": String(index),
          },
        })),
        ...(step.type === "trigger"
          ? []
          : [
              {
                id: `${step.step_id}::in`,
                width: 8,
                height: 8,
                layoutOptions: {
                  "elk.port.side": "WEST",
                  "elk.port.index": String(outputs.length),
                },
              },
            ]),
      ],
    };
  });
  const ids = new Set(content.steps.map((step) => step.step_id));
  const edges: ElkExtendedEdge[] = content.connections
    .filter(
      (connection) =>
        ids.has(connection.from_step_id) && ids.has(connection.to_step_id),
    )
    .map((connection, index) => ({
      id: `e${index}`,
      sources: [`${connection.from_step_id}::out::${connection.from_output}`],
      targets: [`${connection.to_step_id}::in`],
    }));
  return {
    id: "root",
    layoutOptions: { ...LAYOUT_OPTIONS },
    children,
    edges,
  };
}

/** The laid-out positions of every step, rounded to whole pixels. */
export async function autoLayout(
  content: EditorContent,
  sizes: Sizes,
  layout: Layouter = elkLayout,
): Promise<Map<string, { x: number; y: number }>> {
  const result = await layout(graphOf(content, sizes));
  const positions = new Map<string, { x: number; y: number }>();
  for (const child of result.children ?? []) {
    positions.set(child.id, {
      x: Math.round(child.x ?? 0),
      y: Math.round(child.y ?? 0),
    });
  }
  return positions;
}
