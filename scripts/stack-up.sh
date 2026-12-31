#!/usr/bin/env bash
# Usage: COMPOSE_PROFILES=stub|model[,observability] stack-up.sh <train-dir|local>. `local` builds every service from the working tree.
# A train brings its own profiles; set in the shell, they win.
set -euo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
# both answer at the same address, and without one every question fails
one_model() {
  local both=",${1// /},"
  [[ $both == *,model,* && $both == *,stub,* ]] && fail "COMPOSE_PROFILES has both model and stub, choose one"
  [[ $both == *,model,* || $both == *,stub,* ]] || fail "COMPOSE_PROFILES needs model (the real one, 1.3 GB download) or stub (a fixed answer)"
}
case ${1:?usage: stack-up.sh <train-dir|local>} in
  local)
    one_model "${COMPOSE_PROFILES:-}"
    for svc in $(services); do
      docker build -f "$ROOT/services/$svc/Dockerfile" -t "$(image "$svc"):local" "$ROOT"
      export "$(version_var "$svc")=local"
    done
    docker compose -p "$PROJECT" --env-file "$ROOT/project.env" -f "$ROOT/releases/compose.template.yml" up -d --wait ;;
  *)
    dir=$(cd "$1" && pwd)
    one_model "${COMPOSE_PROFILES-$(sed -n 's/^COMPOSE_PROFILES=//p' "$dir/train.env")}"
    docker compose -p "$PROJECT" --env-file "$dir/train.env" -f "$dir/compose.yml" up -d --wait ;;
esac
