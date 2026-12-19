#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?}" "${FLUTTER_ROOT:?}" "${GITHUB_RUN_NUMBER:?}"
test ! -e android/app/keystore.jks
bundle=concord/assets/ca-certificates.crt
curl -fsSL --retry 3 -o "$bundle" https://curl.se/ca/cacert-2026-09-25.pem
echo "a41b5d356aea97a529fe27e0f7316d2f9d946d75927476cf9cf1b90637d00505  $bundle" | sha256sum -c -
sed -i 's/>FlClash</>FlClash P2P CI</' android/common/src/main/res/values/strings.xml
sed -i -E "s/^version: (.*)[+][0-9]+$/version: \\1+$((2026110401 + GITHUB_RUN_NUMBER))/" pubspec.yaml
flutter pub get
dart tool/package.dart android --arch arm64 --env pre
(cd android && bash gradlew :service:testDebugUnitTest --tests 'com.follow.clash.service.tailnet.ProbePolicyTest' -Ptarget-platform=android-arm64)
