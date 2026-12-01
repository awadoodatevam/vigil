"""The storm driver (P-27 spec Section 6.2; SB-T-02 with amendments BP-A-11 and BP-A-32, SL-A3-04): runs the primary
demo headless on a local installation, or through the public names of the demo installation, and checks its result.

Usage: storm.py --mode immediate|script [--deliveries fakes|checklist] [--acts driver|pages] [--via local|control]
                [--measured FILE]

It resets as AR-B-03 does, injects the storm, acknowledges as noc-l1 and approves as dbops-engineer through links it
builds from the identifiers it reads (with --acts pages, mode immediate only, it waits for the acknowledgement and the
decision made on the pages instead, P-30 spec Section 6.10 item 1), waits until the storm incident is resolved, then
checks the SB-R-06 result and the values of SB-S01 to SB-S09 that need no screen (storm_checks.py). It changes things
only through vigil-api and demo-faults; it reads Zabbix and Alertmanager for the lab clear and, with deliveries fakes,
the dev fakes and Mailpit. It writes /results/storm-{mode}-{UTC time}.json and exits 0 when every check passed, 1
otherwise, 2 for wrong arguments. Standard library only (BP-R-04); no secret value is printed or written.

With --via control (P-32 spec Section 6.7, the demo installation; needs --deliveries checklist) it resets and starts
the storm with the control panel's buttons at VIGIL_CONTROL_URL as the operator, and reaches nothing of the lab; --acts
pages is then allowed in mode script too (the SL-CP-1 run). --measured FILE compares SB-S03's and SB-S06's values with
the first standard run of a storm timing result file instead of DD-F-10's development values. VIGIL_JIRA_URL is the
Jira site (the Jira fake by default).

With --ai-cut (P-40 spec Section 6.4, SB-T-09's storm part; needs --via control) the run is: step 1 Reset; the control
panel's "Cut cloud AI: SL-F-4"; the SL-T-1 order Claude and OpenAI only (AR-I-61 as admin); steps 2, 4 and 5; the
checks of SB-T-09's storm part; and, in every case, "Clear all faults". It writes /results/storm-ai-cut-{UTC start}.json
and the checklist storm-ai-cut-checklist-{UTC start}.md.
"""

import json
import os
import sys
import time
from datetime import UTC, datetime
from pathlib import Path
from urllib.parse import urlsplit

sys.path.insert(0, str(Path(__file__).resolve().parent))

import storm_api as api  # noqa: E402
import storm_checks as checks  # noqa: E402

USAGE = (
    "Usage: storm.py --mode immediate|script [--deliveries fakes|checklist] [--acts driver|pages]"
    " [--via local|control] [--measured FILE]"
)
STEP_NAMES = {
    1: "Reset",
    2: "Starting state",
    3: "Script start",
    4: "Storm",
    5: "Incidents",
    6: "Acknowledge",
    7: "Approve",
    8: "Recovery",
    9: "Checks",
}
EVERY = 2
SOURCES_LIMIT = 90
INCIDENTS_LIMIT = 360
NOTIFY_LIMIT = 420
SCRIPT_ACK_AT = 390
SCRIPT_ACK_LATEST = 405
APPROVAL_LIMIT = 180
SCRIPT_APPROVE_AT = 480
SCRIPT_APPROVE_LATEST = 510
PAGES_LIMIT = 300
RESOLVE_LIMIT = 480
TICKET_LIMIT = 120
INJECT_TIMEOUT = 180
CONTROL_RESET_LIMIT = 120
CONTROL_STORM_LIMIT = 135
CONTROL_EVERY = 1
CUT_LIMIT = 60
CLEAR_LIMIT = 300
AI_UNAVAILABLE_LIMIT = checks.AI_CUT_LIMIT_S
AI_CUT_ORDER = {"provider_keys": list(checks.AI_CUT_PROVIDERS)}
AI_CUT_REFUSED = "--ai-cut needs --via control."
USERS = ("presenter", "noc-l1", "dbops-engineer")


class WaitLimit(Exception):
    """A wait that reached its limit: the entry 'step {k} {name} finished within {limit}'."""

    def __init__(self, limit):
        super().__init__(limit)
        self.limit = limit


class ScriptAbort(Exception):
    """The script cannot be followed (steps 6 and 7)."""


def stamp(epoch):
    return datetime.fromtimestamp(epoch, UTC).strftime("%Y%m%dT%H%M%SZ")


def iso(epoch):
    return datetime.fromtimestamp(epoch, UTC).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"


class Arguments(tuple):
    """parse_arguments' (mode, deliveries, acts, via, measured), with ai_cut beside them."""

    ai_cut = False


