// The Versions panel (P-45 spec Section 7): its lines, the change lists of DC-TX-08 and the publishers of SL-WE-09.
import { expect, it } from "vitest";
import badges from "../badges/badges.module.css";
import { VERSIONS } from "../test/editor";
import { blocks } from "../test/markup";
import { render, textOf } from "../test/render";
import styles from "./editor.module.css";
import {
  originText,
  publisherText,
  VersionsPanel,
  type VersionsPanelProps,
} from "./VersionsPanel";

const noop = () => {};

function panel(over: Partial<VersionsPanelProps> = {}): string {
  return render(
    <VersionsPanel
      state="ready"
      failure={null}
      onTryAgain={noop}
      versions={VERSIONS}
      product="Techfinity"
      canRollBack={true}
      rollingBack={false}
      rollbackFailure={null}
      onRollBack={noop}
      onClose={noop}
      {...over}
    />,
  );
}

/** The texts of each version's block, in order. */
const versionBlocks = (html: string) =>
  [
    ...html.matchAll(
      /<div class="[^"]*" data-version="(\d+)">([\s\S]*?)(?=<div class="[^"]*" data-version=|<\/div>$)/g,
    ),
  ].map((m) => textOf(m[2]));

it("DC-S06-15 the Versions panel's lines, Active, origin, publisher, time and First version", () => {
  const html = panel();
  expect(versionBlocks(html)).toEqual([
    "Version 3ActiveRollback to version 1Platform Administrator09:30:00Removed 'DB Ops second approval'",
    "Version 2Published from a draftPlatform Administrator9 Oct 2026, 16:20Added 'DB Ops second approval'Changed 'Wait for acknowledgement' (timer 600 s → 120 s)Changed 'DB Ops approval' (outgoing connections)Roll back to this version",
    "Version 1SeedTechfinity (automatic)1 Oct 2026, 08:00First versionRoll back to this version",
  ]);
  expect(textOf(html)).toMatch(/^Close/);
  // "Active" is a state chip in the "Resolved" colours, on the active version only.
  expect(html).toContain(
    `<span class="${badges.state}" data-state="resolved">Active</span>`,
  );
  expect(html.match(/>Active</g)).toHaveLength(1);
  expect(html).toContain(`<p class="${styles.firstVersion}">First version</p>`);
  expect(originText(VERSIONS[0])).toBe("Rollback to version 1");
  expect(originText(VERSIONS[1])).toBe("Published from a draft");
  expect(originText(VERSIONS[2])).toBe("Seed");
  // Loading, the failed read and the rollback's failure line under its control.
  expect(textOf(panel({ state: "loading", versions: [] }))).toBe(
    "CloseLoading…",
  );
  expect(
    textOf(panel({ state: "failed", failure: "No connection.", versions: [] })),
  ).toBe("CloseCould not load this part. No connection.Try again");
  expect(
    textOf(
      panel({
        rollbackFailure: {
          number: 1,
          text: "Could not roll back. No connection.",
        },
      }),
    ),
  ).toMatch(
    /First versionRoll back to this versionCould not roll back\. No connection\.$/,
  );
});

it("DC-TX-08 the change list lines in AR-I-42's order", () => {
  const lines = [...panel().matchAll(/<li>([^<]*)<\/li>/g)].map((m) =>
    textOf(m[1]),
  );
  expect(lines).toEqual([
    "Removed 'DB Ops second approval'",
    "Added 'DB Ops second approval'",
    "Changed 'Wait for acknowledgement' (timer 600 s → 120 s)",
    "Changed 'DB Ops approval' (outgoing connections)",
  ]);
});

it("SL-WE-09 who published each version, when, and its changes", () => {
  expect(publisherText(VERSIONS[1], "Techfinity")).toBe(
    "Platform Administrator",
  );
  expect(publisherText(VERSIONS[2], "Techfinity")).toBe(
    "Techfinity (automatic)",
  );
  const html = panel({ canRollBack: false });
  const text = blocks(html);
  expect(text).toEqual([
    "Rollback to version 1",
    "Platform Administrator",
    "09:30:00",
    "Removed 'DB Ops second approval'",
    "Published from a draft",
    "Platform Administrator",
    "9 Oct 2026, 16:20",
    "Added 'DB Ops second approval'",
    "Changed 'Wait for acknowledgement' (timer 600 s → 120 s)",
    "Changed 'DB Ops approval' (outgoing connections)",
    "Seed",
    "Techfinity (automatic)",
    "1 Oct 2026, 08:00",
    "First version",
  ]);
});
