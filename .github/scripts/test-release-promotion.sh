#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd -- "$(dirname -- "$0")" && pwd)"
scratch="$(mktemp -d)"
mkdir "$scratch/bin"
trap 'rm -f -- "$scratch/bin/git" "$scratch/bin/curl" "$scratch/bin/docker" "$scratch/calls" "$scratch/rpg-app" "$scratch/rpg-pathfinder"; rmdir -- "$scratch/bin" "$scratch"' EXIT
export PATH="$scratch/bin:$PATH" RELEASE_TEST_DIR="$scratch"
export GITHUB_REPOSITORY='SamarthBadola/Tabletop-RPG-Simulator'
export TEST_SHA='0123456789abcdef0123456789abcdef01234567'

cat > "$scratch/bin/git" <<'STUB'
#!/usr/bin/env bash
printf 'git %s\n' "$*" >> "$RELEASE_TEST_DIR/calls"
[[ "$*" == "merge-base --is-ancestor $TEST_SHA refs/remotes/origin/main" ]] || exit 91
[[ "$RELEASE_TEST_CASE" != off-main ]]
STUB

cat > "$scratch/bin/curl" <<'STUB'
#!/usr/bin/env bash
printf 'curl %s\n' "$*" >> "$RELEASE_TEST_DIR/calls"
[[ "$*" == *"head_sha=$TEST_SHA branch=main event=push"* ]] ||
  [[ "$*" == *"head_sha=$TEST_SHA --data-urlencode branch=main --data-urlencode event=push"* ]] || exit 91
if [[ "$RELEASE_TEST_CASE" == red-ci ]]; then
  printf '%s\n' '{"workflow_runs":[{"created_at":"2026-12-04T00:00:00Z","conclusion":"success"},{"created_at":"2026-12-05T00:00:00Z","conclusion":"failure"}]}'
else
  printf '%s\n' '{"workflow_runs":[{"created_at":"2026-12-05T00:00:00Z","conclusion":"success"}]}'
fi
STUB

cat > "$scratch/bin/docker" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
printf 'docker %s\n' "$*" >> "$RELEASE_TEST_DIR/calls"
[[ "$1 $2" == "buildx imagetools" ]]
case "$3" in
  inspect)
    [[ "$5 $6" == "--format {{json .Manifest}}" ]]
    ref="$4"
    ;;
  create)
    [[ "$4 $5" == "--prefer-index=false --tag" ]]
    ref="$6"
    ;;
  *) exit 91 ;;
esac
case "$ref" in
  ghcr.io/samarthbadola/rpg-app:*) image=rpg-app; char=a ;;
  ghcr.io/samarthbadola/rpg-pathfinder:*) image=rpg-pathfinder; char=b ;;
  *) exit 91 ;;
esac
printf -v hash '%064d' 0
digest="sha256:${hash//0/$char}"
case "$3" in
  inspect)
    if [[ "$ref" == *":$TEST_SHA" ]]; then
      [[ "$RELEASE_TEST_CASE" != missing || "$image" != rpg-pathfinder ]] || exit 1
    else
      [[ "$ref" == *":1.0.0" && -f "$RELEASE_TEST_DIR/$image" ]] || exit 91
      if [[ "$RELEASE_TEST_CASE" == different-digest && "$image" == rpg-pathfinder ]]; then
        digest="sha256:${hash//0/c}"
      fi
    fi
    printf '{"digest":"%s","manifests":[{"platform":{"os":"linux","architecture":"amd64"}}' "$digest"
    if [[ "$RELEASE_TEST_CASE" != wrong-platform || "$image" != rpg-pathfinder ]]; then
      printf ',{"platform":{"os":"linux","architecture":"arm64"}}'
    fi
    printf ',{"platform":{"os":"unknown","architecture":"unknown"}}]}\n'
    ;;
  create)
    [[ "$ref" == *":1.0.0" && "$7" == "${ref%:*}@$digest" ]]
    : > "$RELEASE_TEST_DIR/$image"
    ;;
esac
STUB
chmod +x "$scratch/bin/"*

run_case() {
  export RELEASE_TEST_CASE="$1"
  : > "$scratch/calls"
  rm -f -- "$scratch/rpg-app" "$scratch/rpg-pathfinder"
  bash "$script_dir/promote-release.sh" "$TEST_SHA" v1.0.0
}

expect_refusal() {
  local reason="$1" test_case="$2" output
  if output="$(run_case "$test_case" 2>&1)"; then
    printf 'Expected refusal for %s.\n' "$test_case" >&2
    exit 1
  fi
  [[ "$output" == *"$reason"* ]] || { printf '%s\n' "$output" >&2; exit 1; }
}

assert_no_call() {
  if grep -qE "$1" "$scratch/calls"; then
    printf 'Unexpected call matching %s.\n' "$1" >&2
    cat "$scratch/calls" >&2
    exit 1
  fi
}

expect_refusal "not on main" off-main
assert_no_call '^(curl|docker)'

expect_refusal "not green" red-ci
assert_no_call '^docker'

expect_refusal "Cannot resolve" missing
assert_no_call '^docker buildx imagetools create'

expect_refusal "must be an image index" wrong-platform
assert_no_call '^docker buildx imagetools create'

expect_refusal "changed the digest" different-digest
[[ "$(grep -c '^docker buildx imagetools create' "$scratch/calls")" == 2 ]]

run_case green
[[ "$(grep -c '^docker buildx imagetools create' "$scratch/calls")" == 2 ]]
[[ "$(grep -c '^docker buildx imagetools inspect' "$scratch/calls")" == 4 ]]
printf 'Release promotion dry runs passed.\n'
