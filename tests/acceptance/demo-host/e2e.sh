#!/usr/bin/env bash
# Runs the Playwright suites against the demo installation from the Mac (P-32 spec Section 6.9 item 2; BP-R-24): the
# image vigil/e2e:local (deploy/images.sh --local) with VIGIL_BASE_URL https://demo.{demo_domain}, VIGIL_CONTROL_URL
# https://control.{demo_domain} and VIGIL_JIRA_URL endpoint.jira of deploy/values/{installation}.yaml, the secrets of
# tests/acceptance/demo-host/secrets.sh and a state folder with lab-profile. Without a suite every test except those
# tagged @local, @ai-down, @storm, @control, @live, @editor and @setup; with a suite the tests tagged @{suite}, except:
# the suite storm leaves out the tests tagged @ai-down, and the suite deep-dives runs the tests tagged both @storm and
# @ai-down after a storm run (P-40 spec Section 6.2): it refuses unless the control panel lists SL-F-4 as active and
# storm.sh's storm-driver-done is in the run folder. The run folder is ~/.vigil-demo/{installation}/e2e (screens/,
# results/, report/), for the suite live its own e2e-live, because it runs beside the suite storm (storm.sh --live).
#   tests/acceptance/demo-host/e2e.sh {installation} [suite]
# Runs with macOS's bash 3.2: no empty arrays under set -u.
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/../../.."
# shellcheck source=deploy/lib/aws.sh
. deploy/lib/aws.sh

IMAGE=vigil/e2e:local

usage() {
  echo "Usage: tests/acceptance/demo-host/e2e.sh {installation} [suite]"
  exit 2
}

pattern='^[a-z][a-z0-9-]{0,19}$'
if [ "$#" -lt 1 ] || [ "$#" -gt 2 ] || ! known_installation "$1"; then
  usage
fi
I=$1
suite=${2:-}
if [ -n "$suite" ] && ! [[ $suite =~ $pattern ]]; then
  usage
fi
values="deploy/values/$I.yaml"
D=$(values_value "$values" demo_domain)
JIRA=$(values_value "$values" endpoint.jira)
PROFILE=$(values_value "$values" lab_profile)
BASE="$HOME/.vigil-demo/$I"
if [ ! -f "$BASE/secrets/seed-password-presenter" ]; then
  echo "Run tests/acceptance/demo-host/secrets.sh $I first."
  exit 1
fi
if ! docker image inspect "$IMAGE" > /dev/null 2>&1; then
  echo "Run deploy/images.sh --local first (it builds $IMAGE)."
  exit 1
fi
run="$BASE/e2e"
if [ "$suite" = live ]; then
  run="$BASE/e2e-live"
fi
if [ "$suite" = deep-dives ]; then
  CONTROL=${VIGIL_CONTROL_URL:-https://control.$D}
  # The control panel's active faults, as the operator (as ai-cut.sh; the password is sent only in the sign-in's body).
  if ! active=$(python3 - "$CONTROL" "$BASE/secrets/control-password" <<'PYTHON'
import json
import sys
import urllib.error
import urllib.request

url, password_file = sys.argv[1].rstrip("/"), sys.argv[2]
opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def call(method, path, body=None, cookie=None):
    request = urllib.request.Request(url + path, method=method, data=None if body is None else json.dumps(body).encode())
    request.add_header("Content-Type", "application/json")
    if cookie:
        request.add_header("Cookie", cookie)
    try:
        with opener.open(request, timeout=30) as answer:
            return answer.status, answer.headers, answer.read()
    except urllib.error.HTTPError as error:
        return error.code, error.headers, error.read()


with open(password_file) as file:
    password = file.read()
status, headers, _ = call("POST", "/api/session", {"username": "operator", "password": password})
if status != 204:
    print(f"Sign-in to the control panel answered HTTP {status}.")
    sys.exit(1)
cookie = (headers.get("Set-Cookie") or "").split(";", 1)[0]
status, _, body = call("GET", "/api/state", cookie=cookie)
if status != 200:
    print(f"The control panel's state answered HTTP {status}.")
    sys.exit(1)
print(" ".join(a.get("fault", "") for a in json.loads(body).get("active") or []))
PYTHON
  ); then
    echo "$active"
    exit 1
  fi
  if ! grep -qw SL-F-4 <<< "$active"; then
    echo "SL-F-4 is not active: press \"Cut cloud AI: SL-F-4\" first."
    exit 1
  fi
  if [ ! -f "$run/storm-driver-done" ]; then
    echo "Run storm.sh first."
    exit 1
  fi
fi
mkdir -p "$run" "$BASE/state"
printf '%s\n' "$PROFILE" > "$BASE/state/lab-profile"
# The mount point of the container's tmpfs, which hides the host's node_modules (as deploy/local.sh e2e).
mkdir -p tests/e2e/node_modules

case "$suite" in
  "") set -- --grep-invert "@local|@ai-down|@storm|@control|@live|@editor|@setup" ;;
  storm) set -- --grep @storm --grep-invert @ai-down ;;
  deep-dives) set -- --grep "(?=.*@storm)(?=.*@ai-down)" ;;
  *) set -- --grep "@$suite" ;;
esac
docker run --rm --name "vigil-demo-e2e-${suite:-default}" --user "$(id -u):$(id -g)" \
  -e "VIGIL_BASE_URL=https://demo.$D" -e "VIGIL_CONTROL_URL=https://control.$D" -e "VIGIL_JIRA_URL=$JIRA" \
  -v "$PWD/tests/e2e:/e2e/tests:ro" --tmpfs /e2e/tests/node_modules -v "$run:/e2e/run" \
  -v "$BASE/secrets:/run/secrets/vigil:ro" -v "$BASE/state:/run/state:ro" \
  "$IMAGE" /e2e/node_modules/.bin/playwright test -c /e2e/tests/playwright.config.ts "$@"
