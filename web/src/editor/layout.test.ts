import type { ElkNode } from "elkjs/lib/elk-api";
import { expect, it } from "vitest";
import { CONTENT } from "../test/content";
import { moveSteps } from "./commands";
import { autoLayout, graphOf, LAYOUT_OPTIONS, NODE_OPTIONS } from "./layout";
import { changed, opened, undone } from "./session";

const sizes = new Map(
  CONTENT.steps.map((step) => [step.step_id, { width: 180, height: 90.4 }]),
);

it("AR-W-04 auto layout uses the options of AR-W-04, rounds positions and is one change", async () => {
  expect(LAYOUT_OPTIONS).toEqual({
    "elk.algorithm": "layered",
    "elk.direction": "RIGHT",
    "elk.layered.considerModelOrder.strategy": "NODES_AND_EDGES",
    "elk.layered.spacing.nodeNodeBetweenLayers": "80",
    "elk.spacing.nodeNode": "40",
    "elk.layered.nodePlacement.strategy": "NETWORK_SIMPLEX",
  });
  expect(NODE_OPTIONS).toEqual({ "elk.portConstraints": "FIXED_ORDER" });
  const graph = graphOf(CONTENT, sizes);
  expect(graph.layoutOptions).toEqual(LAYOUT_OPTIONS);
  expect(graph.children).toHaveLength(CONTENT.steps.length);
  expect(graph.edges).toHaveLength(CONTENT.connections.length);
  const approve = graph.children!.find((c) => c.id === "s-approve")!;
  expect(approve.width).toBe(180);
  expect(approve.height).toBe(90.4);
  expect(approve.layoutOptions).toEqual(NODE_OPTIONS);
  expect(approve.ports!.map((p) => [p.id, p.layoutOptions])).toEqual([
    [
      "s-approve::out::approved",
      { "elk.port.side": "EAST", "elk.port.index": "0" },
    ],
    [
      "s-approve::out::rejected",
      { "elk.port.side": "EAST", "elk.port.index": "1" },
    ],
    [
      "s-approve::out::expired",
      { "elk.port.side": "EAST", "elk.port.index": "2" },
    ],
    ["s-approve::in", { "elk.port.side": "WEST", "elk.port.index": "3" }],
  ]);
  const trigger = graph.children!.find((c) => c.id === "s-trigger")!;
  expect(trigger.ports!.map((p) => p.id)).toEqual(["s-trigger::out::next"]);

  let seen: ElkNode | null = null;
  const fake = (input: ElkNode) => {
    seen = input;
    return Promise.resolve({
      ...input,
      children: input.children!.map((child, k) => ({
        ...child,
        x: k * 10.6,
        y: 0.4,
      })),
    });
  };
  const rounded = await autoLayout(CONTENT, sizes, fake);
  expect(seen).toEqual(graph);
  expect(rounded.get("s-severity")).toEqual({ x: 11, y: 0 });

  const started = performance.now();
  const positions = await autoLayout(CONTENT, sizes);
  expect(performance.now() - started).toBeLessThan(5000);
  expect([...positions.keys()]).toEqual(CONTENT.steps.map((s) => s.step_id));
  for (const position of positions.values()) {
    expect(Number.isInteger(position.x) && Number.isInteger(position.y)).toBe(
      true,
    );
  }
  // Left to right in connection order: every connection of version 1 goes to the right.
  for (const connection of CONTENT.connections) {
    expect(
      positions.get(connection.to_step_id)!.x,
      `${connection.from_step_id} -> ${connection.to_step_id}`,
    ).toBeGreaterThan(positions.get(connection.from_step_id)!.x);
  }
  // One change.
  const session = opened("d", 1, CONTENT);
  const laid = changed(session, "auto_layout", moveSteps(CONTENT, positions));
  expect(laid.stack.done.map((c) => c.kind)).toEqual(["auto_layout"]);
  expect(undone(laid).content).toEqual(CONTENT);
});