def parse_arguments(arguments):
    """(mode, deliveries, acts, via, measured) or None; --acts pages with mode script needs --via control, and --via
    control needs --deliveries checklist. --ai-cut (the tuple's ai_cut) needs --via control: AI_CUT_REFUSED
    otherwise."""
    found = {"--mode": None, "--deliveries": "fakes", "--acts": "driver", "--via": "local", "--measured": None}
    values = {
        "--mode": ("immediate", "script"),
        "--deliveries": ("fakes", "checklist"),
        "--acts": ("driver", "pages"),
        "--via": ("local", "control"),
        "--measured": None,
    }
    index = 0
    seen = set()
    ai_cut = False
    while index < len(arguments):
        flag = arguments[index]
        if flag == "--ai-cut" and not ai_cut:
            ai_cut = True
            index += 1
            continue
        if flag not in values or flag in seen or index + 1 >= len(arguments):
            return None
        seen.add(flag)
        value = arguments[index + 1]
        if (values[flag] is not None and value not in values[flag]) or not value:
            return None
        found[flag] = value
        index += 2
    mode, deliveries, acts, via = found["--mode"], found["--deliveries"], found["--acts"], found["--via"]
    if not mode or (acts == "pages" and mode == "script" and via != "control"):
        return None
    if via == "control" and deliveries != "checklist":
        return None
    if ai_cut and via != "control":
        return AI_CUT_REFUSED
    parsed = Arguments((mode, deliveries, acts, via, found["--measured"]))
    parsed.ai_cut = ai_cut
    return parsed


class Config:
    """Where the driver reaches and what it reads (P-27 spec Sections 6.1 and 6.2); tests replace the addresses."""

    def __init__(
        self, mode, deliveries, environ=None, root=Path("/"), acts="driver", via="local", measured=None, ai_cut=False
    ):
        environ = os.environ if environ is None else environ
        self.mode = mode
        self.ai_cut = ai_cut
        self.deliveries = deliveries
        self.acts = acts
        self.via = via
        self.measured = measured
        self.profile = environ.get("VIGIL_LAB_PROFILE", "test")
        self.base_url = environ.get("VIGIL_BASE_URL", "http://demo.vigil.test:8080").rstrip("/")
        self.control_url = environ.get("VIGIL_CONTROL_URL", "http://control.vigil.test:8090").rstrip("/")
        self.jira_url = environ.get("VIGIL_JIRA_URL", "http://jira.fakes:8000").rstrip("/")
        self.faults_url = "http://172.31.0.1:8091"
        self.zabbix_url = "http://lab-zabbix-web:8080/api_jsonrpc.php"
        self.alertmanager_url = "http://lab-alertmanager:9093"
        self.teams_url = "http://teams.fakes:8000"
        self.mailpit_url = "http://mailpit:8025"
        self.vigil_app = root / "run" / "secrets" / "vigil-app"
        self.demo_control = root / "run" / "secrets" / "demo-control"
        self.e2e = root / "run" / "secrets" / "e2e"
        self.bundle = root / "run" / "state" / "bundle.zip"
        self.data = root / "demo-data"
        self.results = root / "results"


