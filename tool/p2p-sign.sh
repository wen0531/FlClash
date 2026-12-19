#!/usr/bin/env bash
set -euo pipefail
: "${P2P_SIGNING_BUNDLE:?Missing signing secret}" "${GITHUB_RUN_NUMBER:?}" "${ANDROID_HOME:?}"
umask 077
keydir=$(mktemp -d)
trap 'rm -rf "$keydir"' EXIT
printf '%s\n' "${P2P_SIGNING_BUNDLE%%:*}" > "$keydir/pass"
printf '%s' "${P2P_SIGNING_BUNDLE#*:}" | tr -d '[:space:]' | base64 -d > "$keydir/key.p12"
unset P2P_SIGNING_BUNDLE
expected=dae0231f57b4c5a03d7381e855033b8bb12ce8c8c672c449a6052162c0fc29b9
tools=$(find "$ANDROID_HOME/build-tools" -name apksigner -type f | sort -V | tail -1)
test -x "$tools"
inputs=(dist/*arm64*.apk)
[[ ${#inputs[@]} == 1 && -f "${inputs[0]}" ]]
mkdir -p p2p-output
apk="p2p-output/FlClash-P2P-arm64-$GITHUB_RUN_NUMBER.apk"
"$tools" sign --ks "$keydir/key.p12" --ks-key-alias p2p --ks-pass "file:$keydir/pass" \
  --v4-signing-enabled false --out "$apk" "${inputs[0]}"
"$tools" verify --verbose --print-certs "$apk" > "$keydir/certs"
grep -Fx "Signer #1 certificate SHA-256 digest: $expected" "$keydir/certs"
grep -Fx 'Number of signers: 1' "$keydir/certs"
"$(dirname "$tools")/aapt" dump badging "$apk" > "$keydir/badging"
grep -F "package: name='com.follow.clash.dev'" "$keydir/badging"
grep -F "native-code: 'arm64-v8a'" "$keydir/badging"
(cd p2p-output && sha256sum ./*.apk | tee SHA256SUMS)
