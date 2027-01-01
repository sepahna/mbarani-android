#!/usr/bin/env bash
set -euo pipefail

sdkmanager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
"$sdkmanager" --install 'platforms;android-37.0' 'build-tools;36.0.0' 'build-tools;37.0.0' 'ndk;30.0.16248370'
export NDK_HOME="$ANDROID_HOME/ndk/30.0.16248370"

echo '2efdf731b1ed624eb1cb0d5a4d0aa95c0672e89f9702226d1ba2dc90308630b6  ci/deps/libv2ray.aar' | sha256sum --check
NDK_DEBUG=0 bash ./compile-hevtun.sh
mkdir -p V2rayNG/app/libs
cp ci/deps/libv2ray.aar V2rayNG/app/libs/
cp -a libs/. V2rayNG/app/libs/
