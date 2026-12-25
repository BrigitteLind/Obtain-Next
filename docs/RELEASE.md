# Obtain-Next · §11.4 实施与发布核对

> Obtain-Next v4 使用独立包名 `dev.bikram.obtainnext`，可与上游 ObtainX（`dev.bikram.obtainx`）并存。包名变化意味着 Android 将 v4 作为独立应用安装，旧应用数据不会自动迁移；跟踪列表可通过 JSON 备份导入。下方 v3 验证记录对应旧包名 `dev.bikram.obtainx`，仅作历史记录。


---

## Release 自动版本（v4 版本线，自 v4.2 起）

> 本节描述**当前**行为。当前固定基线是 `v4` / `v4.1`（两者 versionCode 都是 `30001`）；`v4.2` 起每次 Release 构建自动分配下一个版本。下方「v3 更新状态」「v3 验证记录」「23701 构建状态」等段落是历史记录，其中手工递增版本号的做法已不再适用。

### 版本来源与编号规则

| 项 | 规则 |
| --- | --- |
| 版本真源 | 仓库 Git 标签 `v4.<N>`（annotated tag，`N` 为无前导零的正整数）。标签持久化在 `.git/refs/tags` 与远端 `origin`，**不写回任何源码文件、不自动提交、不改工作树** |
| versionName | `v4.<N>`（例如标签 `v4.2` → `v4.2`） |
| versionCode | `30000 + N`（例如 `v4.2` → `30002`） |
| 地板 | 遗留标签 `v4` 与 `v4.1` 都只对应序号 1（`30001`），因此第一个自动分配是 `v4.2` / `30002`，永远高于已发布基线 |
| 标签消息 | `Obtain-Next release allocation`，并记录 `versionName=`、`versionCode=`、`versionTag=`、`trigger=`（`gradle`、`build-release.sh` 或 `github-actions:<run_id>`） |
| 其它标签 | `v2.37.0-miuix-23701`、`v3` 等不参与自动分配；`resolve` 只接受 `v4.<N>`（N≥1），遗留 `v4` 不能用于 CI/重跑解析 |

`scripts/release-version.sh` 是分配/解析的唯一入口，stdout 逐行输出 `versionName=`、`versionCode=`、`versionTag=`：

```bash
bash scripts/release-version.sh allocate --trigger manual   # 分配下一个 v4.N，并原子创建本地标签
bash scripts/release-version.sh resolve --tag v4.2          # 只解析已存在的 v4.2，不分配、不改标签
```

### 触发方式（谁在什么时候分配）

1. **直接跑 Gradle Release**：`./gradlew :app:assembleRelease`。`app/build.gradle.kts` 通过 `androidComponents.onVariants` **只对 release variant** 设置 `output.versionName` / `output.versionCode` 的 provider。AGP 在实际打包、读取产物版本时才求值 provider，因此：
   - 未设置 `OBTAINX_RELEASE_TAG`：调用 `scripts/release-version.sh allocate`，新标签在构建前创建，产物带上新版本。
   - 设置了 `OBTAINX_RELEASE_TAG=v4.N`：调用 `resolve --tag v4.N`，复用已分配编号，**不再分配**（用于 CI、重跑、复现）。
   - 同一 Gradle 调用内缓存结果，保证 `versionName` 与 `versionCode` 来自同一次分配；Gradle 在脚本失败或输出无效时直接失败，不会回退到固定版本。
   - `:app:assembleDebug`、`:app:testDebugUnitTest` 等不读取 Release 版本 provider，**不触发分配**；Debug 始终是 `defaultConfig` 中的 `v4` / `30001`。
2. **本地发布脚本**：`./scripts/build-release.sh`。先注入签名环境变量，再在运行 Gradle **之前**执行 `allocate --trigger build-release.sh`，把得到的 `versionTag` 导出为 `OBTAINX_RELEASE_TAG` 后运行 `:app:testDebugUnitTest :app:assembleRelease`；构建后核对 `app/build/outputs/apk/release/output-metadata.json` 的 `versionName`/`versionCode` 与分配值一致，才复制为 `../Obtain-Next-v4.<N>-arm64-v8a-release.apk` 并打印 SHA-256。测试或构建失败时脚本退出，但本地标签不会被删除：该编号在当前克隆内已被占用，只有标签成功推送到共享远端后才保证永久消耗。
3. **CI**：`.github/workflows/release.yml`（GitHub Actions），详见下节。

