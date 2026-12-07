#!/usr/bin/env bash
set -euo pipefail

sha="${1:?pass the tagged commit SHA}"
tag="${2:?pass the version tag}"
version="${tag#v}"
repository="${GITHUB_REPOSITORY:?set GITHUB_REPOSITORY}"
owner="${repository%%/*}"
owner="${owner,,}"
python="${PYTHON:-python3}"

fail() { printf '%s\n' "$*" >&2; exit 1; }

[[ "$sha" =~ ^[a-f0-9]{40}$ ]] || fail "Invalid commit SHA."
[[ "$tag" == v* && "$version" =~ ^[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}$ ]] || fail "Invalid release tag."
[[ "$repository" =~ ^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$ ]] || fail "Invalid repository."
git merge-base --is-ancestor "$sha" refs/remotes/origin/main || fail "The tagged commit is not on main."

# The repository is public, so this check needs no additional token permission.
ci_runs="$(curl --fail --silent --show-error --connect-timeout 5 --max-time 30 --get \
  --data-urlencode "head_sha=$sha" --data-urlencode "branch=main" \
  --data-urlencode "event=push" --data-urlencode "per_page=100" \
  "https://api.github.com/repos/$repository/actions/workflows/ci.yml/runs")"
conclusion="$("$python" -c '
import json, sys
runs = json.load(sys.stdin)["workflow_runs"]
latest = max(runs, key=lambda run: run["created_at"], default={})
print(latest.get("conclusion") or "")
' <<< "$ci_runs")"
[[ "$conclusion" == success ]] || fail "The main CI run for this commit is not green."

images=("ghcr.io/$owner/rpg-app" "ghcr.io/$owner/rpg-pathfinder")
digests=()

image_digest() {
  local source="$1" manifest
  manifest="$(docker buildx imagetools inspect "$source" --format '{{json .Manifest}}')" \
    || fail "Cannot resolve $source."
  "$python" -c '
import json, re, sys
manifest = json.load(sys.stdin)
platforms = {entry["platform"]["architecture"] for entry in manifest.get("manifests", [])
             if entry.get("platform", {}).get("os") == "linux"}
digest = manifest.get("digest", "")
if platforms != {"amd64", "arm64"} or not re.fullmatch(r"sha256:[0-9a-f]{64}", digest):
    sys.exit(1)
print(digest)
' <<< "$manifest" || fail "$source must be an image index for linux/amd64 and linux/arm64."
}

# Resolve both source indexes before mutating either version tag.
for image in "${images[@]}"; do
  digest="$(image_digest "$image:$sha")"
  digests+=("$digest")
done
for index in "${!images[@]}"; do
  image="${images[$index]}"
  docker buildx imagetools create --prefer-index=false --tag "$image:$version" "$image@${digests[$index]}"
done
for index in "${!images[@]}"; do
  image="${images[$index]}"
  promoted="$(image_digest "$image:$version")"
  [[ "$promoted" == "${digests[$index]}" ]] || fail "The version tag changed the digest for $image."
  printf '%s:%s verified at %s\n' "$image" "$version" "$promoted"
done
