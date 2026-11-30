// The panel's shared inputs (P-37 spec Section 6.6 item 7): an input checked when it leaves its field, the refused
// value's message under it, and a checkbox with its label.
import { useState, type ChangeEvent, type KeyboardEvent } from "react";
import type { Checked } from "./checks";
import styles from "./editor.module.css";

/** A text input whose value is checked when it leaves the input (blur or Enter). */
export function useEntry<T>(
  current: string,
  check: (text: string) => Checked<T>,
  apply: (value: T) => void,
) {
  const [text, setText] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const commit = () => {
    if (text === null) {
      return;
    }
    const checked = check(text);
    if (checked.ok) {
      setText(null);
      setMessage(null);
      apply(checked.value);
    } else {
      setMessage(checked.message);
    }
  };
  return {
    message,
    input: {
      value: text ?? current,
      onChange: (event: ChangeEvent<HTMLInputElement>) =>
        setText(event.target.value),
      onBlur: commit,
      onKeyDown: (event: KeyboardEvent<HTMLInputElement>) => {
        if (event.key === "Enter") {
          commit();
        }
      },
    },
  };
}

export function Refused({ message }: { message: string | null }) {
  return message === null ? null : (
    <p className={styles.refused} role="alert">
      {message}
    </p>
  );
}

export function Check(props: {
  text: string;
  checked: boolean;
  disabled: boolean;
  onChange: (checked: boolean) => void;
}) {
  return (
    <label className={styles.check}>
      <input
        type="checkbox"
        checked={props.checked}
        disabled={props.disabled}
        onChange={(event) => props.onChange(event.target.checked)}
      />
      {props.text}
    </label>
  );
}