**分配时机与持久化**：版本在测试、编译、签名**之前**就已分配并写入 Git 标签（`git tag -a` 原子创建）。`allocate` 只写当前本地仓库（本地持久化）：本地测试/编译/签名失败不会回滚或删除该标签，在当前克隆内重试会得到更大的编号；但此时它尚未进入共享远端账本。`allocate` 先尽力 `git fetch --tags origin` 同步远端账本（离线、无 origin 或无权限时只在 stderr 警告并继续用本地标签）；它从不自动推送，推送由人（`git push origin v4.4`）或 CI workflow 完成。**只有推送成功、远端已持久化该标签后，编号才保证永久消耗。**

### 并发与唯一性保障

- **同一仓库多进程并发**：`git tag -a v4.N` 创建引用是原子的；失败者若检测到 `refs/tags/v4.N` 已存在，就顺延尝试 `v4.N+1`，绝不覆盖或复用。已在临时克隆中验证 8 个并发 `allocate` 得到 `v4.2`–`v4.9` 共 8 个互不相同的编号，全部成功。
- **不同克隆/机器并发**：`allocate` 先 fetch `origin` 的标签；看到别人已推送的更高编号就不会再用。若离线或 fetch 失败导致本地算出了与远端同名但不同对象的标签，推送是**非强制**的，Git 会以 tag already exists 拒绝；此时不得 `--force` 推送。处理：确认远端那个 `v4.N` 已存在后，删除本地未发布的同名标签（`git tag -d v4.N`），`git fetch --tags origin` 后重新分配，会得到更大的编号。
- **CI 并发**：workflow 使用 `concurrency: group: obtain-next-release`、`cancel-in-progress: false`，所有 Release 运行串行；分配后的标签通过 `git push origin refs/tags/v4.N` 非强制推送，撞名即失败，不覆盖。标签推送触发的运行只解析、不分配。空 `tag` 的 dispatch 在 `git push` 失败时该 step 立即失败退出，不继续测试/构建、不产出 APK；runner 的本地标签随临时 runner 销毁，远端没有记录，因此该编号**不保证消耗**，下次 dispatch 可能重新分配同一个 `v4.N`。`git push` 成功后编号才永久占用，之后本 run 的构建失败也不会释放它。
- **重复任务 / 重跑**：对同一标签重跑，`resolve` 永远返回同一 `versionName`/`versionCode`，不会产生第二个编号，也不会降低已发布包的 code。新的独立构建（未指定标签）总会拿到比当前可见（本地与已 fetch）最大标签更大的编号。
- **失败与编号消耗（以远端持久化为界）**：
  - **本地分配后失败**：本地测试、编译、签名或上传失败不会删除当前克隆中的标签；在同一克隆再次 `allocate` 会跳过它取得更大编号（允许跳号）。这是本地账本的占用，不是共享远端的永久消耗。
  - **标签已成功推送到共享远端后**：编号保证**永久消耗**。此后测试、编译、签名、上传失败或重跑都不会把该 `versionName`/`versionCode` 分配给不同内容，重跑同一标签仍复现同一版本。
  - **推送失败（远端未创建该标签）**：没有永久消耗保证，可重新分配。典型场景是空 `tag` 的 CI dispatch 在 `git push`（网络/认证/权限/保护规则）失败：workflow 在测试和构建之前退出，没有 APK/artifact；标签只存在于会被销毁的临时 runner，下一次 dispatch 可能重新得到同一个 `v4.N`。排查后重新 dispatch（留空 `tag`）即可。若推送因远端**已存在**同名标签被拒，说明该编号已被远端占用，按表格“同名标签推送被拒”处理，绝不 `--force`。

### 失败重试与发布标签对齐

