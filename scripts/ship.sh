#!/usr/bin/env bash
# 一键提交并推送当前分支。
# 用法: ./scripts/ship.sh "feat: 修改说明" [tag]
set -euo pipefail
cd "$(dirname "$0")/.."

msg="${1:-}"
tag="${2:-}"
if [[ -z "$msg" ]]; then
  echo "用法: $0 \"提交说明\" [tag]" >&2
  exit 1
fi

if ! git remote get-url origin >/dev/null 2>&1; then
  echo "尚未配置 origin 远程仓库，请先执行：git remote add origin <仓库地址>" >&2
  exit 1
fi

git add -A

# 防呆：签名密钥、口令、本机配置和构建产物绝不入库
if git diff --cached --name-only | grep -Eq '(^|/)(signing/|keystore\.properties$|local\.properties$|\.env[^/]*$|.*\.(jks|keystore|p12|pfx|apk|aab)$)'; then
  echo "检测到暂存区包含签名/本机配置/构建产物，已中止。请检查 git status。" >&2
  exit 1
fi

if git diff --cached --quiet; then
  echo "没有可提交的改动。"
else
  git commit -m "$msg"
fi

branch="$(git rev-parse --abbrev-ref HEAD)"
git push -u origin "$branch"

if [[ -n "$tag" ]]; then
  git tag -a "$tag" -m "$msg"
  git push origin "$tag"
fi
