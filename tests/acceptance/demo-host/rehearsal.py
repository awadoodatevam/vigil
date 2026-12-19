"""SB-T-08's verdict on one rehearsal (P-34 spec Section 6.7 items 1 and 2).

Reads tests/acceptance/results/P-34-rehearsal-{n}.txt, written by the owner from the rehearsal's recording, one item
per line in this order: "date {YYYY-MM-DD}"; "SB-S00 {m:ss}" to "SB-S10 {m:ss}" (the time in the recording at which
each scene starts); "end {m:ss}" (the end of SB-S10); "DC-ASM-01 yes|no"; "DC-ASM-03 yes|no"; "DC-ASM-04 yes|no";
"SB-ASM-01 yes|no". Lines starting with "#" are comments. Writes {file without .txt}.json with each scene's duration
against its budget (30-jazz-storyboard Section 7.1), the length and the assumptions, prints PASS or FAIL per
criterion and exits 0 when every criterion passed, 1 when one failed; a file it cannot read ends with
"Line {n}: {reason}" and exit 2. Runs with the Mac's python3, standard library only:
    python3 tests/acceptance/demo-host/rehearsal.py tests/acceptance/results/P-34-rehearsal-{n}.txt

With --deep-dives (SB-T-10, P-40 spec Section 6.6 item 2) it reads the deep-dive rehearsal file
tests/acceptance/results/P-40-deep-dives-{n}.txt, one item per line in this order: "date {YYYY-MM-DD}"; "SB-D01 {m:ss}"
to "SB-D07 {m:ss}"; "end {m:ss}" (the end of SB-D07); "escalation-1 {HH:MM:SS}" and "escalation-2 {HH:MM:SS}" (SB-D02's
two "Incident escalated" rows on the audit trail); "approval-2-only-dbops-lead yes|no"; "SB-D01-values yes|no" to
"SB-D07-values yes|no". It writes {file without .txt}.json with the scenes against their budgets (recorded, not judged),
the escalation gap and the criteria d02_within_budget, escalations_120, approval_2_lead_only and values_yes:
    python3 tests/acceptance/demo-host/rehearsal.py --deep-dives tests/acceptance/results/P-40-deep-dives-{n}.txt
"""

import json
import re
import sys
from datetime import date
from pathlib import Path

SCENES = [f"SB-S{n:02d}" for n in range(11)]
# 30-jazz-storyboard Section 7.1: SB-S00 to SB-S10.
BUDGETS = {
    "SB-S00": 60,
    "SB-S01": 120,
    "SB-S02": 90,
    "SB-S03": 45,
    "SB-S04": 60,
    "SB-S05": 105,
    "SB-S06": 105,
    "SB-S07": 135,
    "SB-S08": 30,
    "SB-S09": 60,
    "SB-S10": 30,
}
ASSUMPTIONS = ["DC-ASM-01", "DC-ASM-03", "DC-ASM-04", "SB-ASM-01"]
ITEMS = ["date", *SCENES, "end", *ASSUMPTIONS]
TIME = re.compile(r"^(\d+):([0-5]\d)$")
TOLERANCE_S = 30
LENGTH_S = 900
CRITERIA = ("scenes_within_30", "length_900", "assumptions_yes")

# The deep dives (30-jazz-storyboard SB-D01 to SB-D07, their budgets; SB-T-10).
DEEP_SCENES = [f"SB-D{n:02d}" for n in range(1, 8)]
DEEP_BUDGETS = dict(zip(DEEP_SCENES, (180, 1080, 240, 120, 120, 120, 720), strict=True))
DEEP_CLOCKS = ["escalation-1", "escalation-2"]
DEEP_ANSWERS = ["approval-2-only-dbops-lead", *[f"{scene}-values" for scene in DEEP_SCENES]]
DEEP_ITEMS = ["date", *DEEP_SCENES, "end", *DEEP_CLOCKS, *DEEP_ANSWERS]
CLOCK = re.compile(r"^([01]\d|2[0-3]):([0-5]\d):([0-5]\d)$")
ESCALATION_GAP_S = 120
ESCALATION_TOLERANCE_S = 5
DEEP_CRITERIA = ("d02_within_budget", "escalations_120", "approval_2_lead_only", "values_yes")


class Unreadable(Exception):
    """A line the file cannot have: exit 2."""

    def __init__(self, line, reason):
        super().__init__(f"Line {line}: {reason}")


def seconds(line, value):
    match = TIME.match(value)
    if not match:
        raise Unreadable(line, f"unreadable time {value!r} (m:ss)")
    return int(match.group(1)) * 60 + int(match.group(2))


def clock_seconds(line, value):
    match = CLOCK.match(value)
    if not match:
        raise Unreadable(line, f"unreadable time {value!r} (HH:MM:SS)")
    return int(match.group(1)) * 3600 + int(match.group(2)) * 60 + int(match.group(3))