```bash
# 正常本地发布：先分配新版本，再测试/构建/校验/复制；需要已配置 OBTAINX_* 签名变量
./scripts/build-release.sh

# 重跑某个已分配但未发布/未通过验证的版本：不再分配，产物与该标签对应
OBTAINX_RELEASE_TAG=v4.4 ./scripts/build-release.sh
OBTAINX_RELEASE_TAG=v4.4 ./gradlew :app:assembleRelease

# 离线（不尝试 fetch origin 标签账本）——仅本地临时使用
OBTAINX_RELEASE_SKIP_FETCH=1 ./scripts/build-release.sh

# 验收通过后发布标签（同时触发 Release workflow）
git push origin v4.4

# 由标签反查版本（CI/人工核对）
bash scripts/release-version.sh resolve --tag v4.4
```

| 情境 | 处理 |
| --- | --- |
| 本地分配后测试/编译/签名失败 | 本地标签仍在当前克隆，该克隆内已占用（重跑会得到下一个编号，跳号正常），但尚未共享、不保证永久消耗。修复后直接重跑 `./scripts/build-release.sh`；如想复现刚失败且**从未推送**的编号：`OBTAINX_RELEASE_TAG=v4.N ./scripts/build-release.sh`。该标签成功 `git push origin v4.N` 后才在共享远端永久占用。 |
| CI 空 `tag` dispatch，分配后 `git push` 标签失败（远端未创建） | workflow 在测试/构建前失败退出，无 APK/artifact；runner 本地标签随 runner 销毁，编号不保证消耗，下次 dispatch 可能重新分配同一编号。排查网络/权限等原因后重新 dispatch（留空 `tag`）即可；不要假定该编号已被占用。 |
| CI 测试/构建/校验/上传失败（标签已在远端：`push` 触发、指定 `tag`，或空 `tag` dispatch 已推送成功） | 标签已持久化，编号已消耗。直接 **Re-run jobs**：同一 tag、同一版本号，不分配新编号；也可 workflow_dispatch 填入该 `tag` 复现。需要发下一版时才用空白 `tag` 重新 dispatch，获得下一个编号。 |
| 同名标签推送被拒（离线/陈旧克隆） | 绝不 `--force`。`git fetch --tags origin` 查看远端归属；删除本地未发布的同名标签后重新分配，或使用下一个编号；远端已发布标签不删除、不移动。 |
| 已发布版本（包已分发） | 永不重用该 `versionCode` 重新打包发布；修复后用新标签的新编号发下一版。重签/重打同一标签只作验证，不作为新的公开版本。 |
| 版本号与标签对齐检查 | 标签 `v4.N` ↔ `versionName = v4.N` ↔ `versionCode = 30000+N`。用 `resolve --tag v4.N` 或直接看该标签消息核对。 |

### CI Release workflow（`.github/workflows/release.yml`）

触发方式：

| 触发 | 行为 |
| --- | --- |
| `push` 标签 `v4.*`（例如 `git push origin v4.4`） | `resolve` 该标签 → 测试 + `:app:assembleRelease` → 校验 `output-metadata.json` 与标签映射一致 → 上传 artifact `obtain-next-release-v4.N`（含 APK 与 `output-metadata.json`） |
| `workflow_dispatch`，`tag` 留空 | 在 CI 上执行 `allocate --trigger github-actions:<run_id>`，创建标签后**非强制推送** `refs/tags/v4.N`；只有推送成功（远端已持久化该标签）才继续构建同一版本，推送失败则 job 失败退出、不构建不上传，编号不保证消耗。标签由 `GITHUB_TOKEN` 推送，不会递归再次触发 workflow |
| `workflow_dispatch`，指定 `tag=v4.N` | 只 `resolve` 并构建该版本，不分配、不改标签；用于重跑/复现 |

workflow 用 `fetch-depth: 0` 检出全部标签；`concurrency` 串行化所有 Release 运行；构建前不拉签名密钥。**本 workflow 在本机离线环境未实际在 GitHub Actions 上运行过**（无远端 Actions 执行权限）；其版本解析、构建与校验命令与下方本地验证等价。工作流产生的 APK 在没有配置 `OBTAINX_*` 签名环境变量时是未签名包（`app-release-unsigned.apk`）；正式签名仍按下文「构建与签名」在受控环境注入密钥库，CI 不接触密钥库或口令。签名后的正式包应使用**同一标签同一次分配**的版本号；签名不改变版本元数据。

### 发布标签、产物与记录的对齐

