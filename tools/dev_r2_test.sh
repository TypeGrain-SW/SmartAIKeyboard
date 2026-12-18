#!/usr/bin/env bash
# Runs tools/dev_r2.sh against a fake `aws` that keeps objects in a temp folder (#565), so a slip in
# the script fails CI (.github/workflows/ci.yml) instead of the dev build after a merge.
#   bash tools/dev_r2_test.sh
# Needs bash, jq, sha256sum and GNU stat, as dev_r2.sh does.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/bin" "$tmp/store"

# The fake: put-object copies --body to the store under --key, head-object prints its size,
# get-object copies it to the last argument or fails when there is none.
cat > "$tmp/bin/aws" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
op= key= body= out=
args=("$@")
for ((i = 0; i < ${#args[@]}; i++)); do
  case ${args[i]} in
    put-object|head-object|get-object) op=${args[i]} ;;
    --key) key=${args[i + 1]} ;;
    --body) body=${args[i + 1]} ;;
  esac
done
out=${args[${#args[@]} - 1]}
file="$FAKE_STORE/$key"
case $op in
  put-object) mkdir -p "$(dirname "$file")"; cp "$body" "$file" ;;
  head-object) [[ -f "$file" ]] || exit 254; stat -c %s "$file" ;;
  get-object) [[ -f "$file" ]] || exit 254; cp "$file" "$out" ;;
  *) echo "fake aws: unexpected call: $*" >&2; exit 2 ;;
esac
EOF
chmod +x "$tmp/bin/aws"

export PATH="$tmp/bin:$PATH" FAKE_STORE="$tmp/store" CLOUDFLARE_ACCOUNT_ID=test GITHUB_SHA=0123abc
printf 'not really an apk' > "$tmp/app.apk"

fail() { echo "FAIL: $*" >&2; exit 1; }
publish() { DEV_PACKAGE=$1 bash "$here/dev_r2.sh" "$tmp/app.apk" "$2" "dev-$2" notes > /dev/null; }
latest_code() { jq -r .versionCode "$tmp/store/$1"; }

# A new-id build writes its APK, its checksum and the new id's latest file.
publish com.typegrain.keyboard 120
for key in dev/120.apk dev/120.apk.sha256 dev/latest-com.typegrain.keyboard.json; do
  [[ -f "$tmp/store/$key" ]] || fail "$key was not written"
done
[[ ! -f "$tmp/store/dev/latest.json" ]] || fail "a new-id build wrote the old id's dev/latest.json"
[[ $(latest_code dev/latest-com.typegrain.keyboard.json) == 120 ]] || fail "latest does not name 120"
[[ $(jq -r .package "$tmp/store/dev/latest-com.typegrain.keyboard.json") == com.typegrain.keyboard ]] \
  || fail "latest names the wrong package"
[[ $(jq -r .url "$tmp/store/dev/latest-com.typegrain.keyboard.json") == /v1/dev/120.apk ]] || fail "wrong url"

# The old id keeps dev/latest.json.
publish com.github.dm17ryk.smartaikeyboard 121
[[ $(latest_code dev/latest.json) == 121 ]] || fail "old id: dev/latest.json does not name 121"

# A lower build never moves the latest file back.
publish com.typegrain.keyboard 119
[[ $(latest_code dev/latest-com.typegrain.keyboard.json) == 120 ]] || fail "a lower build moved latest back"
[[ -f "$tmp/store/dev/119.apk" ]] || fail "the lower build's APK was not written"

# Without an application id, the script stops with its message.
if msg=$(env -u DEV_PACKAGE bash "$here/dev_r2.sh" "$tmp/app.apk" 122 dev-122 2>&1); then
  fail "ran without DEV_PACKAGE"
fi
[[ $msg == *"DEV_PACKAGE is not set"* ]] || fail "no DEV_PACKAGE message: $msg"

echo "dev_r2.sh: all checks passed"
