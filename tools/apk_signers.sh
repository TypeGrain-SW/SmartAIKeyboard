#!/usr/bin/env bash
# Prints the SHA-256 of every certificate an APK is signed with, one per line, lower case, without repeats.
# Usage: bash tools/apk_signers.sh <apk>   (needs $ANDROID_HOME, or the tool itself in $APKSIGNER)
#
# apksigner has worded these lines in two ways (#904): "Signer #1 certificate SHA-256 digest: ..." up to
# build-tools 36, "V2 Signer: certificate SHA-256 digest: ..." in 38. So every line with a certificate's
# SHA-256 counts, whatever stands before it: a signer in a wording not seen yet makes one more line here,
# and the callers, which want exactly one known signer, then refuse the APK.
set -euo pipefail
apksigner=${APKSIGNER:-$(ls -d "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -n 1)}
certs=$("$apksigner" verify --print-certs "$1")
sed -n 's/^.*certificate SHA-256 digest: *//p' <<< "$certs" | tr -d ': \r' | tr 'A-F' 'a-f' | sort -u
