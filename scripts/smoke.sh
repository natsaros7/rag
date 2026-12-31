#!/usr/bin/env bash
# Black-box checks through the edge. Each stage adds its own use cases above the closed-path checks.
set -euo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
BASE=${1:-http://localhost:$EDGE_PORT}
status() { curl -s --max-time 10 -o /dev/null -w '%{http_code}' "$@" || true; }

# the service answers unknown paths with a ProblemDetail, the edge's own 404 is HTML: this proves the request got through
type=$(curl -s --max-time 10 -o /dev/null -w '%{http_code} %{content_type}' "$BASE/api/unknown" || true)
[[ $type == "404 application/problem+json"* ]] || fail "GET /api/unknown expected a 404 ProblemDetail from the service, got: $type"

json() { python3 -c 'import json, sys; print(json.dumps(dict(zip(sys.argv[1::2], sys.argv[2::2]))))' "$@"; }
put() { json title "$2" text "$3" source smoke | status -X PUT -H 'Content-Type: application/json' --data-binary @- "$BASE/api/documents/$1"; }
docs=(smoke-vpn smoke-canteen smoke-leave smoke-symbols)
cleanup() { for doc in "${docs[@]}"; do status -X DELETE "$BASE/api/documents/$doc" >/dev/null; done; }
trap cleanup EXIT
[[ $(put smoke-vpn "Remote access" "To work from home, install the VPN client and sign in with your badge number.") == 200 ]] || fail "PUT smoke-vpn"
[[ $(put smoke-canteen "Canteen" "Lunch is served from noon to two. The menu is on the wall next to the entrance.") == 200 ]] || fail "PUT smoke-canteen"
[[ $(put smoke-leave "Parental leave" "New parents get sixteen weeks off with full pay.") == 200 ]] || fail "PUT smoke-leave"

# no word in common with the document: only the real embedding model finds it; other documents may be loaded, so compare only ours
first=$(python3 -c 'import json; print(json.dumps({"question": "How long can I stay away after my baby is born?", "limit": 50}))' |
  curl -s --max-time 10 -H 'Content-Type: application/json' --data-binary @- "$BASE/api/search" |
  python3 -c 'import json, sys; print(next(p["documentId"] for p in json.load(sys.stdin)["passages"] if p["documentId"].startswith("smoke-")))') || fail "POST /api/search"
[[ $first == smoke-leave ]] || fail "search expected smoke-leave first, got: $first"

# about one token per character: the embedder refuses the chunk, so the service has to halve it
symbols=$(python3 -c 'print("#7%&" * 300)')
[[ $(put smoke-symbols "Symbols" "$symbols") == 200 ]] || fail "PUT of a text the embedder refuses at first"
chunks=$(curl -s --max-time 10 "$BASE/api/documents/smoke-symbols" | python3 -c 'import json, sys; print(json.load(sys.stdin)["chunks"])') || fail "GET smoke-symbols"
[[ $chunks -gt 1 ]] || fail "smoke-symbols was not halved, so this check proves nothing (chunks: $chunks)"

# the order of events and that nobody holds them back, never the wording: the answer comes from the stub or from a real model
python3 - "$BASE" "${COMPOSE_PROFILES:-}" <<'PY' || fail "POST /api/ask"
import json, sys, time, urllib.request
base, profiles = sys.argv[1:]
request = urllib.request.Request(base + "/api/ask", json.dumps({"question": "How many weeks of parental leave do new parents get?"}).encode(),
                                 {"Content-Type": "application/json"})
events, name = [], ""
with urllib.request.urlopen(request, timeout=100) as response:
    for line in response:
        line = line.decode().rstrip("\n")
        if line.startswith("event:"):
            name = line[6:].strip()
        elif line.startswith("data:"):
            events.append((name, json.loads(line[5:]), time.monotonic()))
names = [event[0] for event in events]
assert names[0] == "sources" and names[-1] == "done" and set(names[1:-1]) == {"token"}, names
assert events[0][1]["passages"], "no passage was relevant enough, so the model was not asked"
assert "".join(event[1]["text"] for event in events[1:-1]).strip(), "the answer is empty"
if "stub" in profiles.split(","):
    assert events[-1][2] - events[0][2] >= 1, "all events came at once: something holds them back"
PY

cleanup
[[ $(status "$BASE/api/documents/smoke-leave") == 404 ]] || fail "smoke-leave is still there after DELETE"

# "/;x/..." passes the edge's regex; only Spring's path handling keeps it off the actuator, so a Boot bump must not change that
for path in /internal/x /actuator /actuator/health "/actuator;a=b/health" /actuator/prometheus "/;x/actuator/prometheus" "/;x/internal/x"; do
  code=$(status "$BASE$path")
  [[ $code == 404 ]] || fail "$path must not be routed (expected 404, got $code)"
done
echo "smoke OK"
