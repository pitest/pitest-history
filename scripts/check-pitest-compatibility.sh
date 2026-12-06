#!/usr/bin/env bash
#
# Verifies that the locally built pitest-history plugin works with several
# pitest versions. The plugin is compiled against the pitest version in the
# root pom, but at runtime it is loaded into whatever pitest version the user
# runs, so a binary break against an older pitest is only visible when the
# plugin is actually executed by that version.
#
# For every version listed in PITEST_VERSIONS the script runs pitest twice on
# the sample project in compatibility-test/ and checks that the second run is
# an incremental run: all mutations are reduced by the history plugin and no
# tests are executed.
#
# Usage:
#   ./scripts/check-pitest-compatibility.sh
#   PITEST_VERSIONS="1.16.2 1.30.2" ./scripts/check-pitest-compatibility.sh
#
# Exit status is 0 only when every version passes.

set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
readonly SCRIPT_DIR
REPO_ROOT="$(cd -- "$SCRIPT_DIR/.." && pwd)"
readonly REPO_ROOT
readonly SAMPLE_DIR="$REPO_ROOT/compatibility-test"

readonly HISTORY_PLUGIN_VERSION="${HISTORY_PLUGIN_VERSION:-0.0.1-compat}"
readonly PITEST_VERSIONS="${PITEST_VERSIONS:-1.16.2 1.23.0 1.25.9 1.30.2}"
readonly HISTORY_FILE="target/pitest.history"

WORK_DIR="$(mktemp -d)"
readonly WORK_DIR
trap 'rm -rf "$WORK_DIR"' EXIT

failure_count=0
results=()

log_excerpt() {
  local log="$1"
  echo "  --- last 40 lines of ${log} ---"
  tail -n 40 "$log" | sed 's/^/  /'
  echo "  -------------------------------"
}

record_result() {
  results+=("$1|$2|$3")
}

# The plugin must be available in the local repository before pitest can load
# it as a plugin dependency of pitest-maven.
echo "Installing pitest-history ${HISTORY_PLUGIN_VERSION} from the local sources"
if ! (cd "$REPO_ROOT" && mvn -B -q -DskipTests -Drevision="$HISTORY_PLUGIN_VERSION" install); then
  echo "ERROR: failed to install the plugin" >&2
  exit 1
fi

echo
echo "Checking pitest versions: ${PITEST_VERSIONS}"
echo

index=0
total=0
for _ in $PITEST_VERSIONS; do
  total=$((total + 1))
done

for version in $PITEST_VERSIONS; do
  index=$((index + 1))
  project_dir="$WORK_DIR/$version"
  first_log="$WORK_DIR/$version-first.log"
  second_log="$WORK_DIR/$version-second.log"

  mkdir -p "$project_dir"
  cp -R "$SAMPLE_DIR/pom.xml" "$SAMPLE_DIR/src" "$project_dir/"

  # Always start from a clean slate: a leftover history file would make the
  # first run incremental and hide changes in the mutation count.
  rm -f "$project_dir/$HISTORY_FILE"

  printf '[%d/%d] pitest %s ... ' "$index" "$total" "$version"

  mvn_args=(
    -B
    test-compile
    org.pitest:pitest-maven:mutationCoverage
    "-Dpitest.version=$version"
    "-Dhistory.plugin.version=$HISTORY_PLUGIN_VERSION"
    "-DhistoryInputFile=$HISTORY_FILE"
    "-DhistoryOutputFile=$HISTORY_FILE"
  )

  if ! (cd "$project_dir" && mvn "${mvn_args[@]}" > "$first_log" 2>&1); then
    echo "FAIL (first run exited non-zero)"
    log_excerpt "$first_log"
    record_result "$version" "FAIL" "first run exited non-zero"
    failure_count=$((failure_count + 1))
    continue
  fi

  if ! grep -qE 'Generated [0-9]+ mutations' "$first_log"; then
    echo "FAIL (no mutation count in first run)"
    log_excerpt "$first_log"
    record_result "$version" "FAIL" "no mutation count in first run"
    failure_count=$((failure_count + 1))
    continue
  fi

  mutations="$(grep -oE 'Generated [0-9]+ mutations' "$first_log" | head -n 1 | grep -oE '[0-9]+')"
  if [ -z "$mutations" ] || [ "$mutations" -eq 0 ]; then
    echo "FAIL (no mutations generated)"
    log_excerpt "$first_log"
    record_result "$version" "FAIL" "no mutations generated"
    failure_count=$((failure_count + 1))
    continue
  fi

  if ! (cd "$project_dir" && mvn "${mvn_args[@]}" > "$second_log" 2>&1); then
    echo "FAIL (second run exited non-zero)"
    log_excerpt "$second_log"
    record_result "$version" "FAIL" "second run exited non-zero"
    failure_count=$((failure_count + 1))
    continue
  fi

  if ! grep -qF "Incremental analysis reduced number of mutations by $mutations" "$second_log"; then
    echo "FAIL (second run did not reduce all $mutations mutations)"
    log_excerpt "$second_log"
    record_result "$version" "FAIL" "second run did not reduce all $mutations mutations"
    failure_count=$((failure_count + 1))
    continue
  fi

  if ! grep -qF 'Ran 0 tests' "$second_log"; then
    echo "FAIL (second run still executed tests)"
    log_excerpt "$second_log"
    record_result "$version" "FAIL" "second run still executed tests"
    failure_count=$((failure_count + 1))
    continue
  fi

  echo "PASS ($mutations mutations, all reduced on the second run)"
  record_result "$version" "PASS" "$mutations mutations"
done

echo
echo "Summary"
echo "-------"
printf '%-10s %-6s %s\n' "pitest" "result" "details"
for result in "${results[@]}"; do
  IFS='|' read -r version status details <<< "$result"
  printf '%-10s %-6s %s\n' "$version" "$status" "$details"
done

if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  {
    echo "### Pitest compatibility"
    echo
    echo "Plugin version: \`${HISTORY_PLUGIN_VERSION}\`"
    echo
    echo "| pitest | result | details |"
    echo "| --- | --- | --- |"
    for result in "${results[@]}"; do
      IFS='|' read -r version status details <<< "$result"
      echo "| ${version} | ${status} | ${details} |"
    done
  } >> "$GITHUB_STEP_SUMMARY"
fi

if [ "$failure_count" -ne 0 ]; then
  echo
  echo "ERROR: ${failure_count} of ${total} pitest versions failed" >&2
  exit 1
fi

echo
echo "All ${total} pitest versions passed"
