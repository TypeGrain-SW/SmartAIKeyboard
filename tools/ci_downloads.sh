#!/usr/bin/env bash
# Says what a CI job downloaded from the libraries' repositories: with the cache whole, nothing (#865).
# .github/actions/gradle leaves the mark when it has restored the cache; restored files keep their old times.
set -euo pipefail

mark="$RUNNER_TEMP/gradle-restored"
libraries="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
if [[ ! -e "$mark" || ! -d "$libraries" ]]; then
  echo "Gradle downloaded no libraries, or did not start."
  exit 0
fi
new=$(find "$libraries" -type f -newer "$mark" -printf '%s %f\n' | sort -rn)
if [[ -z "$new" ]]; then
  echo "0 library files downloaded"
  exit 0
fi
awk '{ bytes += $1 } END { printf "%d library files downloaded, %.1f MB; the largest:\n", NR, bytes / 1048576 }' <<< "$new"
head -n 20 <<< "$new"
