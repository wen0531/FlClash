#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?}" "${FLUTTER_ROOT:?}" "${GITHUB_RUN_NUMBER:?}"
test ! -e android/app/keystore.jks
if [[ -n "${P2P_DEBUG_KEYSTORE:-}" ]]; then
  mkdir -p "$HOME/.android"
  (umask 077; printf '%s' "$P2P_DEBUG_KEYSTORE" | base64 -d > "$HOME/.android/debug.keystore")
else
  echo '::warning::Temporary debug certificate. A future build may require a fresh install.'
fi
unset P2P_DEBUG_KEYSTORE
bundle=concord/assets/ca-certificates.crt
curl -fsSL --retry 3 -o "$bundle" https://curl.se/ca/cacert-2026-09-25.pem
echo "a41b5d356aea97a529fe27e0f7316d2f9d946d75927476cf9cf1b90637d00505  $bundle" | sha256sum -c -
sed -i 's/>FlClash</>FlClash P2P CI</' android/common/src/main/res/values/strings.xml
sed -i -E "s/^version: (.*)[+][0-9]+$/version: \\1+$((2026110401 + GITHUB_RUN_NUMBER))/" pubspec.yaml
flutter pub get
dart tool/package.dart android --arch arm64 --env pre
(cd android && bash gradlew :service:testDebugUnitTest --tests 'com.follow.clash.service.tailnet.ProbePolicyTest' -Ptarget-platform=android-arm64)
tools=$(find "$ANDROID_HOME/build-tools" -name apksigner -type f | sort -V | tail -1)
test -x "$tools"
mkdir -p p2p-output
apk="p2p-output/FlClash-P2P-arm64-$GITHUB_RUN_NUMBER.apk"
cp dist/*arm64*.apk "$apk"
"$tools" verify --verbose --print-certs "$apk"
"$(dirname "$tools")/aapt" dump badging "$apk" > p2p-output/badging.txt
grep -F "package: name='com.follow.clash.dev'" p2p-output/badging.txt
grep -F "native-code: 'arm64-v8a'" p2p-output/badging.txt
(cd p2p-output && sha256sum ./*.apk | tee SHA256SUMS)
