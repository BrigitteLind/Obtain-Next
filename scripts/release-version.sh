#!/usr/bin/env bash
# Obtain-Next Release 版本分配器：以 Git 标签作为只追加的版本账本。
# 不修改源码、不提交、不推送、不改写/删除任何已有标签。约定见 docs/RELEASE.md。
#
# 用法:
#   scripts/release-version.sh allocate [--trigger <name>]
#   scripts/release-version.sh resolve --tag <v4.N>
#
# stdout（逐行 key=value）:
#   versionName=v4.2
#   versionCode=30002
#   versionTag=v4.2
#
# 规则（v4 版本线）:
#   - 序号 seq>=1：versionName=v4.<seq>，versionCode=30000+seq。
#   - 遗留 v4（30001）与引入自动版本前的标签 v4.1 只占基线序号 1。
#   - allocate 取本地与 origin 已获取标签的最大序号 +1，用 `git tag -a` 原子创建；
#     多个构建/进程/克隆争抢同一编号时，失败者检测到已存在后顺延重试，绝不复用。
#   - 本地标签创建后，该编号在当前克隆内被占用；本地失败重试会跳号。只有标签成功推送至共享远端后才保证永久消耗。
set -euo pipefail

readonly CODE_BASE=30000
readonly BASELINE_SEQ=1
readonly TAG_PREFIX="v4"
readonly MAX_ATTEMPTS=1000
readonly MAX_LOCK_RETRIES=40

die() { printf 'release-version: %s\n' "$*" >&2; exit 1; }
warn() { printf 'release-version: %s\n' "$*" >&2; }

usage() {
  cat >&2 <<'EOF'
用法:
  scripts/release-version.sh allocate [--trigger <name>]
      从标签账本分配下一个版本，原子创建 v4.<N> 标签并输出元数据。
  scripts/release-version.sh resolve --tag <v4.N>
      解析已存在的分配标签（CI / 重跑用），不分配、不修改任何引用。
EOF
}

cd "$(dirname "$0")/.." || exit 1
git rev-parse --is-inside-work-tree >/dev/null 2>&1 || die "必须在 Obtain-Next Git 仓库内运行"

# v4.<N>（N>=1）→ 序号；遗留 v4 仅作为账本地板（seq=1）。
tag_seq() {
  local tag="$1"
  if [[ "$tag" == "$TAG_PREFIX" ]]; then
    printf '%s\n' "$BASELINE_SEQ"
    return 0
  fi
  if [[ "$tag" =~ ^v4\.([1-9][0-9]*)$ ]]; then
    printf '%s\n' "$((10#${BASH_REMATCH[1]}))"
    return 0
  fi
  return 1
}

emit() {
  local seq="$1"
  printf 'versionName=%s.%s\n' "$TAG_PREFIX" "$seq"
  printf 'versionCode=%s\n' "$((CODE_BASE + seq))"
  printf 'versionTag=%s.%s\n' "$TAG_PREFIX" "$seq"
}

# 尽力同步远程标签：同一仓库多机/多克隆协作时能看见别人已推送的分配。
# 离线或无权限时只警告，继续使用本地账本（不阻塞本地构建）。
refresh_remote_tags() {
  if [[ "${OBTAINX_RELEASE_SKIP_FETCH:-0}" == "1" ]]; then
    return 0
  fi
  if ! git remote get-url origin >/dev/null 2>&1; then
    return 0
  fi
  local fetch_out
  if fetch_out="$(GIT_TERMINAL_PROMPT=0 GIT_ASKPASS=/usr/bin/false \
      git -c core.sshCommand='ssh -o BatchMode=yes -o ConnectTimeout=8' \
          -c credential.interactive=never \
          fetch --tags --quiet origin 2>&1)"; then
    return 0
  fi
  warn "无法从 origin 刷新标签（离线或无权限），仅按本地标签继续：${fetch_out:-unknown error}"
}

max_local_seq() {
  local max="$BASELINE_SEQ" tag seq
  while IFS= read -r tag; do
    [[ -n "$tag" ]] || continue
    if seq="$(tag_seq "$tag")"; then
      if ((seq > max)); then max="$seq"; fi
    fi
  done < <(git tag --list)
  printf '%s\n' "$max"
}