- Git 标签 `v4.N` 是唯一版本凭据；GitHub Release 的 tag 应使用该 `v4.N`，标题建议 `v4.N (versionCode 30000+N)`，附件使用该标签构建且校验过 `aapt2 dump badging`（`versionName='v4.N' versionCode='30000+N'`）的签名 APK。
- 本地脚本产物名：`../Obtain-Next-v4.<N>-arm64-v8a-release.apk`；CI artifact 名：`obtain-next-release-v4.<N>`。
- `VERSION.md` 与 `docs/RELEASE.md` 的版本记录由发布者在验收后手工更新，构建与 CI 不会自动提交文档（因此构建不要求写权限、不会产生版本提交或合并冲突）。
- 验收/发布顺序：分配并本地构建 → 校验签名与版本元数据 → 真机冒烟 → 推送已有标签（不新建第二个标签）→ 创建/更新 GitHub Release 与 `VERSION.md` 记录。**先推送标签会触发 CI 构建，但不会自动创建 GitHub Release 或修改仓库文件。**

### 本地验证记录（2026-12-26）

环境：JDK 21、Android SDK Platform 37.2 / Build Tools 37.0.0、Gradle Wrapper 9.9.4；`--offline`；未配置签名变量（产出未签名 Release）。

| 验证 | 结果 |
| --- | --- |
| `./gradlew :app:assembleDebug --offline` | 成功；`app/build/outputs/apk/debug/output-metadata.json` 为 `versionCode=30001`、`versionName=v4`；构建前后标签集合相同（未分配新标签） |
| 第一次 `./gradlew :app:assembleRelease --offline`（未设 `OBTAINX_RELEASE_TAG`） | 成功；标签账本自动创建 `v4.2`；Release 元数据 `versionCode=30002`、`versionName=v4.2`；`aapt2 dump badging app-release-unsigned.apk` 输出 `versionCode='30002' versionName='v4.2'` |
| 第二次 `./gradlew :app:assembleRelease --offline` | 成功；自动创建 `v4.3`；元数据与 badging 为 `30003` / `v4.3`；证明每次 Release 构建递增且高于上一次 |
| 文档更新后的最终 `./gradlew :app:assembleRelease --offline` | 成功；自动创建 `v4.4`（标签消息 `trigger=gradle`）；`output-metadata.json` 与 `aapt2 dump badging app-release-unsigned.apk` 均为 `versionCode='30004'` / `versionName='v4.4'`；本地产出未签名包 |
| `OBTAINX_RELEASE_TAG=v4.2 ./gradlew :app:assembleRelease --offline` | 成功；元数据回到 `30002` / `v4.2`；未新增标签（复现同一分配） |
| `bash scripts/release-version.sh resolve --tag v4.2` | 输出 `versionName=v4.2`、`versionCode=30002`、`versionTag=v4.2` |
| 8 个并发 `allocate`（临时克隆，`OBTAINX_RELEASE_SKIP_FETCH=1`） | 8 个全部成功，得到 `v4.2`–`v4.9` 八个不同编号，无重复、无失败 |
| `git diff --check` | 通过（无输出） |
| GitHub Actions workflow | 本机无法实跑；YAML 已通过解析校验，步骤命令与上表本地验证等价（`[未在 Actions 实跑]`） |

---

2026-12-24｜包名 `dev.bikram.obtainx`｜版本 `v3`（30000）｜arm64-v8a｜minSdk 26

本次 Release 在 2.37.0-miuix（23701）基线上完成 v3 更新，versionCode 递增到 30000。**对外分发前仍需完成真机复测和原正式密钥的安全处置。**

## v3 更新状态

