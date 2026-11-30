import { expect, it } from "vitest";
import {
  checkBranchName,
  checkDuration,
  checkInteger,
  checkLabel,
  DURATION_BOUNDS,
} from "./checks";
import { setLabel, setParameter } from "./commands";
import { newStep, type EditorContent } from "./content";

const message = (checked: { ok: boolean; message?: string }) =>
  checked.ok ? null : checked.message;

it("DC-TX-07 every message of a value refused on entry", () => {
  expect(message(checkLabel(""))).toBe("Label: must be 1 to 60 characters.");
  expect(message(checkLabel("x".repeat(61)))).toBe(
    "Label: must be 1 to 60 characters.",
  );
  expect(checkLabel("x".repeat(60))).toEqual({
    ok: true,
    value: "x".repeat(60),
  });
  expect(message(checkDuration("Expiry", "59", DURATION_BOUNDS.expiry))).toBe(
    "Expiry: must be from 60 to 86,400",
  );
  expect(message(checkDuration("Timer", "86401", DURATION_BOUNDS.timer))).toBe(
    "Timer: must be from 30 to 86,400",
  );
  expect(
    message(checkDuration("Duration", "1.5", DURATION_BOUNDS.duration)),
  ).toBe("Duration: must be from 1 to 86,400");
  expect(
    message(checkDuration("Maximum wait", "", DURATION_BOUNDS.max_wait)),
  ).toBe("Maximum wait: a value is needed");
  expect(checkDuration("Timer", "120", DURATION_BOUNDS.timer)).toEqual({
    ok: true,
    value: 120,
  });
  expect(DURATION_BOUNDS).toEqual({
    expiry: { min: 60, max: 86_400 },
    max_wait: { min: 60, max: 86_400 },
    timer: { min: 30, max: 86_400 },
    duration: { min: 1, max: 86_400 },
    timeout: { min: 1, max: 86_400 },
  });
  expect(message(checkBranchName("p 1", []))).toBe(
    "Branch name: must be 1 to 64 letters, digits, '.', '_' or '-'.",
  );
  expect(message(checkBranchName("", []))).toBe(
    "Branch name: must be 1 to 64 letters, digits, '.', '_' or '-'.",
  );
  expect(message(checkBranchName("p1", ["p1"]))).toBe(
    "Branches: branch names must be different and must not be 'otherwise'",
  );
  expect(message(checkBranchName("otherwise", []))).toBe(
    "Branches: branch names must be different and must not be 'otherwise'",
  );
  expect(checkBranchName("p1.a_b-c", ["p2"])).toEqual({
    ok: true,
    value: "p1.a_b-c",
  });
  expect(message(checkInteger("Number of alerts", "-1"))).toBe(
    "Branches: '-1' is not a valid value for Number of alerts",
  );
  expect(message(checkInteger("Number of alerts", "2.5"))).toBe(
    "Branches: '2.5' is not a valid value for Number of alerts",
  );
  expect(checkInteger("Number of alerts", "0")).toEqual({ ok: true, value: 0 });
  expect(checkInteger("Number of alerts", "")).toEqual({
    ok: true,
    value: null,
  });
});

it("DC-S06-08 a refused value is not applied and the step keeps its value", () => {
  let content: EditorContent = {
    steps: [newStep("approval", "s-a", { x: 0, y: 0 })],
    connections: [],
  };
  const apply = (name: string, text: string) => {
    const checked = checkDuration("Expiry", text, DURATION_BOUNDS.expiry);
    if (checked.ok) {
      content = setParameter(content, "s-a", name, checked.value);
    }
    return checked;
  };
  expect(apply("expiry", "10").ok).toBe(false);
  expect(content.steps[0].parameters.expiry).toBe(900);
  expect(apply("expiry", "1200").ok).toBe(true);
  expect(content.steps[0].parameters.expiry).toBe(1200);
  const label = checkLabel("");
  if (label.ok) {
    content = setLabel(content, "s-a", label.value);
  }
  expect(content.steps[0].label).toBe("Approval");
});
