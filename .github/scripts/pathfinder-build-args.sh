#!/usr/bin/env bash
set -euo pipefail

revision="$(git log -1 --format=%H -- pathfinder/)"
if [[ ! "$revision" =~ ^[a-f0-9]{40}$ ]]; then
  printf 'Could not determine the pathfinder source commit.\n' >&2
  exit 1
fi
printf 'build_args=PATHFINDER_BUILD=%s\n' "$revision"
