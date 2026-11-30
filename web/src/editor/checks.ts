// The entry checks of the parameter panel (DC-S06-08, DC-TX-07 with BP-A-37; P-37 spec Section 6.6 item 7, complete
// list): a value is applied only when it passes; otherwise its message is shown and the step keeps its value.
import { grouped } from "../format/numbers";

/** A checked value: applied, or refused with its message. */
export type Checked<T> =
  { ok: true; value: T } | { ok: false; message: string };

const refused = <T>(message: string): Checked<T> => ({ ok: false, message });
const accepted = <T>(value: T): Checked<T> => ({ ok: true, value });

/** The Duration bounds of DM Section 9 (seconds). */
export const DURATION_BOUNDS: Record<string, { min: number; max: number }> = {
  expiry: { min: 60, max: 86_400 },
  max_wait: { min: 60, max: 86_400 },
  timer: { min: 30, max: 86_400 },
  duration: { min: 1, max: 86_400 },
  timeout: { min: 1, max: 86_400 },
};

export function checkLabel(text: string): Checked<string> {
  const length = [...text].length;
  return length >= 1 && length <= 60
    ? accepted(text)
    : refused("Label: must be 1 to 60 characters.");
}

/** A Duration: a whole number of seconds in its bounds; empty needs a value. */
export function checkDuration(
  displayName: string,
  text: string,
  bounds: { min: number; max: number },
): Checked<number> {
  const trimmed = text.trim();
  if (trimmed === "") {
    return refused(`${displayName}: a value is needed`);
  }
  const value = Number(trimmed);
  if (!/^\d+$/.test(trimmed) || value < bounds.min || value > bounds.max) {
    return refused(
      `${displayName}: must be from ${grouped(bounds.min, 0)} to ${grouped(bounds.max, 0)}`,
    );
  }
  return accepted(value);
}

const KEY = /^[A-Za-z0-9._-]{1,64}$/;

/** A branch name: a Key (BP-A-37), different from the other branches' names and not `otherwise`. */
export function checkBranchName(
  text: string,
  otherNames: readonly string[],
): Checked<string> {
  if (!KEY.test(text)) {
    return refused(
      "Branch name: must be 1 to 64 letters, digits, '.', '_' or '-'.",
    );
  }
  if (text === "otherwise" || otherNames.includes(text)) {
    return refused(
      "Branches: branch names must be different and must not be 'otherwise'",
    );
  }
  return accepted(text);
}

/** An integer comparison value: a whole number of at least 0; empty leaves the value unset. */
export function checkInteger(
  fieldDisplayName: string,
  text: string,
): Checked<number | null> {
  const trimmed = text.trim();
  if (trimmed === "") {
    return accepted(null);
  }
  if (!/^\d+$/.test(trimmed) || !Number.isSafeInteger(Number(trimmed))) {
    return refused(
      `Branches: '${text}' is not a valid value for ${fieldDisplayName}`,
    );
  }
  return accepted(Number(trimmed));
}
