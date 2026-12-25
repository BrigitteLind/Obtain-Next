#!/usr/bin/env bash
# 运行单元测试 + 构建正式签名 Release，并复制到仓库上一级目录。
# 签名来源：仓库根目录 keystore.properties（已被 .gitignore 忽略）或已导出的 OBTAINX_* 环境变量。
# 版本：每次运行都会先在 Git 标签账本分配下一个 v4.<N> / versionCode，并让 Gradle 使用同一编号；
#       若显式设置 OBTAINX_RELEASE_TAG（复现某次已分配版本），则只解析该标签，不分配新编号。
#       详见 docs/RELEASE.md「Release 自动版本」。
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

# 版本必须在构建前分配并生效。allocate 会原子创建新的 v4.<N> 本地标签：
# 本地标签创建后，该编号在当前克隆内被占用；本地失败重试会跳号（不复用）。
# 只有标签成功推送至共享远端后才保证永久消耗；push 失败（远端未创建标签）时可重新分配。
if [[ -n "${OBTAINX_RELEASE_TAG:-}" ]]; then
  version_meta="$(bash scripts/release-version.sh resolve --tag "$OBTAINX_RELEASE_TAG")"
else
  version_meta="$(bash scripts/release-version.sh allocate --trigger build-release.sh)"
  OBTAINX_RELEASE_TAG="$(printf '%s\n' "$version_meta" | sed -n 's/^versionTag=//p')"
  export OBTAINX_RELEASE_TAG
fi
version="$(printf '%s\n' "$version_meta" | sed -n 's/^versionName=//p')"
version_code="$(printf '%s\n' "$version_meta" | sed -n 's/^versionCode=//p')"
if [[ -z "$version" || -z "$version_code" || -z "${OBTAINX_RELEASE_TAG:-}" ]]; then
  echo "无法解析 Release 版本元数据：$version_meta" >&2
  exit 1
fi
echo "本次 Release 版本: $version (versionCode $version_code, tag $OBTAINX_RELEASE_TAG)"

./gradlew :app:testDebugUnitTest :app:assembleRelease --console=plain

# 确认实际产物元数据就是本次分配的版本，而不是 build.gradle.kts 的 Debug 固定值。
metadata="app/build/outputs/apk/release/output-metadata.json"
built_version="$(grep -oE '"versionName": "[^"]+"' "$metadata" | head -1 | cut -d'"' -f4)"
built_code="$(grep -oE '"versionCode": [0-9]+' "$metadata" | head -1 | grep -oE '[0-9]+$')"
if [[ "$built_version" != "$version" || "$built_code" != "$version_code" ]]; then
  echo "产物版本（${built_version:-?} / ${built_code:-?}）与分配的 Release 版本（$version / $version_code）不一致，已中止。" >&2
  exit 1
fi

out="../Obtain-Next-${version}-arm64-v8a-release.apk"
cp app/build/outputs/apk/release/app-release.apk "$out"
echo "已生成正式签名包: $out"
shasum -a 256 "$out"
echo "版本标签 $OBTAINX_RELEASE_TAG 仅在本地；验收通过后运行 git push origin $OBTAINX_RELEASE_TAG 发布（推送即触发 Release workflow）。"

if command -v apksigner >/dev/null 2>&1; then
  apksigner verify --verbose --print-certs "$out"
elif [[ -x "$ANDROID_HOME/build-tools/37.0.0/apksigner" ]]; then
  "$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --verbose --print-certs "$out"
fi
