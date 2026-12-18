#!/usr/bin/env bash
# Puts a dev build in the crash relay's R2 bucket (#338), where Debug mode finds it without a token
# (GET /v1/dev/latest, server/crash-relay/src/dev-relay.js). Used by .github/workflows/dev-build.yml.
#
#   dev_r2.sh APK VERSION_CODE VERSION_NAME NOTES
#
# Writes dev/<code>.apk, then dev/<code>.apk.sha256, then the APK's id's latest file last, so it never
# names an APK that is not there yet; it is left alone when it already names a higher build.
# One latest file per application id (#456, server/crash-relay/src/dev-relay.js): dev/latest.json for
# the old id, which installs made before the move read, dev/latest-<id>.json for any other.
# Through R2's S3 API (aws s3api), with an R2 token that has Object Read & Write on the bucket only:
#   AWS_ACCESS_KEY_ID, AWS_SECRET_ACCESS_KEY  the token's keys
#   CLOUDFLARE_ACCOUNT_ID                     the account (its S3 endpoint)
#   DEV_PACKAGE                               the APK's application id (aapt2 dump badging)
#   DEV_BUCKET                                the bucket, typegrain-dev by default
set -euo pipefail

usage() { sed -n '2,16p' "$0" >&2; exit 2; }
[[ $# -ge 3 ]] || usage
apk=$1 code=$2 name=$3 notes=${4-}
# Numbers only, without leading zeros: the relay serves no other name (dev-relay.js CODE).
[[ "$code" =~ ^[1-9][0-9]{0,9}$ ]] || { echo "not a versionCode: $code" >&2; exit 2; }
[[ -f "$apk" ]] || { echo "no APK at $apk" >&2; exit 2; }
# No quote characters in this message: an unquoted ${...:?word} would start a quoted string there
# and swallow the lines below it (#565).
package=${DEV_PACKAGE:?DEV_PACKAGE is not set: the application id of the APK}
# The relay serves only such ids (dev-relay.js APP_ID).
[[ "$package" =~ ^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$ ]] || { echo "not an application id: $package" >&2; exit 2; }
# The old id (app/build.gradle.kts oldAppId) keeps the slot its installs read.
if [[ "$package" == com.github.dm17ryk.smartaikeyboard ]]; then latest_key=dev/latest.json; else latest_key="dev/latest-$package.json"; fi
command -v aws >/dev/null || { echo "the aws CLI is not installed" >&2; exit 1; }

bucket=${DEV_BUCKET:-typegrain-dev}
endpoint="https://${CLOUDFLARE_ACCOUNT_ID:?CLOUDFLARE_ACCOUNT_ID is not set}.r2.cloudflarestorage.com"
# R2's region is "auto"; checksums only where an operation needs one.
export AWS_DEFAULT_REGION=auto AWS_REQUEST_CHECKSUM_CALCULATION=when_required AWS_RESPONSE_CHECKSUM_VALIDATION=when_required
s3() { aws s3api --endpoint-url "$endpoint" "$@"; }

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

sum=$(sha256sum "$apk" | awk '{ print $1 }')
size=$(stat -c %s "$apk")
printf '%s  %s\n' "$sum" "$code.apk" > "$work/apk.sha256"
jq -n --argjson versionCode "$code" --arg versionName "$name" --arg commit "${GITHUB_SHA:-$(git rev-parse HEAD)}" \
  --arg notes "$notes" --arg sha256 "$sum" --argjson size "$size" --arg url "/v1/dev/$code.apk" --arg package "$package" \
  '{versionCode: $versionCode, versionName: $versionName, commit: $commit, notes: $notes, sha256: $sha256, size: $size, url: $url, package: $package}' \
  > "$work/latest.json"

# put KEY FILE TYPE: one object, then a check that R2 holds all of its bytes.
put() {
  local key=$1 file=$2 type=$3 stored
  s3 put-object --bucket "$bucket" --key "$key" --body "$file" --content-type "$type" > /dev/null
  stored=$(s3 head-object --bucket "$bucket" --key "$key" --query ContentLength --output text)
  if [[ "$stored" != "$(stat -c %s "$file")" ]]; then
    echo "$key: R2 holds $stored bytes, not $(stat -c %s "$file")" >&2
    return 1
  fi
}

put "dev/$code.apk" "$apk" application/vnd.android.package-archive
put "dev/$code.apk.sha256" "$work/apk.sha256" "text/plain; charset=utf-8"

# The latest file never moves to a lower number (tools/publish_dev.sh numbers builds from the same tags).
current=0
if s3 get-object --bucket "$bucket" --key "$latest_key" "$work/current.json" > /dev/null 2>&1; then
  current=$(jq -r 'if (.versionCode | type) == "number" then .versionCode else 0 end' "$work/current.json" 2> /dev/null || echo 0)
fi
if (( current > code )); then
  echo "dev/$code.apk is in $bucket; $latest_key kept: it names the newer build $current"
else
  put "$latest_key" "$work/latest.json" "application/json; charset=utf-8"
  echo "dev/$code.apk ($package) is in $bucket and $latest_key names it ($size bytes, sha256 $sum)"
fi
