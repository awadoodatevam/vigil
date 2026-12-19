#!/usr/bin/env bash
# Runs the Playwright suites against the demo installation from the Mac (P-32 spec Section 6.9 item 2; BP-R-24): the
# image vigil/e2e:local (deploy/images.sh --local) with VIGIL_BASE_URL https://demo.{demo_domain}, VIGIL_CONTROL_URL
# https://control.{demo_domain} and VIGIL_JIRA_URL endpoint.jira of deploy/values/{installation}.yaml, the secrets of
# tests/acceptance/demo-host/secrets.sh and a state folder with lab-profile. Without a suite every test except those
# tagged @local, @ai-down, @storm, @control, @live, @editor and @setup; with a suite the tests tagged @{suite}, except:
# the suite storm leaves out the tests tagged @ai-down, and the suite deep-dives runs the tests tagged both @storm and
# @ai-down after a storm run (P-40 spec Section 6.2): it refuses unless the control panel lists SL-F-4 as active and
# storm.sh's storm-driver-done is in the run folder. Every suite first reads the control panel's state and refuses
# (exit 2) while its client names differ from the defaults (P-40 spec Section 6.9). The run folder is
# ~/.vigil-demo/{installation}/e2e (screens/, results/, report/), for the suite live its own e2e-live, because it runs
# beside the suite storm (storm.sh --live).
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
# Every suite: the control panel's state as the operator (panel_state.py; the password is sent only in the sign-in's
# body). It refuses (exit 2) while the panel's client names differ from the defaults (DC-S12-08, P-40 spec Section 6.9).
CONTROL=${VIGIL_CONTROL_URL:-https://control.$D}
state=0
active=$(python3 tests/acceptance/demo-host/panel_state.py "$CONTROL" "$BASE/secrets/control-password") || state=$?
if [ "$state" -ne 0 ]; then
  echo "$active"
  exit "$state"
fi
if [ "$suite" = deep-dives ]; then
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
