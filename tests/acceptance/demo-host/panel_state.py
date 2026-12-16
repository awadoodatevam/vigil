"""The control panel's state for e2e.sh and storm.sh (P-40 spec Sections 6.2 and 6.9): signs in as the operator (the
password is sent only in the sign-in's body), reads /api/state and prints the active fault IDs on one line. It refuses
(exit 2) while the panel's saved client names or the names of the current run differ from the defaults (DC-S12-08,
CTX-D-115 (2)); exit 1 when the panel cannot be read.
    python3 tests/acceptance/demo-host/panel_state.py {control URL} {control-password file}"""

import json
import sys
import urllib.error
import urllib.request

REFUSAL = (
    'The control panel\'s client names differ from the defaults: press "Use default names", "Save" and "Reset" first.'
)


def call(opener, url, method, path, body=None, cookie=None):
    request = urllib.request.Request(
        url + path, method=method, data=None if body is None else json.dumps(body).encode()
    )
    request.add_header("Content-Type", "application/json")
    if cookie:
        request.add_header("Cookie", cookie)
    try:
        with opener.open(request, timeout=30) as answer:
            return answer.status, answer.headers, answer.read()
    except urllib.error.HTTPError as error:
        return error.code, error.headers, error.read()


def differs(client):
    """True while the saved or the applied names differ from the defaults (an answer without them has none)."""
    if not isinstance(client, dict):
        return False
    defaults = client.get("defaults")
    return client.get("saved") != defaults or client.get("applied") != defaults


def main(argv):
    if len(argv) != 2:
        print("Usage: python3 tests/acceptance/demo-host/panel_state.py {control URL} {control-password file}")
        return 2
    url, password_file = argv[0].rstrip("/"), argv[1]
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    with open(password_file) as file:
        password = file.read()
    try:
        status, headers, _ = call(opener, url, "POST", "/api/session", {"username": "operator", "password": password})
        if status != 204:
            print(f"Sign-in to the control panel answered HTTP {status}.")
            return 1
        cookie = (headers.get("Set-Cookie") or "").split(";", 1)[0]
        status, _, body = call(opener, url, "GET", "/api/state", cookie=cookie)
    except (OSError, urllib.error.URLError) as error:
        print(f"The control panel could not be reached: {error}.")
        return 1
    if status != 200:
        print(f"The control panel's state answered HTTP {status}.")
        return 1
    state = json.loads(body)
    if differs(state.get("client")):
        print(REFUSAL)
        return 2
    print(" ".join(a.get("fault", "") for a in state.get("active") or []))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
