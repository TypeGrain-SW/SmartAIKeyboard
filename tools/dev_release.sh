#!/usr/bin/env bash
# Dev builds in the private debug repository, shared by .github/workflows/dev-build.yml and
# tools/publish_dev.sh so both number and publish them the same way. Phones (DebugSync) install the
# release marked latest when its number dev-N is above their own versionCode.
#
#   dev_release.sh reserve OWNER/REPO                       prints a new N; its tag dev-N now exists
#   dev_release.sh publish OWNER/REPO N APK TITLE NOTES     creates release dev-N with the APK
#   dev_release.sh prune   OWNER/REPO KEEP                  deletes all but the KEEP newest dev releases
#   dev_release.sh unreserve OWNER/REPO N                   deletes tag dev-N if it has no release
set -euo pipefail

usage() { sed -n '2,9p' "$0" >&2; exit 2; }
CMD=${1:-}; REPO=${2:-}
[[ -n "$CMD" && -n "$REPO" ]] || usage

# Numbers only, without leading zeros (bash arithmetic would read those as octal).
NUM='select(test("^[1-9][0-9]*$"))'

# The highest N among the tags dev-N (reserved or published), or nothing.
top_tag() {
  gh api "repos/$REPO/git/matching-refs/tags/dev-" --paginate \
    --jq ".[].ref | ltrimstr(\"refs/tags/dev-\") | $NUM" | sort -n | awk 'END { print }'
}

# Every published (non-draft) dev release number, one per line, highest first.
release_numbers() {
  gh api "repos/$REPO/releases?per_page=100" --paginate \
    --jq ".[] | select(.draft | not) | .tag_name | select(startswith(\"dev-\")) | ltrimstr(\"dev-\") | $NUM" | sort -rn
}

top_release() { release_numbers | awk 'NR == 1'; }

tag_exists() { gh api "repos/$REPO/git/ref/tags/dev-$1" --silent 2>/dev/null; }

# Minutes since 1970 (it only grows), above every dev-N tag already there. Creating a tag is atomic on
# GitHub, so when two publishers race for the same N, one gets it and the other moves on to N+1.
reserve() {
  local top now code branch sha out
  top=$(top_tag); top=${top:-0}
  now=$(( $(date +%s) / 60 ))
  code=$(( now > top ? now : top + 1 ))
  branch=$(gh api "repos/$REPO" --jq .default_branch)
  sha=$(gh api "repos/$REPO/commits/$branch" --jq .sha)
  for _ in 1 2 3 4 5 6 7 8 9 10; do
    if out=$(gh api "repos/$REPO/git/refs" -f ref="refs/tags/dev-$code" -f sha="$sha" 2>&1); then
      echo "$code"
      return 0
    fi
    if ! tag_exists "$code"; then # the failure was something else: report it
      echo "cannot create tag dev-$code in $REPO: $out" >&2
      return 1
    fi
    code=$(( code + 1 ))
  done
  echo "no free dev number after 10 tries" >&2
  return 1
}

# Marks dev-N latest only when no higher dev release is published. If a higher one is published while
# this one is being created, latest is handed back to it: "latest" never moves to a lower number.
# DEV_NOT_LATEST=1 never marks it (#456: phones with a token read latest, and their installer takes
# only their own app id): the old id's dev bridge, and new-id builds until old-id phones have moved.
publish() {
  local code=${3:?N} apk=${4:?APK} title=${5:?TITLE} notes=${6-} top latest=true
  top=$(top_release); top=${top:-0}
  if [[ "${DEV_NOT_LATEST:-}" == 1 ]]; then
    latest=false
    echo "dev-$code is not marked latest (DEV_NOT_LATEST)" >&2
  elif (( top > code )); then
    latest=false
    echo "dev-$top is already published; dev-$code is not marked latest" >&2
  fi
  gh release create "dev-$code" "$apk" -R "$REPO" --verify-tag --latest="$latest" \
    --title "$title" --notes "$notes"
  top=$(top_release); top=${top:-0}
  if [[ "$latest" == true ]] && (( top > code )); then
    gh release edit "dev-$top" -R "$REPO" --latest
    latest=false
  fi
  echo "dev-$code published, latest=$latest"
}

# Never the release marked latest, which may be older than KEEP others (DEV_NOT_LATEST): without it
# GitHub would pick another one as latest by itself.
prune() {
  local keep=${3:?KEEP} n latest
  latest=$(gh api "repos/$REPO/releases/latest" --jq .tag_name 2>/dev/null) || latest=""
  release_numbers | tail -n +"$(( keep + 1 ))" | while read -r n; do
    if [[ "dev-$n" == "$latest" ]]; then
      echo "dev-$n kept: it is the latest release"
      continue
    fi
    gh release delete "dev-$n" -R "$REPO" --yes --cleanup-tag
  done
}

# After a failed build: removes the reserved tag, but never one that a release uses.
unreserve() {
  local code=${3:?N} status
  # Only a clear 404 means "no release": any other answer (a release, an error) keeps the tag, because
  # deleting the tag of a published release would hide that build from phones.
  status=$(gh api --include "repos/$REPO/releases/tags/dev-$code" 2>/dev/null | awk 'NR == 1 { print $2 }') || true
  if [[ "$status" != 404 ]]; then
    echo "dev-$code: release lookup answered ${status:-nothing}; tag kept"
  elif tag_exists "$code"; then
    gh api -X DELETE "repos/$REPO/git/refs/tags/dev-$code" --silent
    echo "tag dev-$code deleted"
  fi
}

case "$CMD" in
  reserve) reserve ;;
  publish) publish "$@" ;;
  prune) prune "$@" ;;
  unreserve) unreserve "$@" ;;
  *) usage ;;
esac