cmd_allocate() {
  local trigger="gradle"
  while (($# > 0)); do
    case "$1" in
      --trigger)
        (($# >= 2)) || die "--trigger 需要一个值"
        trigger="$2"
        shift 2
        ;;
      *) usage; die "未知参数: $1" ;;
    esac
  done
  [[ -n "$trigger" ]] || die "--trigger 不能为空"

  refresh_remote_tags
  local seq max name message attempt lock_retries tagger_name tagger_email err
  max="$(max_local_seq)"
  seq=$((max + 1))
  ((seq >= 2)) || seq=2
  tagger_name="$(git config user.name 2>/dev/null || true)"
  tagger_email="$(git config user.email 2>/dev/null || true)"
  tagger_name="${tagger_name:-Obtain-Next Release Allocator}"
  tagger_email="${tagger_email:-obtain-next-release@localhost}"

  attempt=0
  lock_retries=0
  while :; do
    attempt=$((attempt + 1))
    if ((attempt > MAX_ATTEMPTS)); then
      die "连续 $MAX_ATTEMPTS 次无法创建版本标签，放弃分配（请检查 Git 仓库状态）"
    fi
    name="${TAG_PREFIX}.${seq}"
    if git rev-parse -q --verify "refs/tags/${name}" >/dev/null 2>&1; then
      # 并发进程已经占用了该编号：顺延，绝不覆盖/复用。
      seq=$((seq + 1))
      continue
    fi
    message="$(printf 'Obtain-Next release allocation\n\nversionName=%s.%s\nversionCode=%s\nversionTag=%s.%s\ntrigger=%s\n' \
      "$TAG_PREFIX" "$seq" "$((CODE_BASE + seq))" "$TAG_PREFIX" "$seq" "$trigger")"
    if err="$(git -c user.name="$tagger_name" -c user.email="$tagger_email" \
        tag -a "$name" -m "$message" HEAD 2>&1)"; then
      emit "$seq"
      return 0
    fi
    if git rev-parse -q --verify "refs/tags/${name}" >/dev/null 2>&1; then
      # 与另一进程/另一 clone 竞争失败：该编号已被占用，顺延重试。
      seq=$((seq + 1))
      continue
    fi
    case "$err" in
      *lock*|*Lock*)
        # 另一个 git 进程正在写引用（瞬时锁竞争）：稍等后重试同一序号。
        lock_retries=$((lock_retries + 1))
        if ((lock_retries > MAX_LOCK_RETRIES)); then
          die "版本标签引用锁持续被占用，无法创建 ${name}：${err}"
        fi
        sleep 0.25
        continue
        ;;
    esac
    die "无法创建版本标签 ${name}：${err:-git tag failed}"
  done
}

cmd_resolve() {
  local tag=""
  while (($# > 0)); do
    case "$1" in
      --tag)
        (($# >= 2)) || die "--tag 需要一个值"
        tag="$2"
        shift 2
        ;;
      *) usage; die "未知参数: $1" ;;
    esac
  done
  if [[ -z "$tag" ]]; then
    usage
    die "resolve 需要 --tag <v4.N>"
  fi
  if [[ ! "$tag" =~ ^v4\.[1-9][0-9]*$ ]]; then
    die "不支持的发布标签：${tag}（只支持自动分配格式 v4.<N>，N>=1；遗留 v4 不参与 CI 自动发布）"
  fi
  if ! git rev-parse -q --verify "refs/tags/${tag}" >/dev/null 2>&1; then
    refresh_remote_tags
  fi
  if ! git rev-parse -q --verify "refs/tags/${tag}" >/dev/null 2>&1; then
    die "仓库中不存在标签 ${tag}；CI 请使用 fetch-depth: 0，本地请先 git fetch --tags origin"
  fi
  local seq
  seq="$(tag_seq "$tag")"
  emit "$seq"
}

main() {
  local command="${1:-}"
  if (($# > 0)); then shift; fi
  case "$command" in
    allocate) cmd_allocate "$@" ;;
    resolve) cmd_resolve "$@" ;;
    -h|--help|help) usage; exit 0 ;;
    "") usage; exit 2 ;;
    *) usage; die "未知子命令: $command" ;;
  esac
}

main "$@"
