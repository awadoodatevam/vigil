// The validation display (DC-S06-05, DC-S06-12, VD-C-36, VD-C-37; P-45 spec Section 6.4 item 3): the violations of the
// last Publish or draft replay as red outlines with their messages on the steps, and the "Problems ({n})" list under the
// top bar, one line per violation in the answer's order.
import type { EditorContent } from "./content";
import styles from "./editor.module.css";
import type { Violation } from "./queries";

/** The violations of an AR-I-45 refusal's `details.violations`; none when the details hold no list. */
export function violationsOf(
  details: Record<string, unknown> | null,
): Violation[] {
  const list = details?.violations;
  if (!Array.isArray(list)) {
    return [];
  }
  const text = (value: unknown) => (typeof value === "string" ? value : null);
  return list.flatMap((item: unknown) => {
    if (typeof item !== "object" || item === null) {
      return [];
    }
    const v = item as Record<string, unknown>;
    return [
      {
        rule: text(v.rule) ?? "",
        step_id: text(v.step_id),
        output: text(v.output),
        message: text(v.message) ?? "",
      },
    ];
  });
}

export interface StepProblem {
  /** The step's messages joined by a line break: the card's title. */
  title: string;
  /** The named outputs its violations name. */
  outputs: string[];
}

/** The steps with a violation, by step id. */
export function stepProblems(
  violations: readonly Violation[],
): ReadonlyMap<string, StepProblem> {
  const problems = new Map<string, { messages: string[]; outputs: string[] }>();
  for (const violation of violations) {
    if (violation.step_id === null) {
      continue;
    }
    const problem = problems.get(violation.step_id) ?? {
      messages: [],
      outputs: [],
    };
    problem.messages.push(violation.message);
    if (violation.output !== null) {
      problem.outputs.push(violation.output);
    }
    problems.set(violation.step_id, problem);
  }
  return new Map(
    [...problems].map(([id, p]) => [
      id,
      { title: p.messages.join("\n"), outputs: p.outputs },
    ]),
  );
}

export interface ProblemLine {
  text: string;
  /** The step a click selects: set when the violation names a step that is on the canvas. */
  stepId: string | null;
}

/** "{step label}: {message}" for a step on the canvas, the message alone otherwise. */
export function problemLines(
  violations: readonly Violation[],
  content: EditorContent,
): ProblemLine[] {
  return violations.map((violation) => {
    const step = content.steps.find((s) => s.step_id === violation.step_id);
    return step === undefined
      ? { text: violation.message, stepId: null }
      : { text: `${step.label}: ${violation.message}`, stepId: step.step_id };
  });
}

export function Problems({
  lines,
  onSelect,
}: {
  lines: readonly ProblemLine[];
  onSelect: (stepId: string) => void;
}) {
  return (
    <div className={styles.problems} data-testid="problems">
      <h3 className={styles.problemsHeading}>Problems ({lines.length})</h3>
      <ul className={styles.problemLines}>
        {lines.map((line, index) => (
          <li key={index}>
            {line.stepId === null ? (
              <span className={styles.problemLine}>{line.text}</span>
            ) : (
              <button
                type="button"
                className={styles.problemLine}
                onClick={() => onSelect(line.stepId!)}
              >
                {line.text}
              </button>
            )}
          </li>
        ))}
      </ul>
    </div>
  );
}