- **版本**：`versionName = "v3"`、`versionCode = 30000`（> 23701，支持覆盖安装）；`HttpClient.USER_AGENT = "ObtainX-Miuix/v3"`；关于页文案、`VERSION.md` 与 `docs/DEVELOPMENT.md` 同步。
- **去除 Monet 调色**：`Theme.kt` 移除 `AccentSeeds`、调色板/强调色标签与 Monet 主题模式，仅保留跟随系统 / 浅色 / 深色；`Settings` 删除 `paletteStyle`、`keyColorIndex`；旧偏好与旧备份中的 Monet 模式（3/4/5）加载时归一化为 0/1/2，未知值回退 0；对应字符串与设置页下拉已删除。
- **安装方式**：设置页提供四选一，默认「系统安装器」，可选「Shizuku」「第三方安装器」「Root（su）」；旧 `rootInstall=true` 迁移为 Root，未知值回退系统安装器。
  - **系统安装器**：`PackageInstaller` 会话 + 系统确认，首次需允许「安装未知应用」（`REQUEST_INSTALL_PACKAGES`）。
  - **Shizuku**：依赖 `dev.rikka.shizuku:api` / `provider` 13.1.5，声明 `moe.shizuku.manager.permission.API_V23`；需要 Shizuku 服务在运行并已授权（Sui 等仅提供 binder 的环境同样以服务可用 + 已授权为准）。设置页显示 Shizuku 状态（未安装 / 未运行 / 未授权 / 已授权）并提供安装、启动管理器与授权入口；通过 Shizuku shell 流式执行 `pm install -S <size> -r -d` **安装（仅安装，不提供静默卸载）**，安装超时 120 秒；超时、协程取消或异常时销毁远程进程、关闭 stdin/stdout/stderr 管道并限时回收等待/读写线程，安装失败有明确提示。卸载不走 Shizuku：仅 Root 可用时走 `su`，Shizuku 与其余方式均走系统 `ACTION_DELETE` 确认。
  - **第三方安装器**：候选为用户安装的、声明 `ACTION_INSTALL_PACKAGE` 或 `ACTION_VIEW`（`application/vnd.android.package-archive`）的应用，排除系统/OEM 安装器与 ObtainX 自身；可设首选或每次询问。首选包命中时直接向该包授权并启动；否则打开 `ThirdPartyChooserActivity`，用户选定后仅向所选包授权并启动。APK 副本保留在私有目录 `third_party_install/`，超过 24 小时清理（启动时及每次保留前清理）。交出后状态记为「已交接」而非安装成功，返回应用时刷新真实已装版本；全部更新遇到交接即停止本批，避免后台重复拉起安装界面。
  - **Root（su）**：仅在设备提供 `su` 时可用，不可用回退系统安装器；卸载失败或不可用时回退系统卸载。
  - **备份边界**：安装方式与首选第三方安装器属于设备级偏好，不随备份导出；导入备份不会覆盖当前设备的安装偏好，旧备份的 `rootInstall` 等字段被忽略。
- **主页列表**：新增排序功能，共五种：名称 A → Z、名称 Z → A、最近添加、最近检查、有更新优先；默认「名称 A → Z」，置顶应用在所有排序中始终排最前。排序在 ViewModel 单点计算，设置项 `sortMode` 持久化并随备份导出；旧值 `pinned_first` 迁移为 `name_asc`，未知/缺失值回退 `name_asc`。删除文件夹（分类）分组功能（管理、筛选、徽标、编辑、备份导出字段），旧备份中的 `category`/`categories` 字段导入时忽略。
- **验证记录**：见下方「v3 验证记录」。

## v3 验证记录

- **JVM 单元测试**：2026-12-24 14:41 使用 JDK 21、Android SDK（Platform 37.2 / Build Tools 37.0.0）、Gradle 9.9.4 执行 `:app:testDebugUnitTest --rerun`，**79/79 通过，0 跳过，0 失败**，共 11 个测试类：

  | 测试类 | 用例数 | 覆盖点 |
  | --- | --- | --- |
  | `AppSortingTest` | 10 | 默认名称升序、置顶始终最前、五种排序语义、`pinned_first` 与未知值迁移、`sortMode` 设置与备份往返 |
  | `AppStringsTest` | 2 | 字符串资源键与格式参数一致性 |
  | `BackgroundNotificationTest` | 4 | 后台更新通知判定 |
  | `BackupCodecTest` | 7 | 备份编码/解码、兼容段与原生段、旧 `category`/`categories` 忽略、不导出设备偏好 |
  | `InstallMethodsTest` | 17 | 四种安装方式解析与旧 `rootInstall` 迁移、Shizuku 可用性与流式安装命令/超时策略（120 秒/60 秒）与超时文案、第三方候选过滤/URI 授权/APK 保留与 24 小时边界清理（到期保留、过期删除）、备份不携带设备安装偏好 |
  | `InstallQueueTest` | 8 | 安装队列、授权、缓存与超时 |
  | `RootInstallerTest` | 5 | Root 命令与结果解析 |
  | `SourceResolverTest` | 13 | 来源解析（离线拦截器） |
  | `ThemeSettingsTest` | 6 | 旧 Monet 主题模式 3/4/5 归一化为跟随系统/浅色/深色、未知值回退 0、旧偏好 `paletteStyle`/`keyColorIndex` 被忽略、设置与备份不再写入这两个键、旧备份仍可导入且 `themeMode=99` 被拒绝 |
  | `UpdateChecksTest` | 4 | 更新检查合并与去重 |
  | `VersionCompareTest` | 3 | 版本比较 |

