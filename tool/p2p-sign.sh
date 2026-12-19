#!/usr/bin/env bash
set -euo pipefail
: "${P2P_SIGNING_BUNDLE:?Missing signing secret}" "${GITHUB_RUN_NUMBER:?}" "${ANDROID_HOME:?}"
trap 'echo "::error::P2P signing check failed at line $LINENO"' ERR
umask 077
keydir=$(mktemp -d)
trap 'rm -rf "$keydir"' EXIT
printf '%s\n' "${P2P_SIGNING_BUNDLE%%:*}" > "$keydir/pass"
printf '%s' "${P2P_SIGNING_BUNDLE#*:}" | tr -d '[:space:]' | base64 -d > "$keydir/key.p12"
unset P2P_SIGNING_BUNDLE
expected=dae0231f57b4c5a03d7381e855033b8bb12ce8c8c672c449a6052162c0fc29b9
keytool -exportcert -keystore "$keydir/key.p12" -alias p2p -storepass:file "$keydir/pass" > "$keydir/key.der"
echo "$expected  $keydir/key.der" | sha256sum -c -
if [[ ${1:-} == --check-key ]]; then exit 0; fi
tools=$(find "$ANDROID_HOME/build-tools" -name apksigner -type f | sort -V | tail -1)
test -x "$tools"
inputs=(dist/*arm64*.apk)
[[ ${#inputs[@]} == 1 && -f "${inputs[0]}" ]]
mkdir -p p2p-output
apk="p2p-output/FlClash-P2P-arm64-$GITHUB_RUN_NUMBER.apk"
"$tools" sign --ks "$keydir/key.p12" --ks-key-alias p2p --ks-pass "file:$keydir/pass" \
  --v4-signing-enabled false --out "$apk" "${inputs[0]}"
"$tools" verify --verbose --print-certs-pem "$apk" > "$keydir/certs"
[[ $(grep -c 'BEGIN CERTIFICATE' "$keydir/certs") == 1 ]]
openssl x509 -in "$keydir/certs" -outform DER -out "$keydir/apk.der"
cmp "$keydir/key.der" "$keydir/apk.der"
sha256sum "$keydir/apk.der"
"$(dirname "$tools")/aapt" dump badging "$apk" > "$keydir/badging"
grep -F "package: name='com.follow.clash.dev'" "$keydir/badging"
grep -F "native-code: 'arm64-v8a'" "$keydir/badging"
(cd p2p-output && sha256sum ./*.apk | tee SHA256SUMS)