class Driver:
    def __init__(self, config, clock=time.time, sleep=time.sleep, out=None):
        self.config = config
        self.clock = clock
        self.sleep = sleep
        self.out = out or (lambda line: print(line, flush=True))
        self.data = checks.Data(config.base_url, config.mode, config.deliveries, config.profile, config.acts)
        self.step = 0
        self.step_label = None
        self.entries = []
        self.finished = False
        self.started = clock()
        self.reset = {"branch_a_seconds": None, "quiet_seconds": None, "branch_b_seconds": None, "total_seconds": None}
        self.tenant_id = None
        self.sessions = {}
        self.teams_seen = 0
        self.mail_seen = set()
        self.ack_done_at = None
        self.decided_at = None
        self.checklist = None
        self.control = None

    # Helpers

    def say(self, line):
        self.out(line)

    def entry(self, name, detail):
        self.entries.append({"id": "SB-T-02", "name": name, "passed": False, "detail": detail})
        self.say(f"FAIL SB-T-02 {name}: {detail}")

    def until(self, condition, limit_at, limit_text, every=EVERY):
        """Calls condition every 2 s (or every) until it answers a true value (connection errors retried) or limit_at
        passes."""
        while True:
            try:
                value = condition()
            except api.Unreachable:
                value = None
            if value:
                return value
            now = self.clock()
            if now >= limit_at:
                raise WaitLimit(limit_text)
            self.sleep(max(0.0, min(every, limit_at - now)))

    def sleep_until(self, moment):
        now = self.clock()
        if moment > now:
            self.sleep(moment - now)

    def view(self, path):
        """A read as presenter: the body of a 200 answer, or None (a wait retries)."""
        status, body = self.sessions["presenter"].get(path)
        return body if status == 200 else None

    def read(self, path, user="presenter"):
        """A read outside a wait: the body of a 200 answer, otherwise the run fails."""
        status, body = self.sessions[user].get(path)
        if status != 200:
            raise api.Failed(f"GET {path} answered {api.answer_text(status, body)}")
        return body

    def secret(self, folder, name):
        return api.read_secret(folder / name)

    # Deliveries

    def teams_calls(self):
        status, calls = api.call_json("GET", f"{self.config.teams_url}/_fakes/calls")
        if status != 200 or not isinstance(calls, list):
            raise api.Unreachable(f"Teams fake calls answered HTTP {status}")
        return calls

    def mail_ids(self):
        status, body = api.call_json("GET", f"{self.config.mailpit_url}/api/v1/messages?limit=1000")
        if status != 200 or not isinstance(body, dict):
            raise api.Unreachable(f"Mailpit messages answered HTTP {status}")
        return [m.get("ID") for m in body.get("messages") or []]

    def new_mail(self):
        messages = []
        for message_id in self.mail_ids():
            if message_id in self.mail_seen:
                continue
            status, body = api.call_json("GET", f"{self.config.mailpit_url}/api/v1/message/{message_id}")
            if status != 200 or not isinstance(body, dict):
                raise api.Unreachable(f"Mailpit message answered HTTP {status}")
            messages.append(body)
        return messages

    def new_teams_messages(self):
        return [m for m in (checks.teams_message(c) for c in self.teams_calls()[self.teams_seen :]) if m is not None]

    def teams_link(self, path, label, suffix):
        """The first new Teams message on the path whose link of the label ends with suffix, or None."""
        found = [m for m in checks.holding(self.new_teams_messages(), label, suffix) if m.recipient == path]
        return found[0] if found else None

    # The steps

    def step1_reset(self):
        cfg = self.config
        if cfg.via == "control":
            self.reset_through_control()
            return
        installation = api.Installation(cfg.base_url, self.secret(cfg.vigil_app, "installation-token"))
        lab = api.Lab(
            cfg.faults_url,
            cfg.zabbix_url,
            cfg.alertmanager_url,
            self.secret(cfg.demo_control, "faults-token"),
            self.secret(cfg.vigil_app, "zabbix-api"),
            self.secret(cfg.vigil_app, "alertmanager-password"),
        )
        reset = api.Reset(
            installation, lab, cfg.bundle.read_bytes(), urlsplit(cfg.base_url).hostname, self.clock, self.sleep
        )
        try:
            self.tenant_id = reset.run()
        finally:
            self.reset = reset.result
        self.say(f"step 1 Reset: tenant {self.tenant_id}, {json.dumps(self.reset)}")

    def reset_through_control(self):
        """Step 1 with --via control: "Reset" on the control panel, then its state every 1 s until the reset's result
        is later than the press (P-32 spec Section 6.7 item 1, BP-A-32)."""
        cfg = self.config
        self.control = api.Control(cfg.control_url, self.secret(cfg.demo_control, "control-password"))
        self.control.login()
        pressed = self.clock()
        status, body = self.control.press("reset")
        if status != 202:
            reason = body.get("reason") if isinstance(body, dict) else None
            raise api.Failed(f"Reset was refused: {reason}" if reason else f"Reset answered HTTP {status}.")

        def finished():
            last = (self.control.state() or {}).get("last_result")
            if isinstance(last, dict) and last.get("operation") == "Reset" and last.get("finished_at"):
                return last if checks.epoch(last["finished_at"]) > pressed else None
            return None

        last = self.until(finished, pressed + CONTROL_RESET_LIMIT, f"{CONTROL_RESET_LIMIT} s", CONTROL_EVERY)

        def number(key):
            return float(last[key]) if last.get(key) is not None else None

        self.reset = {
            "branch_a_seconds": number("branch_a_seconds"),
            "quiet_seconds": number("quiet_seconds"),
            "branch_b_seconds": number("branch_b_seconds"),
            "total_seconds": number("seconds"),
        }
        if last.get("outcome") != "completed":
            raise api.Failed(f"The control panel's reset failed: {last.get('error')}")
        self.say(f"step 1 Reset: through the control panel, {json.dumps(self.reset)}")

    def refused(self, status, body, name):
        reason = body.get("reason") if isinstance(body, dict) else None
        return f"{name} was refused: {reason}" if reason else f"{name} answered HTTP {status}."

    def active_faults(self):
        """The control panel's active faults, or None when its state does not answer."""
        state = self.control.state()
        if state is None:
            return None
        return {a.get("fault") for a in state.get("active") or [] if isinstance(a, dict)}

    def cut_cloud_ai(self):
        """--ai-cut: "Cut cloud AI: SL-F-4" as the operator, then the state every 1 s until SL-F-4 is active (60 s)."""
        pressed = self.clock()
        status, body = self.control.press("cut-cloud-ai")
        if status != 202:
            raise api.Failed(self.refused(status, body, "Cut cloud AI"))
        self.until(lambda: "SL-F-4" in (self.active_faults() or set()), pressed + CUT_LIMIT, f"{CUT_LIMIT} s",
                   CONTROL_EVERY)  # fmt: skip
        self.say("Cut cloud AI: SL-F-4 active")

    def set_order(self):
        """--ai-cut: AR-I-61 as admin, the SL-T-1 order Claude and OpenAI only; 200 expected."""
        cfg = self.config
        admin = api.Session(cfg.base_url, "admin", self.secret(cfg.e2e, "seed-password-admin"))
        admin.login()
        status, body = admin.put("/api/v1/ai/task-assignments/SL-T-1", AI_CUT_ORDER)
        if status != 200:
            raise api.Failed(f"AR-I-61 answered {api.answer_text(status, body)}")
        self.say("SL-T-1 order: " + ", ".join(AI_CUT_ORDER["provider_keys"]))

    def ai_cut_storm(self):
        """--ai-cut step 4: AR-I-63 before the storm, then the storm button."""
        self.data.usage_before = self.read("/api/v1/ai/usage/summary")
        self.step4_storm()

    def ai_unavailable_wait(self):
        """--ai-cut: AR-I-25 and AR-I-63 every 2 s until the investigation is unavailable (no_provider_reachable) and
        claude and openai each count one more unreachable request than before the storm, at most 120 s after step 5
        found the incident; the check SB-T-09 AI unavailable judges what was read."""
        d = self.data

        def unavailable():
            d.usage_after = self.view("/api/v1/ai/usage/summary") or d.usage_after
            investigation = self.view(f"/api/v1/incidents/{d.storm_id}/investigation")
            return checks.ai_unavailable(investigation) and not checks.more_unreachable(d.usage_before, d.usage_after)

        try:
            self.until(unavailable, self.clock() + AI_UNAVAILABLE_LIMIT, f"{AI_UNAVAILABLE_LIMIT} s")
            self.say("AI unavailable: no_provider_reachable")
        except WaitLimit:
            self.say(f"AI unavailable: not seen within {AI_UNAVAILABLE_LIMIT} s")

    def clear_faults(self):
        """--ai-cut, in every case: "Clear all faults", then the state every 1 s until no fault is active (300 s); a
        refused press (no active fault, a reset running) still waits."""
        cfg = self.config
        if self.control is None:
            self.control = api.Control(cfg.control_url, self.secret(cfg.demo_control, "control-password"))
            self.control.login()
        pressed = self.clock()
        status, body = self.control.press("clear")
        if status != 202:
            self.say(self.refused(status, body, "Clear all faults"))
        self.until(lambda: self.active_faults() == set(), pressed + CLEAR_LIMIT, f"{CLEAR_LIMIT} s", CONTROL_EVERY)
        self.say("Clear all faults: no fault active")

    def storm_through_control(self):
        """Step 4 with --via control: the storm button (T0 = the press), then the state every 1 s until SL-F-1 and
        SL-F-3 are active (P-32 spec Section 6.7 item 1)."""
        self.data.t0 = self.clock()
        status, body = self.control.press("storm")
        if status != 202:
            reason = body.get("reason") if isinstance(body, dict) else None
            raise api.Failed(f"Storm was refused: {reason}" if reason else f"Storm answered HTTP {status}.")

        def active():
            faults = {a.get("fault") for a in (self.control.state() or {}).get("active") or [] if isinstance(a, dict)}
            return {"SL-F-1", "SL-F-3"} <= faults

        self.until(active, self.data.t0 + CONTROL_STORM_LIMIT, f"T0 + {CONTROL_STORM_LIMIT} s", CONTROL_EVERY)
        self.say(f"step 4 Storm: the storm button pressed, SL-F-1 and SL-F-3 active (T0 {iso(self.data.t0)})")

    def step2_starting_state(self):
        cfg = self.config
        for user in USERS:
            session = api.Session(cfg.base_url, user, self.secret(cfg.e2e, f"seed-password-{user}"))
            session.login()
            self.sessions[user] = session
        limit = self.clock() + SOURCES_LIMIT

        def healthy():
            strip = self.view("/api/v1/alerts/strip")
            sources = (strip or {}).get("sources") or {}
            return strip if sources and sources.get("healthy") == sources.get("total") else None

        self.data.start_strip = self.until(healthy, limit, f"{SOURCES_LIMIT} s")
        self.data.start_incidents = self.read("/api/v1/incidents?limit=50")
        self.data.start_dashboard = self.read("/api/v1/dashboard")
        if cfg.deliveries == "fakes":
            self.teams_seen = len(self.teams_calls())
            self.mail_seen = set(self.mail_ids())
        self.say("step 2 Starting state: three users logged in, sources healthy")

    def step3_script_start(self):
        if self.config.mode == "script":
            self.say("step 3 Script start: the storm is injected at once (T0 is the script's 01:00)")
        else:
            self.say("step 3 Script start: mode immediate follows no script clock")

    def step4_storm(self):
        if self.config.via == "control":
            self.storm_through_control()
            return
        lab = api.Lab(self.config.faults_url, "", "", self.secret(self.config.demo_control, "faults-token"), "", "")
        self.data.t0 = self.clock()
        for fault in ("SL-F-1", "SL-F-3"):
            status, body = lab.faults(f"/faults/{fault}/inject", {}, INJECT_TIMEOUT)
            if status != 200:
                raise api.Failed(f"demo-faults inject {fault} answered {api.answer_text(status, body)}")
        self.say(f"step 4 Storm: SL-F-1 and SL-F-3 injected (T0 {iso(self.data.t0)})")

    def step5_incidents(self):
        def both():
            page = self.view("/api/v1/incidents?limit=50")
            items = (page or {}).get("items") or []
            storm = [i for i in items if (i.get("title") or "").startswith(checks.STORM_PREFIX)]
            report = [i for i in items if (i.get("title") or "").startswith(checks.REPORT_PREFIX)]
            return (storm[0], report[0]) if storm and report else None

        storm, report = self.until(both, self.data.t0 + INCIDENTS_LIMIT, f"T0 + {INCIDENTS_LIMIT} s")
        self.data.storm_id, self.data.report_id = storm["incident_id"], report["incident_id"]
        self.say(
            f"step 5 Incidents: storm {checks.number_text(storm['number'])}, "
            f"report {checks.number_text(report['number'])}"
        )

    def step6_acknowledge(self):
        d, script = self.data, self.config.mode == "script"
        storm = d.storm_id

        def notified():
            run = (self.view(f"/api/v1/incidents/{storm}/run") or {}).get("run") or {}
            done = any(
                s.get("step_id") == "s-notify" and s.get("state") == "completed"
                for s in run.get("step_executions") or []
            )
            if not done:
                return None
            if self.config.deliveries == "fakes":
                return self.teams_link("/teams-team-noc-l1", "Acknowledge: ", f"/m/acknowledge/{storm}")
            return True

        limit = d.t0 + (SCRIPT_ACK_LATEST if script else NOTIFY_LIMIT)
        try:
            self.until(notified, limit, f"T0 + {NOTIFY_LIMIT} s")
        except WaitLimit:
            if script:
                raise ScriptAbort("the script can be followed: Acknowledge link by 07:45") from None
            raise
        if script and self.clock() > d.t0 + SCRIPT_ACK_LATEST:
            raise ScriptAbort("the script can be followed: Acknowledge link by 07:45")
        link = f"{self.config.base_url}/m/acknowledge/{storm}"
        if self.config.acts == "pages":
            self.acknowledged_on_page(link)
            return
        if script:
            self.sleep_until(d.t0 + SCRIPT_ACK_AT)
        noc = self.sessions["noc-l1"]
        d.ack_before = self.read(f"/api/v1/incidents/{storm}/acknowledgement", "noc-l1")
        d.ack_status, d.ack_answer = noc.post(f"/api/v1/incidents/{storm}/acknowledgements", None)
        if d.ack_status != 201:
            message = f"AR-I-33 answered {api.answer_text(d.ack_status, d.ack_answer)}"
            d.ack_answer = None
            raise api.Failed(message)
        self.ack_done_at = self.clock()
        d.ack_after = self.read(f"/api/v1/incidents/{storm}/acknowledgement", "noc-l1")
        self.say(f"step 6 Acknowledge: {link} at {d.ack_answer.get('at')}")

    def read_as(self, user, path):
        """A read as user inside a wait: the body of a 200 answer, or None (the wait retries)."""
        status, body = self.sessions[user].get(path)
        return body if status == 200 else None

    def acknowledged_on_page(self, link):
        """Step 6 with --acts pages: AR-I-32 as noc-l1 every 2 s until the acknowledgement made on the page; in mode
        script the limit counts from the script's time (P-32 spec Section 6.7 item 3)."""
        d = self.data
        self.say(f"step 6 Acknowledge: waiting for the page at {link}")
        start = self.clock()
        if self.config.mode == "script":
            self.say("acknowledge at 07:30 (T0 + 390 s)")
            start = max(start, d.t0 + SCRIPT_ACK_AT)
        path = f"/api/v1/incidents/{d.storm_id}/acknowledgement"

        def acknowledged():
            page = self.read_as("noc-l1", path)
            return page if page and page.get("acknowledged") is not None else None

        d.ack_after = self.until(acknowledged, start + PAGES_LIMIT, f"{PAGES_LIMIT} s")
        d.ack_answer = d.ack_after["acknowledged"]
        self.ack_done_at = self.clock()
        self.say(f"step 6 Acknowledge: {link} at {d.ack_answer.get('at')}")

    def approved_on_page(self):
        """Step 7 with --acts pages: the run's first request in any state, then AR-I-34 until it is approved; in mode
        script the request's link by 09:30 and the limit from the script's time (P-32 spec Section 6.7 item 3)."""
        d, script = self.data, self.config.mode == "script"
        storm = d.storm_id

        def first():
            response = self.view(f"/api/v1/incidents/{storm}/response") or {}
            requests = sorted(response.get("approvals") or [], key=lambda a: a.get("sequence_in_run") or 0)
            if not requests:
                return None
            request_id = requests[0]["approval_request_id"]
            if self.config.deliveries == "fakes" and not self.teams_link(
                "/teams-user-dbops-engineer", "Approve or reject: ", f"/m/approve/{request_id}"
            ):
                return None
            return request_id

        if script:
            try:
                d.request_id = self.until(first, d.t0 + SCRIPT_APPROVE_LATEST, f"T0 + {SCRIPT_APPROVE_LATEST} s")
            except WaitLimit:
                raise ScriptAbort("the script can be followed: Approval link by 09:30") from None
        else:
            d.request_id = self.until(first, self.ack_done_at + APPROVAL_LIMIT, f"{APPROVAL_LIMIT} s")
        d.approval_read_at = self.clock()
        link = f"{self.config.base_url}/m/approve/{d.request_id}"
        self.say(f"step 7 Approve: waiting for the page at {link}")
        start = d.approval_read_at
        if script:
            self.say("approve at 09:00 (T0 + 480 s)")
            start = max(start, d.t0 + SCRIPT_APPROVE_AT)
        path = f"/api/v1/approval-requests/{d.request_id}"

        def approved():
            page = self.read_as("dbops-engineer", path)
            return page if page and page.get("state") == "approved" else None

        d.approval_page = self.until(approved, start + PAGES_LIMIT, f"{PAGES_LIMIT} s")
        decided = d.approval_page.get("decided") or {}
        d.decision = {"state": d.approval_page.get("state"), "user": decided.get("user"), "at": decided.get("at")}
        self.decided_at = self.clock()
        self.say(f"step 7 Approve: {link} approved at {d.decision.get('at')}")

    def step7_approve(self):
        d, script = self.data, self.config.mode == "script"
        storm = d.storm_id
        if self.config.acts == "pages":
            self.approved_on_page()
            return

        def pending():
            response = self.view(f"/api/v1/incidents/{storm}/response") or {}
            requests = [a for a in response.get("approvals") or [] if a.get("state") == "pending"]
            if not requests:
                return None
            request_id = requests[0]["approval_request_id"]
            if self.config.deliveries == "fakes" and not self.teams_link(
                "/teams-user-dbops-engineer", "Approve or reject: ", f"/m/approve/{request_id}"
            ):
                return None
            return request_id

        if script:
            limit, text = d.t0 + SCRIPT_APPROVE_LATEST, f"T0 + {SCRIPT_APPROVE_LATEST} s"
        else:
            limit, text = self.ack_done_at + APPROVAL_LIMIT, f"{APPROVAL_LIMIT} s"
        try:
            d.request_id = self.until(pending, limit, text)
        except WaitLimit:
            if script:
                raise ScriptAbort("the script can be followed: Approval link by 09:30") from None
            raise
        link = f"{self.config.base_url}/m/approve/{d.request_id}"
        if script:
            self.sleep_until(d.t0 + SCRIPT_APPROVE_AT)
        engineer = self.sessions["dbops-engineer"]
        d.approval_read_at = self.clock()
        d.approval_page = self.read(f"/api/v1/approval-requests/{d.request_id}", "dbops-engineer")
        d.decision_status, answer = engineer.post(
            f"/api/v1/approval-requests/{d.request_id}/decisions",
            {"decision": "approve", "snapshot_hash_shown": d.approval_page.get("snapshot_hash")},
        )
        if d.decision_status != 201:
            raise api.Failed(f"AR-I-35 answered {api.answer_text(d.decision_status, answer)}")
        d.decision = answer
        self.decided_at = self.clock()
        self.say(f"step 7 Approve: {link} approved at {answer.get('at')}")

    def step8_recovery(self):
        d = self.data
        storm = d.storm_id

        def resolved():
            header = self.view(f"/api/v1/incidents/{storm}")
            return header if header and header.get("state") == "resolved" else None

        header = self.until(resolved, self.decided_at + RESOLVE_LIMIT, f"{RESOLVE_LIMIT} s")
        ticket = header.get("ticket") or {}
        jira = json.loads(self.secret(self.config.vigil_app, "jira"))
        state = {"status": None}

        def done():
            if ticket.get("url") and ticket.get("key"):
                state["status"] = api.jira_status(ticket["url"], ticket["key"], jira["email"], jira["api_token"])
            run = (self.view(f"/api/v1/incidents/{storm}/run") or {}).get("run") or {}
            return state["status"] == "Done" and run.get("state") == "finished"

        try:
            self.until(done, self.clock() + TICKET_LIMIT, f"{TICKET_LIMIT} s")
        finally:
            d.ticket_done = state["status"] == "Done"
            d.ticket_detail = f"expected Done within step 8's limit, found {state['status']!r} ({ticket.get('key')})"
        self.say(f"step 8 Recovery: resolved at {header.get('resolved_at')}, ticket {ticket.get('key')} Done")

    # Step 9: the end reads, the checks, the result

    def end_reads(self):
        d, problems = self.data, []

        def get(path):
            try:
                return self.read(path)
            except (api.Failed, api.Unreachable) as error:
                problems.append(str(error))
                return None

        if "presenter" not in self.sessions:
            return problems
        d.incidents = get("/api/v1/incidents?limit=50")
        d.dashboard = get("/api/v1/dashboard")
        for incident_id, section, parts in (
            (
                d.storm_id,
                d.storm,
                [
                    "",
                    "alerts",
                    "evidence",
                    "investigation",
                    "response",
                    "recovery",
                    "run",
                    "timeline",
                    "notified-teams",
                ],
            ),
            (d.report_id, d.report, ["", "alerts", "run", "notified-teams"]),
        ):
            if incident_id is None:
                continue
            for name in parts:
                key = {"": "header", "notified-teams": "notified"}.get(name, name)
                section[key] = get(f"/api/v1/incidents/{incident_id}" + (f"/{name}" if name else ""))
        if self.config.deliveries == "fakes":
            try:
                d.teams_calls = self.teams_calls()[self.teams_seen :]
                d.mail = self.new_mail()
                status, issues = api.call_json("GET", f"{self.config.jira_url}/_fakes/issues")
                if status != 200 or not isinstance(issues, list):
                    raise api.Unreachable(f"Jira fake issues answered HTTP {status}")
                d.jira_issues = issues
            except api.Unreachable as error:
                problems.append(str(error))
        try:
            d.past_rows = checks.past_incidents(self.config.data / "09-past-incidents.csv")
            if self.config.mode == "script" and self.config.profile == "demo":
                if self.config.measured:
                    d.dev_values = checks.measured_values(self.config.measured)
                else:
                    d.dev_values = checks.development_values(self.config.data / "10-lab-and-faults.yaml")
        except (OSError, ValueError) as error:
            problems.append(str(error))
        return problems

    def times(self):
        d = self.data
        keys = (
            "SB-TL-01",
            "SB-TL-02",
            "SB-TL-03",
            "SB-TL-04",
            "SB-TL-06",
            "SB-TL-07",
            "approved",
            "SB-TL-08",
            "SB-TL-10",
        )
        result = {key: None for key in keys}
        if d.t0 is None:
            return result

        def after(text):
            return round(checks.epoch(text) - d.t0, 3) if text else None

        alerts = checks.alerts_of(d.storm.get("alerts") or {})
        if alerts:
            result["SB-TL-01"] = round(max(checks.epoch(a["fired_at"]) for a in alerts) - d.t0, 3)
        result["SB-TL-02"] = after(((d.storm.get("timeline") or {}).get("stable_grouping") or {}).get("stable_at"))
        # SB-TL-03: the last diagnostic result collected (P-32, for AR-SP-03).
        collected = [
            e.get("collected_at")
            for e in (d.storm.get("evidence") or {}).get("entries") or []
            if e.get("kind") == "diagnostic_result" and e.get("collected_at")
        ]
        result["SB-TL-03"] = round(max(checks.epoch(at) for at in collected) - d.t0, 3) if collected else None
        if d.teams_calls is not None:
            messages = [m for m in (checks.teams_message(c) for c in d.teams_calls) if m is not None]
            first = checks.holding(messages, "Acknowledge: ", f"/m/acknowledge/{d.storm_id}")
            result["SB-TL-04"] = after(first[0].at) if first and d.storm_id else None
            approvals = checks.holding(messages, "Approve or reject: ", f"/m/approve/{d.request_id}")
            result["SB-TL-07"] = after(approvals[0].at) if approvals and d.request_id else None
        else:
            # Deliveries checklist (P-32, for AR-SP-03): the messages are sent when the step after them starts.
            steps = ((d.storm.get("run") or {}).get("run") or {}).get("step_executions") or []
            waits = [s.get("started_at") for s in steps if s.get("step_id") == "s-wait-ack" and s.get("started_at")]
            result["SB-TL-04"] = after(waits[0]) if waits else None
        result["SB-TL-06"] = after((d.ack_answer or {}).get("at"))
        # The decision's time (P-34, SB-T-04's action step: SB-TL-08 - approved); recorded, not checked.
        result["approved"] = after((d.decision or {}).get("at"))
        executions = (d.storm.get("response") or {}).get("executions") or []
        result["SB-TL-08"] = after(executions[0].get("finished_at")) if executions else None
        result["SB-TL-10"] = after((d.storm.get("header") or {}).get("resolved_at"))
        return result

    def write_checklist(self):
        if self.config.ai_cut:
            name = f"storm-ai-cut-checklist-{stamp(self.started)}.md"
            lines = checks.checklist_lines(self.data, escalations=False)
        else:
            name = f"storm-checklist-{stamp(self.clock())}.md"
            lines = checks.checklist_lines(self.data)
        (self.config.results / name).write_text("\n".join(lines) + "\n", encoding="utf-8")
        self.checklist = name
        self.say(f"checklist {name}")

    def incidents_record(self):
        d = self.data
        record = {}
        for which, incident_id, section in (("storm", d.storm_id, d.storm), ("report", d.report_id, d.report)):
            header = section.get("header") or {}
            record[which] = {
                "incident_id": incident_id,
                "number": header.get("number"),
                "ticket_key": (header.get("ticket") or {}).get("key"),
            }
        return record

    def run_steps(self, steps):
        """Runs (label, function) in order until one fails with its entry; True when every step finished."""
        try:
            for self.step_label, function in steps:
                function()
            return True
        except WaitLimit as limit:
            self.entry(f"{self.step_label} finished within {limit.limit}", "the wait ran out")
        except api.Failed as error:
            within = f" within {error.within_limit}" if error.within_limit else ""
            self.entry(f"{self.step_label} finished{within}", str(error))
        except (api.Unreachable, OSError, ValueError, KeyError) as error:
            self.entry(f"{self.step_label} finished", f"{type(error).__name__}: {error}")
        return False

    def say_checks(self, made):
        for check in made:
            self.say(
                f"{'PASS' if check['passed'] else 'FAIL'} {check['id']} {check['name']}"
                + ("" if check["passed"] else f": {check['detail']}")
            )

    def run_ai_cut(self):
        """The run with --ai-cut (P-40 spec Section 6.4 item 2, complete list, in order)."""
        self.finished = self.run_steps(
            [
                ("step 1 Reset", self.step1_reset),
                ("Cut cloud AI", self.cut_cloud_ai),
                ("SL-T-1 order", self.set_order),
                ("step 2 Starting state", self.step2_starting_state),
                ("step 4 Storm", self.ai_cut_storm),
                ("step 5 Incidents", self.step5_incidents),
                ("AI unavailable", self.ai_unavailable_wait),
            ]
        )
        problems = self.end_reads()
        if problems:
            self.entry("step 9 Checks finished", "; ".join(problems))
        made, not_run = checks.run_checks(self.data, checks.AI_CUT_CHECKS)
        self.say_checks(made)
        self.run_steps([("Clear all faults", self.clear_faults)])
        self.write_checklist()
        return self.write_result(made, not_run)

    def run(self):
        if self.config.ai_cut:
            return self.run_ai_cut()
        steps = [
            (1, self.step1_reset),
            (2, self.step2_starting_state),
            (3, self.step3_script_start),
            (4, self.step4_storm),
            (5, self.step5_incidents),
            (6, self.step6_acknowledge),
            (7, self.step7_approve),
            (8, self.step8_recovery),
        ]
        try:
            for number, function in steps:
                self.step = number
                function()
            self.finished = True
        except WaitLimit as limit:
            self.entry(f"step {self.step} {STEP_NAMES[self.step]} finished within {limit.limit}", "the wait ran out")
        except ScriptAbort as abort:
            self.entry(str(abort), "the run ended: the script cannot be followed")
        except api.Failed as error:
            if error.within_limit:
                self.entry(f"step {self.step} {STEP_NAMES[self.step]} finished within {error.within_limit}", str(error))
            else:
                self.entry(f"step {self.step} {STEP_NAMES[self.step]} finished", str(error))
        except (api.Unreachable, OSError, ValueError, KeyError) as error:
            self.entry(f"step {self.step} {STEP_NAMES[self.step]} finished", f"{type(error).__name__}: {error}")
        self.step = 9
        problems = self.end_reads()
        if problems:
            self.entry("step 9 Checks finished", "; ".join(problems))
        made, not_run = checks.run_checks(self.data)
        self.say_checks(made)
        if self.config.deliveries == "checklist":
            self.write_checklist()
        return self.write_result(made, not_run)

    def write_result(self, made, not_run):
        all_checks = made + self.entries
        passed = self.finished and all(c["passed"] for c in all_checks)
        d = self.data
        result = {
            "driver": "storm",
            "mode": self.config.mode,
            **({"ai_cut": True} if self.config.ai_cut else {}),
            "deliveries": self.config.deliveries,
            "acts": self.config.acts,
            "profile": self.config.profile,
            "started_at": iso(self.started),
            "finished_at": iso(self.clock()),
            "finished": self.finished,
            "t0": iso(d.t0) if d.t0 is not None else None,
            "tenant_id": self.tenant_id,
            "reset": self.reset,
            "incidents": self.incidents_record(),
            "times": self.times(),
            "investigation": d.results.get(
                "investigation", {"runbooks_cited": None, "likely_cause": None, "summary_length": None}
            ),
            "checklist": self.checklist,
            "measured": Path(self.config.measured).name if self.config.measured else None,
            "checks": all_checks,
            "not_run": not_run,
            "passed": passed,
        }
        name = f"storm-{'ai-cut' if self.config.ai_cut else self.config.mode}-{stamp(self.started)}.json"
        (self.config.results / name).write_text(json.dumps(result, indent=2, default=str) + "\n", encoding="utf-8")
        self.say(f"result file {name}")
        return 0 if passed else 1


def main(arguments, config=None, **driver_options):
    parsed = parse_arguments(arguments)
    if parsed is None:
        print(USAGE)
        return 2
    if isinstance(parsed, str):
        print(parsed)
        return 2
    mode, deliveries, acts, via, measured = parsed
    config = config or Config(mode, deliveries, acts=acts, via=via, measured=measured, ai_cut=parsed.ai_cut)
    return Driver(config, **driver_options).run()


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