def read_items(path, items=ITEMS, answers=ASSUMPTIONS, clocks=()):
    """{item: value} in the items' order; times in seconds."""
    values, previous = {}, None
    lines = path.read_text(encoding="utf-8").splitlines()
    for number, line in enumerate(lines, 1):
        if not line.strip() or line.startswith("#"):
            continue
        key, _, value = line.strip().partition(" ")
        value = value.strip()
        if key in values:
            raise Unreadable(number, f"{key} repeated")
        expected = items[len(values)] if len(values) < len(items) else None
        if key != expected:
            raise Unreadable(number, f"expected {expected}, found {key}" if expected else f"unexpected {key}")
        if key == "date":
            try:
                if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", value):
                    raise ValueError(value)
                date.fromisoformat(value)
            except ValueError:
                raise Unreadable(number, f"unreadable date {value!r} (YYYY-MM-DD)") from None
            values[key] = value
        elif key in answers:
            if value not in ("yes", "no"):
                raise Unreadable(number, f"{key} must be yes or no")
            values[key] = value
        elif key in clocks:
            values[key] = clock_seconds(number, value)
        else:
            at = seconds(number, value)
            if previous is not None and at < values[previous]:
                raise Unreadable(number, f"{key} {value} is earlier than {previous}")
            values[key], previous = at, key
    if len(values) < len(items):
        raise Unreadable(len(lines) + 1, f"{items[len(values)]} missing")
    return values


def verdict(values):
    scenes = []
    for index, scene in enumerate(SCENES):
        following = SCENES[index + 1] if index + 1 < len(SCENES) else "end"
        duration = values[following] - values[scene]
        scenes.append(
            {
                "id": scene,
                "start_s": values[scene],
                "duration_s": duration,
                "budget_s": BUDGETS[scene],
                "within": abs(duration - BUDGETS[scene]) <= TOLERANCE_S,
            }
        )
    length = values["end"] - values["SB-S00"]
    assumptions = {name: values[name] for name in ASSUMPTIONS}
    criteria = {
        "scenes_within_30": all(scene["within"] for scene in scenes),
        "length_900": length <= LENGTH_S,
        "assumptions_yes": all(answer == "yes" for answer in assumptions.values()),
    }
    return {
        "date": values["date"],
        "scenes": scenes,
        "length_s": length,
        "assumptions": assumptions,
        "criteria": criteria,
        "passed": all(criteria.values()),
    }


def deep_dives_verdict(values):
    scenes = []
    for index, scene in enumerate(DEEP_SCENES):
        following = DEEP_SCENES[index + 1] if index + 1 < len(DEEP_SCENES) else "end"
        scenes.append(
            {
                "id": scene,
                "start_s": values[scene],
                "duration_s": values[following] - values[scene],
                "budget_s": DEEP_BUDGETS[scene],
            }
        )
    gap = values["escalation-2"] - values["escalation-1"]
    criteria = {
        "d02_within_budget": scenes[1]["duration_s"] <= DEEP_BUDGETS["SB-D02"],
        "escalations_120": abs(gap - ESCALATION_GAP_S) <= ESCALATION_TOLERANCE_S,
        "approval_2_lead_only": values["approval-2-only-dbops-lead"] == "yes",
        "values_yes": all(values[f"{scene}-values"] == "yes" for scene in DEEP_SCENES),
    }
    return {
        "date": values["date"],
        "scenes": scenes,
        "escalation_gap_s": gap,
        "criteria": criteria,
        "passed": all(criteria.values()),
    }


def deep_dives(path):
    report = deep_dives_verdict(read_items(path, DEEP_ITEMS, DEEP_ANSWERS, DEEP_CLOCKS))
    target = path.with_suffix(".json")
    target.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    for scene in report["scenes"]:
        print(f"{scene['id']} {scene['duration_s']} s, budget {scene['budget_s']} s")
    print(f"escalation gap {report['escalation_gap_s']} s")
    for name in DEEP_CRITERIA:
        print(f"{'PASS' if report['criteria'][name] else 'FAIL'} {name}")
    print(f"result {target}")
    return 0 if report["passed"] else 1


def main(arguments):
    deep = arguments[:1] == ["--deep-dives"]
    if deep:
        arguments = arguments[1:]
    if len(arguments) != 1 or not arguments[0].endswith(".txt") or not Path(arguments[0]).is_file():
        print(
            "Usage: python3 tests/acceptance/demo-host/rehearsal.py [--deep-dives]"
            " tests/acceptance/results/{P-40-rehearsal-{n}|P-40-deep-dives-{n}}.txt"
        )
        return 2
    path = Path(arguments[0])
    try:
        if deep:
            return deep_dives(path)
        report = verdict(read_items(path))
    except Unreadable as unreadable:
        print(unreadable)
        return 2
    target = path.with_suffix(".json")
    target.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    for scene in report["scenes"]:
        print(f"{scene['id']} {scene['duration_s']} s, budget {scene['budget_s']} s")
    print(f"length {report['length_s']} s")
    for name in CRITERIA:
        print(f"{'PASS' if report['criteria'][name] else 'FAIL'} {name}")
    print(f"result {target}")
    return 0 if report["passed"] else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