- **构建**：`:app:assembleDebug` 成功；`aapt2 dump badging` 输出 `package: name='dev.bikram.obtainx' versionCode='30000' versionName='v3'`、`minSdkVersion:'26'`、`compileSdkVersion:'37'`。Debug 包为调试签名，仅用于测试，不能覆盖正式版。
- **Release 正式签名**：2026-12-24 15:03 通过 `OBTAINX_STORE_FILE` / `OBTAINX_STORE_PASSWORD` / `OBTAINX_KEY_ALIAS` / `OBTAINX_KEY_PASSWORD` 环境变量注入 `signing/obtainx-release.jks`（别名 `obtainx`），`:app:assembleRelease` 成功生成 `app/build/outputs/apk/release/app-release.apk`（10,403,401 字节，SHA-256 `a72eeb0d0dd51617abb523d526b4a5a7a65154603572b419863fb2b572a89f16`）。`apksigner verify --verbose --print-certs` 通过：APK Signature Scheme v2/v3 均为 true，签名证书 SHA-256 为 `0caefb073a5ff7d179fd2ffcd9a766b6242006f9bb98e177d4e6465cec7b8fe1`，与 23700 原正式包证书一致。
- **静态检查**：`app/src/main` 中已无 Monet 主题逻辑与调色板/强调色资源引用，`Theme.kt` 仅保留跟随系统/浅色/深色三种模式；分类管理、分类测试与分类资源已删除，正式代码不再读写 `category`/`categories`；`values/strings.xml` 与 `values-zh-rCN/strings.xml` 键集合一致（各 306 项）。
- **未做**：真机/模拟器端到端验证（Shizuku 真实授权与流式安装（不提供静默卸载）、第三方安装器交接、Root 安装/卸载、排序与主题切换）由后续集成与真机验收覆盖。

## 23701 构建状态

- **仅生成未签名 Release，不可直接安装。** 该环境禁止访问原签名密钥库，未完成正式签名或覆盖升级验证。原版 23700 已在隔离模拟器中安装并冷启动。
- 已校验包名、版本、arm64-v8a、非调试标志、ZIP 完整性和 16 KB 对齐。Gradle 的 `testDebugUnitTest` 复用已有通过记录（52/52）。
- 23701 未签名 APK SHA-256：`3a4d077042e37bd4dec32f06c0137e2f2acc64d62568258bb1802ef55ed5f3e1`。签名后文件摘要会改变。
- 原版 23700 APK 的签名证书 SHA-256：`0caefb073a5ff7d179fd2ffcd9a766b6242006f9bb98e177d4e6465cec7b8fe1`。正式包须核对证书一致。

## 构建与签名

