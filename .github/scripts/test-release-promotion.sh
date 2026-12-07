#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd -- "$(dirname -- "$0")" && pwd)"
scratch="$(mktemp -d)"
scratch="$(cd "$scratch" && pwd -P)"
mkdir "$scratch/bin"
fixture="$scratch/app-only"
trap '
  if [[ -d "$fixture" ]]; then rm -rf -- "${fixture:?}"; fi
  rm -f -- "$scratch/bin/git" "$scratch/bin/curl" "$scratch/bin/docker" "$scratch/calls" \
    "$scratch/rpg-app" "$scratch/rpg-pathfinder" "$scratch/workflow.json" "$scratch/published"
  rmdir -- "$scratch/bin" "$scratch"
' EXIT
cat > "$scratch/workflow.json"
export RELEASE_TEST_GIT="$(command -v git)"
export PATH="$scratch/bin:$PATH" RELEASE_TEST_DIR="$scratch"
export GITHUB_REPOSITORY='SamarthBadola/Tabletop-RPG-Simulator'
export TEST_SHA='0123456789abcdef0123456789abcdef01234567'

cat > "$scratch/bin/git" <<'STUB'
#!/usr/bin/env bash
printf 'git %s\n' "$*" >> "$RELEASE_TEST_DIR/calls"
if [[ "$RELEASE_TEST_CASE" == app-only ]]; then exec "$RELEASE_TEST_GIT" "$@"; fi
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
      if [[ "$RELEASE_TEST_CASE" == app-only ]]; then
        grep -Fxq "$ref" "$RELEASE_TEST_DIR/published"
      fi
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
# Create a real main history and version tag. Only the application changes in the tagged commit.
export RELEASE_TEST_CASE=app-only
git init --quiet --initial-branch=main "$fixture"
mkdir "$fixture/app" "$fixture/pathfinder"
printf 'version one\n' > "$fixture/app/pom.xml"
printf 'pathfinder source\n' > "$fixture/pathfinder/Dockerfile"
git -C "$fixture" add app pathfinder
git -C "$fixture" -c user.name=Release-fixture -c user.email=release-fixture@example.invalid \
  commit --quiet -m 'Fixture with both images'
source_sha="$(git -C "$fixture" rev-parse HEAD)"
initial_build_args="$(cd "$fixture" && bash "$script_dir/pathfinder-build-args.sh")"
[[ "$initial_build_args" == "build_args=PATHFINDER_BUILD=$source_sha" ]]
printf 'version two\n' > "$fixture/app/pom.xml"
git -C "$fixture" add app
git -C "$fixture" -c user.name=Release-fixture -c user.email=release-fixture@example.invalid \
  commit --quiet -m 'App-only fixture change'
[[ "$(git -C "$fixture" diff --name-only HEAD^ HEAD)" == app/pom.xml ]]
export TEST_SHA="$(git -C "$fixture" rev-parse HEAD)"
git -C "$fixture" update-ref refs/remotes/origin/main "$TEST_SHA"
git -C "$fixture" tag v1.0.0 "$TEST_SHA"
[[ "$(cd "$fixture" && bash "$script_dir/pathfinder-build-args.sh")" == "$initial_build_args" ]]

# Populate the fake registry only with the targets scheduled by the real publish job.
"${PYTHON:-python3}" -c '
import json, sys

def require(condition, message):
    if not condition:
        sys.exit(message)

workflows = json.load(sys.stdin)
for name, config in workflows.items():
    group = config["concurrency"]["group"]
    require("github.event_name == " + chr(39) + "push" + chr(39)
            + " && github.sha || github.ref" in group,
            name + " must not cancel a previous main SHA when another main push arrives.")
workflow = workflows["ci"]
triggers = workflow.get("on") or workflow["true"]
require(triggers["push"] == {"branches": ["main"]}, "CI must run on every main push.")
publish = workflow["jobs"]["publish-images"]
require(publish["if"] == "github.event_name == '\''push'\'' && github.ref == '\''refs/heads/main'\''",
        "Image publication must have no path-change condition.")
matrix = publish["strategy"]["matrix"]["include"]
require({(entry["image"], entry["context"]) for entry in matrix}
        == {("rpg-app", "app"), ("rpg-pathfinder", "pathfinder")} and len(matrix) == 2,
        "An app-only commit must still schedule both images.")
build = next(step for step in publish["steps"] if "docker/build-push-action@" in step.get("uses", ""))
options = build["with"]
require("if" not in build and options["push"] is True
        and options["platforms"] == "linux/amd64,linux/arm64"
        and options["context"] == "${{ matrix.context }}",
        "Both builds must push multi-architecture images.")
require(options["cache-from"] == "type=gha,scope=publish-${{ matrix.image }}"
        and options["cache-to"] == "type=gha,scope=publish-${{ matrix.image }},mode=max",
        "Each image needs a cache scope that survives an app-only push.")
require(options["build-args"] == "${{ steps.pathfinder-source.outputs.build_args }}",
        "The pathfinder compile input must come from the pathfinder source commit.")
for entry in matrix:
    reference = options["tags"].replace("${{ matrix.image }}", entry["image"])
    reference = reference.replace("${{ github.sha }}", sys.argv[1])
    expected = "ghcr.io/samarthbadola/" + entry["image"] + ":" + sys.argv[1]
    require(reference == expected, "Both references must use the app-only commit SHA.")
    print(reference)
' "$TEST_SHA" < "$scratch/workflow.json" > "$scratch/published"
(cd "$fixture" && run_case app-only)
[[ "$(grep -c '^docker buildx imagetools create' "$scratch/calls")" == 2 ]]
[[ "$(grep -c '^docker buildx imagetools inspect' "$scratch/calls")" == 4 ]]
printf 'Release promotion dry runs passed, including an app-only main commit.\n'
