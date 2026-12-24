#!/usr/bin/env bash
# 运行单元测试 + 构建正式签名 Release，并复制到仓库上一级目录。
# 签名来源：仓库根目录 keystore.properties（已被 .gitignore 忽略）或已导出的 OBTAINX_* 环境变量。
# 用法: ./scripts/build-release.sh
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ -f keystore.properties ]]; then
  set -a
  # shellcheck disable=SC1091
  . ./keystore.properties
  set +a
  export OBTAINX_STORE_FILE="${OBTAINX_STORE_FILE:-$PWD/${storeFile:?keystore.properties 缺少 storeFile}}"
  export OBTAINX_STORE_PASSWORD="${OBTAINX_STORE_PASSWORD:-${storePassword:?keystore.properties 缺少 storePassword}}"
  export OBTAINX_KEY_ALIAS="${OBTAINX_KEY_ALIAS:-${keyAlias:?keystore.properties 缺少 keyAlias}}"
  export OBTAINX_KEY_PASSWORD="${OBTAINX_KEY_PASSWORD:-${keyPassword:?keystore.properties 缺少 keyPassword}}"
fi

for v in OBTAINX_STORE_FILE OBTAINX_STORE_PASSWORD OBTAINX_KEY_ALIAS OBTAINX_KEY_PASSWORD; do
  if [[ -z "${!v:-}" ]]; then
    echo "缺少签名变量 $v：请在仓库根目录放置 keystore.properties，或先导出 OBTAINX_* 环境变量。" >&2
    exit 1
  fi
done

export JAVA_HOME="${JAVA_HOME:-$HOME/Documents/workbuddy/tools/jdk-21.0.13.1+2/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Documents/workbuddy/tools/sdk}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
export PATH="$JAVA_HOME/bin:$PATH"

./gradlew :app:testDebugUnitTest :app:assembleRelease --console=plain

version="$(grep -oE 'versionName = "[^"]+"' app/build.gradle.kts | head -1 | cut -d'"' -f2)"
out="../ObtainX-Miuix-${version}-arm64-v8a-release.apk"
cp app/build/outputs/apk/release/app-release.apk "$out"
echo "已生成正式签名包: $out"
shasum -a 256 "$out"

if command -v apksigner >/dev/null 2>&1; then
  apksigner verify --verbose --print-certs "$out"
elif [[ -x "$ANDROID_HOME/build-tools/37.0.0/apksigner" ]]; then
  "$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --verbose --print-certs "$out"
fi