需要 JDK 21、Android SDK Platform 37.2、Build Tools 37.0.0。配置 `JAVA_HOME` 和 `ANDROID_HOME`，在工程根目录执行：

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug
```

首次需要联网下载依赖；缓存齐全后可加 `--offline`。源码交付不含机器配置、构建缓存、密钥库或签名口令。Debug 为调试签名，不能覆盖不同证书的安装包，请用独立测试环境，勿为测试卸载存有真实数据的版本。

- 正式签名仅接受四个由密钥管理器或 CI 注入的环境变量：`OBTAINX_STORE_FILE`（受控工作树外的密钥库绝对路径）、`OBTAINX_STORE_PASSWORD`、`OBTAINX_KEY_ALIAS`、`OBTAINX_KEY_PASSWORD`。全缺省时只输出 `app/build/outputs/apk/release/app-release-unsigned.apk`，部分缺失时构建报错。不会使用 Debug 密钥为 Release 兜底。
- 原 ZIP 同时包含口令文件和密钥库。不要继续分发它。持有人应先在隔离环境备份原密钥库，记录原正式 APK 的 `apksigner verify --print-certs` 证书摘要，核对密钥库类型及别名。以交互方式在副本上操作，勿把口令写进命令行、聊天、脚本或版本库。JKS 需分别用 `keytool -keypasswd -keystore <副本> -alias <别名>` 和 `keytool -storepasswd -keystore <副本>` 更换私钥及库口令。PKCS12 按工具支持的统一口令流程处理。将新口令保存在安全管理器中，签名后对比证书摘要并验证覆盖安装，再切换 CI。
- 如果原 ZIP 已离开可信范围，仅更换口令无法撤销旧副本对私钥的访问。应按密钥可能泄露处理，评估分发渠道的签名密钥升级或重置流程，不能直接用随机新证书覆盖旧版。原 ZIP 无 Git 历史；如另有仓库，须单独检查历史/制品，确认未跟踪 `local.properties`、`keystore.properties`、`signing/`。

## P1 行为与边界

| 入口 | 实现与边界 |
| --- | --- |
| 首次启动 / 设置 → 应用权限 | 验证首次引导可跳过且不反复弹出；Android 13+ 拒绝后能打开系统通知设置，低版本不申请运行时通知权限。真机检查 MIUI / HyperOS 获取应用列表被限制及恢复时，返回前台能刷新版本。分发前按目标商店政策确认 `QUERY_ALL_PACKAGES` 的使用和申报要求。 |
| 设置 → 后台检查 | 默认关闭。Android 13+ 申请通知权限；联网后由 WorkManager 调度唯一周期任务，约 12 小时一次，受系统节电策略影响。只对真实已安装、未跳过的新版本聚合提醒，同包同版本去重。无权限时暂停，不后台安装。 |
| 详情 → 移除 | Snackbar 撤销恢复原条目与置顶状态；已重新添加相同 URL 时不覆盖。分类功能已删除，不再恢复或写入分类。 |
| 设置 → GitHub Token | 密码输入，支持替换与移除。Android Keystore AES-GCM，密文存在 `noBackupFilesDir`，不导出。只发送给 `https://api.github.com:443` 的 GitHub 发布查询；带认证请求禁重定向，仓库改名后需更新地址。不用于图标、通用 HTML 或私有资产下载。 |
| APK 清理 | 下载使用独立文件名，结束后删除 APK 和临时文件；启动时清理超过 24 小时的旧包，跳过活跃文件。已知包名不匹配时拒绝安装。 |
| 深色启动 | `values-night` 夜间背景；Android 12+ 同步应用夜间选择并指定系统启动画面背景。旧系统首帧跟随系统模式。 |
| 全部更新 | 每批最多 4 个并发来源检查，按原顺序逐个提交安装，等待终态；检查失败不使用缓存旧地址。失败弹窗逐项列出原因。授权等待 3 分钟，系统确认等待 5 分钟；拒绝后同批不重复拉起设置。进程被杀后不自动恢复安装。安装方式默认「系统安装器」，旧 `rootInstall=true` 迁移为 Root；第三方安装器交接后停止本批并提示「已交接」，不误报安装成功。 |
| 设置 → 安装方式 | 系统安装器 / Shizuku / 第三方安装器 / Root（su）四选一。Shizuku 需服务运行且已授权 `API_V23`；第三方安装器需用户已安装声明 `ACTION_INSTALL_PACKAGE` 或 APK `ACTION_VIEW` 的非系统应用，可设首选或每次询问；Root 需 `su` 可用，否则回退系统安装器。安装偏好不随备份导出或导入覆盖。 |
| 应用列表 | 固定按置顶、更新状态、名称排序，无排序入口。忽略旧 `sortMode`、`category`、`categories`。本地版本缺失或不可见时，备份值不触发更新角标、通知或批量更新。 |

## P0/P1 开发阶段验证（23700 基线历史记录）

