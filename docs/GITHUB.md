# GitHub 提交与日常协作指南

本文档面向本机维护者，说明如何把本仓库首次推送到 GitHub，以及以后每次修改如何提交、打标签和发布。

## 0. 仓库与安全边界

- 仓库根目录：`ObtainX-Miuix-23701-source/`，主分支 `main`。
- 以下内容已被 `.gitignore` 忽略，**永远不要入库**：
  - `signing/`、`*.jks`、`*.keystore`、`*.p12`、`*.pfx`
  - `keystore.properties`、`local.properties`、`.env*`
  - `.gradle*/`、`build/`、`*.apk`、`*.aab`
- 提交前可用以下命令确认敏感文件没有被跟踪：

```bash
git ls-files | grep -Ei 'signing/|\.jks$|keystore\.properties|local\.properties|\.env' || echo "clean"
```

- `scripts/ship.sh` 会在提交前再次检查暂存区，发现签名/本机配置/APK 会自动中止。

## 1. 首次推送到 GitHub

### 1.1 在 GitHub 创建空仓库

打开 <https://github.com/new>：

- Repository name 例如 `ObtainX-Miuix`
- 选择 Public 或 Private
- **不要**勾选 “Add a README file”“Add .gitignore”“Choose a license”（避免和本地首次推送冲突）
- 点击 Create repository

### 1.2 配置 SSH（推荐，只需做一次）

```bash
# 如果已有 ~/.ssh/id_ed25519 可跳过生成
ssh-keygen -t ed25519 -C "fxxkblizzard@outlook.com"
pbcopy < ~/.ssh/id_ed25519.pub   # 然后粘贴到 GitHub → Settings → SSH and GPG keys → New SSH key
ssh -T git@github.com            # 看到 "successfully authenticated" 即可
```

### 1.3 关联远程并首次提交推送

```bash
cd ~/Documents/deepseek-harness/progarmmer/ObtainX-Miuix-23701-source

# 关联远程（换成你的 GitHub 用户名和仓库名）
git remote add origin git@github.com:<你的用户名>/ObtainX-Miuix.git
git remote -v

# 检查将要提交的内容（应为 39 项 v3 改动 + scripts/ + docs/GITHUB.md）
git status --short

# 提交并推送
git add -A
git commit -m "feat: ObtainX-Miuix v3（去 Monet、Shizuku/第三方安装器、主页排序）"
git tag -a v3 -m "ObtainX-Miuix v3"
git push -u origin main
git push origin v3
```

推送后打开仓库页面确认：

- 源码、`docs/`、`scripts/` 正常显示
- 仓库里**没有** `signing/`、`keystore.properties`、`local.properties`、APK 文件
-  Releases 页面出现 `v3` 标签

## 2. 以后每次修改怎么提交

```bash
cd ~/Documents/deepseek-harness/progarmmer/ObtainX-Miuix-23701-source

git status                 # 看改了什么
git diff                   # 看具体内容
./scripts/ship.sh "fix: 修复某个问题"        # 自动 add -A → commit → push
./scripts/ship.sh "feat: 新功能" v4          # 顺便打标签 v4 并推送标签
```

只提交不推送时用标准 Git 命令：

```bash
git add -A
git commit -m "fix: 修复某个问题"
git push
```

提交说明建议使用前缀：`feat:` 新功能、`fix:` 修复、`docs:` 文档、`refactor:` 重构、`chore:` 杂项。

## 3. 构建正式签名包

签名配置已放在仓库根目录 `keystore.properties`（已被 `.gitignore` 忽略，仅本机存在）：

```bash
./scripts/build-release.sh
```

脚本会：

1. 读取 `keystore.properties` 并注入 `OBTAINX_*` 环境变量；
2. 执行 `:app:testDebugUnitTest :app:assembleRelease`；
3. 把签名包复制到仓库上一级目录 `ObtainX-Miuix-<版本>-arm64-v8a-release.apk`；
4. 用 `apksigner verify --print-certs` 验证签名。

> 如果换了机器，把 `signing/obtainx-release.jks` 和 `keystore.properties` 从安全备份恢复到仓库根目录即可；不要提交它们。

## 4. 从 GitHub 克隆到新机器

```bash
git clone git@github.com:<你的用户名>/ObtainX-Miuix.git
cd ObtainX-Miuix
# 恢复签名文件（从安全备份，不要从仓库拉取）
mkdir -p signing && cp /安全备份/obtainx-release.jks signing/
cp /安全备份/keystore.properties ./
```

## 5. 常见问题

- `remote origin already exists`：`git remote set-url origin <新地址>`
- 推送被拒（non-fast-forward）：先 `git pull --rebase origin main` 再 `git push`
- `Permission denied (publickey)`：重新检查 SSH 公钥是否已添加到 GitHub，或改用 HTTPS + Personal Access Token
- 不确定远程分支：`git branch -vv`、`git remote -v`
- 想撤销最近一次提交但保留改动：`git reset --soft HEAD~1`