> 以下为 23700/23701 基线的历史验证记录，其中的分类功能与 52/52 测试数字属于旧版本，v3 已删除分类功能并以「v3 验证记录」为准。

- Gradle Wrapper 9.9.4 离线运行：Debug、未签名 Release、`lintDebug` 成功；Lint 0 错误、32 警告（含依赖版本、资源、复数和 KTX 建议）。Debug 的 `apksigner verify` 通过。未做正式签名或发布。
- JVM 52/52 通过，无跳过：来源 13、备份 7、分类 6、安装队列/授权/缓存 8、更新检查 4、通知判定 4、既有版本比较/Root/语言 10。来源测试以拦截器注入离线响应，不需要真实 Token。
- Android 16 / API 36 arm64 隔离模拟器：从未授权状态添加 `https://github.com/FossifyOrg/Calculator`，下载 1.4.0 → 系统设置允许该来源 → 返回自动出现确认 → 确认安装。系统包 `org.fossify.math` 版本 1.4.0，列表 `Up to date`，下载目录为空。未预授安装权限。
- 模拟器另验证：创建 Tools 分类、移除并撤销保留分类；导入两个兼容记录只新增一个，双分类保留；导出并读取兼容段及完整段，核对无设备敏感开关；无效来源的批量更新显示 0 安装、1 失败；通知权限申请、Worker 执行成功及取消调度；虚构 Token 保存、重开空白、清除；最终 Debug 覆盖安装后夜间模式冷启动，数据保留。
- 未验证：真机和厂商 ROM、真实 GitHub Token 联网认证、实际有新版时的系统通知送达、多个真实 APK 的连续确认、Root 真机操作、正式签名升级。模拟器验证不能替代这些项目。

## 真机验收清单

1. 使用独立 arm64 测试机，确认没有冲突安装和重要数据。记录系统版本、ROM 和电源管理设置。安装方式保持默认「系统安装器」，确认“安装未知应用”初始未授权。
2. 添加可信的 GitHub 应用并下载。第一次拒绝安装来源授权，返回应报告失败、释放忙碌状态并清理文件；再试时允许，返回应只出现一次系统安装确认，无需再次点击下载。确认版本、包名及缓存清理。
3. 使用两个有更新的测试应用和一个无效来源运行全部更新。取消第一个，确认第二个，检查没有弹窗重叠、失败明细与成功数准确。检查跳过版本不会加入队列。
4. 验证通知拒绝、允许、按包和版本去重及关闭任务；切换夜间模式后冷启动；确认首页无排序入口，置顶始终最前，各组按有更新、已安装、未安装及名称稳定排序。
5. 验证安装方式：切换 Shizuku（未安装 / 未运行 / 拒绝授权 / 已授权各状态提示与刷新），授权后完成一次静默安装（不提供静默卸载），确认卸载走系统 `ACTION_DELETE` 确认；选择第三方安装器（首选命中直接授权启动、每次询问在 `ThirdPartyChooserActivity` 选定后仅授权所选包、候选列表仅含用户安装的第三方安装器、交接后提示已交接、返回后刷新版本、24 小时后清理副本）；Root 在无 `su` 设备上回退系统安装器。
6. 备份兼容：导入含 `category`、`sortMode`、历史 `installedVersion` 及字面量 `null` 的旧备份，确认无虚假更新、无旧排序模式；导出时外观偏好可往返，不含分类、排序字段与设备级安装偏好。
7. 在「设置 → 外观」切换语言、主题、更新角标、展开大标题、紧凑卡片，确认即时生效、重启后保留。用顶栏和系统返回键分别测试回到设置。检查关闭角标不会改变可更新应用数与批量更新按钮状态。
8. 在窄屏和 ≥600dp 宽屏各测试一次长列表滚动及下拉刷新。确认首项、刷新指示器不被顶栏遮挡，滑到顶栏下方的内容渐进模糊。切换模糊总开关与顶栏子开关，检查不支持模糊时的回退样式。宽屏再切换侧边栏、折叠胶囊与悬浮底栏，确认搜索框、标题和列表首尾都无遮挡。
9. 在受控环境核对正式包签名与上一版一致，执行有数据的覆盖升级，记录结果后再发布。
