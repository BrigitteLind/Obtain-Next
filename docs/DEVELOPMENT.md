# Obtain-Next 开发文档

> **Obtain-Next 重构（2026-12-24）**：项目更名为 Obtain-Next（`rootProject.name`、应用名、主题样式 `Theme.ObtainNext`、备份文件名 `obtain-next-backup-*.json`、HTTP User-Agent `Obtain-Next/v4`）；应用包名从 `dev.bikram.obtainx` 改为 `dev.bikram.obtainnext`，可与上游 ObtainX 并存。包名变化后 Android 按独立应用安装，原应用数据不会自动迁移；本应用仍使用 SharedPreferences `obtainx_store` 并兼容旧备份（新备份写入 `obtainNext` 段并保留 Obtainium 兼容段，仍可读取旧 `obtainxMiuix` 段）。本次修复本地未安装应用把字面量 `null` 或备份中的陈旧 `installedVersion` 当作已安装版本并误报更新的问题：状态只信任实时 `PackageManager` 查询结果；`Settings` 删除 `sortMode` 并新增外观字段 `wideScreenBottomBar`、`showUpdateBadge`、`topBarBlur`、`topBarExpandable`、`cardCompact`；主页移除排序入口，固定顺序为「置顶 → 有更新 → 已安装 → 未安装」，组内按名称（不区分大小写）排序。下文 v3 及更早段落为历史记录，与本节冲突处以本节为准。
> **Release 自动版本（2026-12-26，自 `v4.2` 起）**：每次 `:app:assembleRelease`（直接 Gradle 或 `scripts/build-release.sh`）都会先通过 `scripts/release-version.sh` 在 Git 标签账本 `v4.<N>` 上分配新版本：`versionName = v4.<N>`、`versionCode = 30000+N`，不再手改 `app/build.gradle.kts`。Debug 固定为 `v4` / `30001` 且不触发分配。标签只追加；本地分配后失败仍保留本地标签（当前克隆内占用该编号），但**仅当标签成功推送到共享远端后，编号才保证永久消耗**，`git push` 失败（远端未创建标签）时没有此保证、可重新分配。同一已持久化标签重跑（`OBTAINX_RELEASE_TAG=v4.<N>` 或 CI Re-run）得到同一版本。CI 为 `.github/workflows/release.yml`。详见 **§0.8** 与 [RELEASE.md](RELEASE.md)「Release 自动版本」。

> **历史 v3 基线（2026-12-24）**：更名前的 `v3`（versionCode 30000）去除 Monet 调色及分类/文件夹分组，增加安装方式四选一和五种排序。五种排序已由上方固定顺序取代。发布前核对见 [RELEASE.md](RELEASE.md)。

> **文档基线**：2026-12-23 首版；**2026-12-24 增量**（中文翻译 / Root 静默安装 / Mishka 风格 Glass UI 重构）见 **§0.1–§0.6**；**v3 更新**见 **§0.7**，凡与 §1–§12 冲突处均以 §0.7 为准。基线统计：Kotlin 源码约 3,522 行，15 个源文件 + 1 个测试文件；增量后主源码约 5,200 行、23 个源文件 + 3 个测试文件；**v3**：主源码 34 个 Kotlin 文件约 6,800 行，测试 11 个文件约 1,250 行（79 个 JVM 用例）。
> **标注约定**：
> - `[已确认]` 直接读自当前代码/配置文件，可逐行核对；
> - `[已验证]` 在 Android 16 (API 36) arm64 模拟器上实际运行验证过（基线见 §10.2，增量见 §0.6）；
> - `[未验证]` 代码已实现但未在设备/环境中实测；
> - `[待确认]` 依赖外部服务、上游项目或无法从本仓库确认的信息，后续开发前需自行复核。
>
> 本文档只描述**当前代码真实存在**的行为；上游 ObtainX（Flutter）具备而本项目未实现的能力统一列在 §1.3 与 §11。

---

## 0. 2026-12-24 增量更新（i18n / Root 静默安装 / Mishka 风格 Glass UI）

### 0.1 变更总览

| 需求 | 实现方式 | 主要文件 | 状态 |
| --- | --- | --- | --- |
| 中文翻译 + 界面语言切换 | 全部硬编码文案迁入 `strings.xml`（英文默认 + `values-zh-rCN` 简体中文，各 270 键、键集合一致）；`Settings.language`（`system` / `zh-CN` / `en`）持久化；Composable 用 `LocalizedApp` 替换 `LocalResources` / `LocalConfiguration`，非 Composable 用 `AppStrings.get()` 按当前语言取串 | `data/AppStrings.kt`、`ui/Localization.kt`、`res/values/strings.xml`、`res/values-zh-rCN/strings.xml`、`data/Models.kt`、`data/AppStore.kt`、`ObtainXViewModel.kt`、`data/Sources.kt`、`data/Installer.kt`、全部 `ui/*.kt` | `[已确认]` `[已验证]`（中/英切换，各页面中文渲染） |
| Root 静默安装 | `RootCommand` 纯函数生成 `su -c 'pm install -r -d <apk>'` / `pm uninstall <pkg>` 并解析输出；`RootInstaller` 用 `ProcessBuilder("su","-c",cmd)` 执行并带超时；`Settings.rootInstall` 开关（本版新用户默认关）；设置页展示 root 检测状态并可重新检测；安装/卸载优先 root，`Unavailable` 回退系统安装器/系统卸载，命令明确失败则报错 | `data/RootInstaller.kt`、`ObtainXViewModel.kt`、`ui/SettingsScreen.kt`、`res/values*/strings.xml`、`app/src/test/.../RootInstallerTest.kt` | `[已确认]`；命令解析/转义 JVM 单测 `[已验证]`；真机 root 执行 `[未验证]`（模拟器无 `su`） |
| Mishka 风格 Glass UI | 引入 `miuix-blur`、`miuix-glass`（0.9.5-rc08）；根宿主 `page`/`bars` 双层 `layerBackdrop` 采样 + 每页 `BlurredBar` / `AdaptiveTopAppBar`（`GlassTopAppBar` 折叠大标题、渐进模糊、圆形玻璃按钮）；窄屏 `GlassNavigationBar`（底部浮动，含更新数角标），≥600dp 宽屏 `GlassNavigationRail`（可展开/收起，`LocalTopBarStartInset` 为侧栏让位）；`GlassDialog`（编辑/删除确认）+ `GlassTextField` + `GlassDropdownPreference` + `GlassSegmentedTabRow` + `GlassSearchOverlay`；`CardSegment` / `groupedCardItems` 分组 squircle 卡片；`AppSymbols` 符号图标；`Settings.blurEnabled` 总开关 | `ui/Blur.kt`、`ui/WindowUtils.kt`、`ui/AdaptiveTopAppBar.kt`、`ui/GroupedCards.kt`、`ui/GlassDialogTextButton.kt`、`ui/AppSymbols.kt`、`MainActivity.kt`、`ui/{AppList,AppDetail,AddApp,Backup,Settings}Screen.kt`、`ui/Theme.kt`、`ui/Components.kt` | `[已确认]` `[已验证]`（见 §0.6） |

### 0.2 本地化（i18n）

- **资源**：`values/strings.xml`（英文默认）与 `values-zh-rCN/strings.xml`（简体中文）键集合一一对应；覆盖导航、顶栏副标题、列表、详情、添加、备份、设置、主题名称、安装错误（`install_*`）、来源错误（`err_*`）、Snackbar 消息（`msg_*`）、对话框与无障碍描述。
- **设置项**：`Settings.language`（默认 `"system"`），`AppLanguageTags = ["system", "zh-CN", "en"]` 顺序即设置页下拉索引；`AppStore.settingsToJson/fromJson` 读写 `language`、`rootInstall`、`blurEnabled` 并与 `AppStore.settingsFromJson` 的 `language` 规范化。
- **Composable 路径**：`MainActivity.setContent { LocalizedApp(settings.language) { ObtainXTheme(settings) { ObtainXApp(vm) } } }`。
  - `LocalizedApp` 用 `createConfigurationContext(config)` 取出本地化 `Resources`，只替换 `LocalResources` 与 `LocalConfiguration`，**不替换 `LocalContext`**（替换 `LocalContext` 会导致 `rememberLauncherForActivityResult` 找不到 `ActivityResultRegistryOwner` 而崩溃）；且始终包一层 `CompositionLocalProvider`，使切换语言时组合结构不变，`rememberSaveable` 保存的 Tab / 详情页状态不丢失。
  - 所有页面文案走 `stringResource(R.string.*)`；`SourceType.localizedLabel()/localizedShort()`、`themeModeLabels()`、`appLanguageLabels()` 提供本地化标签。
- **非 Composable 路径**：`AppStrings`（`data/AppStrings.kt`）保存 `applicationContext` 与当前语言；`AppStrings.get(id, args)` 按当前语言通过 `createConfigurationContext` 取串。`ObtainXViewModel.init`、`updateSettings`、`importBackup` 会同步 `AppStrings.setLanguage(...)`；`Sources.kt` 的来源异常、`Installer.kt` 的安装/下载错误、ViewModel 的 Snackbar 消息均改用 `AppStrings.get`。
- **已知限制**：仅提供简体中文与英文；系统语言为其他中文变体（zh-HK / zh-TW）或第三语言时回退英文默认。

### 0.3 Root 静默安装

> **历史说明（v3 起被 §0.7 取代）**：本节记录 23700 增量中的 Root 静默安装实现；v3 已改为「安装方式」四选一（默认系统安装器，Root 为可选方式之一），`Settings.rootInstall` 仅作旧值迁移，安装编排移入 `InstallCoordinator`，`pendingInstall` 暂存已移除（改由 `InstallPermission` 续接）。行为以 §0.7 与 §4.6.1 为准。

- **开关**：`Settings.rootInstall: Boolean = true`（设置页「安装 → Root 静默安装」）。设置页同时显示 Root 检测状态（`rootAvailable: StateFlow<Boolean?>`：`null` 检测中 / `true` 已授权 / `false` 不可用），点击状态行调用 `refreshRootState()` 重新检测。
- **命令生成与解析（`RootCommand`，纯 Kotlin，可在 JVM 测试）**：
  - `shellQuote(v)`：POSIX 单引号转义，`'` → `'\''`，防止路径/包名注入 `su -c`。
  - `installCommand(apkPath) = pm install -r -d '<apk>'`；`uninstallCommand(pkg) = pm uninstall '<pkg>'`。
  - `isRootIdOutput` 识别 `uid=\d+\(root\)` 或 `uid=0`；`isSuFailure` 识别 `permission denied` / `not found` 等 su 不可用输出；`parseResult` 依次判断 `Success` → su 失败（`Unavailable`）→ 首个非空行（`Failed`）。
- **执行（`RootInstaller`，`Dispatchers.IO`）**：`ProcessBuilder("su", "-c", command).redirectErrorStream(true)`，`waitFor(timeout)` 超时后 `destroyForcibly()`；`id` 检测 8s、安装 180s、卸载 60s；`su` 不存在抛异常按 `Unavailable` 处理。
- **安装流程（`ObtainXViewModel.installDownloaded`）**：
  1. `rootInstall && rootAvailable == true`（`null` 时先补一次检测）时调用 `rootInstaller.install(file)`；
  2. `Success` → `InstallEvent.Success(viaRoot = true)`，Snackbar 文案 `msg_installed_via_root`（「已通过 Root 安装 …」）；
  3. `Unavailable` → `rootAvailable = false`，提示 `msg_root_unavailable_fallback`，继续走原系统流程：无「安装未知应用」权限则暂存 `pendingInstall` 并发 `UiEvent.RequestInstallPermission`，否则 `Installer.installApk`；
  4. `Failed(msg)` → `InstallEvent.Failed(msg_root_install_failed)` 并直接返回，不再弹出系统安装器。
  5. `onAppResume`：存在 `pendingInstall` 时，若 root 已开启且可用则直接走 root 续装，否则按原权限检查续装。
- **卸载流程（`uninstallApp`）**：root 开启且可用时 `rootInstaller.uninstall(pkg)`；`Success` 清空本地 `installedVersion` 并提示 `msg_uninstalled_via_root`；`Unavailable` 置 `rootAvailable = false` 并回退系统卸载 Intent；`Failed` 提示 `msg_root_uninstall_failed`。
- **minSdk 与 miuix-blur**：`minSdk` 仍为 26；`miuix-blur` 清单声明 minSdk 33，按 miuix 官方文档在 `AndroidManifest.xml` 用 `<uses-sdk tools:overrideLibrary="top.yukonga.miuix.kmp.blur"/>` 覆盖，运行时由 `isRuntimeShaderSupported()`（`LocalBlurEnabled = settings.blurEnabled && isRuntimeShaderSupported()`）守卫；低于 API 33 时玻璃表面退化为不透明容器色、不做模糊。

### 0.4 Glass UI 重构

- **背景层与顶栏模糊**：
  - `ui/Blur.kt`：`LocalBlurEnabled`（全局模糊开关，已含逐页 shader 支持判断）、`LocalTopAppBarBackdrop`、`LocalPageBackdrop`、`rememberBlurBackdrop()`（`!enabled` 或 `!isRuntimeShaderSupported()` 时返回 `null`）、`PageBackdropBox`（在 `MainActivity` 根 `Scaffold` 的 **内容区** 内提供 `LocalPageBackdrop`，根 `Scaffold` 的弹窗宿主位于其上层，因此对话框/下拉的玻璃不会采样到自身）、`BlurredBar`。
  - `ui/AdaptiveTopAppBar.kt`：`GlassTopAppBar` 的渐进模糊同时要求 `LocalBlurEnabled`、`LocalTopBarBlur` 和非空背板。关闭渐进模糊时保留玻璃按钮。主页按 `topBarExpandable` 选择大标题或紧凑标题，其他页面在宽屏默认紧凑。`sidebarStartInset()` 让出展开侧栏，`centerObstructionStart` 避让折叠胶囊。
  - 透明 `Scaffold` 的滚动层与顶栏共用原点。主页在全屏 `Box` 上应用 `layerBackdrop(backdrop)` 和 `horizontalCutoutPadding()`，内含 `PullToRefresh` 和 `LazyColumn`。二者共用 `contentPadding.top = innerPadding.calculateTopPadding() + 6.dp`，保证首项和刷新指示器避让顶栏，但滚动内容可进入顶栏背后。不要把这段间距改为外层 `Modifier.padding`，否则模糊没有列表内容可采样。
- **导航**：`MainActivity.ObtainXApp` 仅在宽度 ≥ 600dp 且未选 `wideScreenBottomBar` 时显示 `GlassNavigationRail`，展开宽度通过 `LocalTopBarStartInset` 同步给顶栏和列表。其余情况显示居中的 `GlassNavigationBar`（详情页隐藏），列表底部预留实测栏高。二者使用同一导航采样层与 `GlassNavigationItem` 列表，`showUpdateBadge` 只控制红色更新数角标。
- **卡片**：`ui/GroupedCards.kt` 的 `CardSegment`（squircle 表面，首/尾段圆角、中段直边并带 2px 接缝）与 `LazyListScope.groupedCardItems(keyPrefix, items, …)` 将分组卡片拆成独立懒加载项；`StatusBadge` 用 `squircleBackground`，`AppIcon` 用 `squircleClip`。
- **页面**：
  - 应用列表 `AppListContent`：顶栏保留搜索、刷新、更新全部。主页与 `GlassSearchOverlay` 搜索结果沿用 ViewModel 的固定顺序；紧凑卡片隐藏作者和来源，但仍可按作者搜索，版本、下载进度和操作保留。
  - 应用详情 `AppDetailContent(vm, state, checking, downloading, progress, busy, rootActive, bottomPadding, onBack)`：`BackNavigationIcon` + 刷新按钮；头部卡、版本信息卡（`rootActive` 即 Root 可用时显示「Root 静默安装」徽标）、错误卡、Release notes、选项（`groupedCardItems`）、来源（打开浏览器 / 复制 APK 链接走 `vm.copyApkLink` 并 Snackbar `msg_copied_apk_link`）、移除应用（错误色卡片）；编辑选项用 `GlassDialog` + 3 个 `GlassTextField`（显示名覆盖、版本正则、APK 过滤正则；`TextFieldLineLimits.SingleLine`，`key(showEdit)` 重置状态）+ `SwitchPreference`（预发布）+ 取消/保存（`GlassDialogTextButton`，`Primary`）；卸载按安装方式分派；删除确认 `GlassDialog`（`Destructive`）。
  - 添加 `AddAppContent(vm, defaultIncludePrereleases, bottomPadding, onAdded)`：URL 卡（`GlassTextField` 占位符标签 + `StatusBadge("已识别：…")`）、选项（预发布开关、高级选项展开 3 个 `GlassTextField`：显示名覆盖/版本正则/APK 过滤正则）、错误卡、`Button` 添加（loading 时 `LinearProgressIndicator`）、支持来源列表（本地化标题）。
  - 备份 `BackupContent(vm, settings, bottomPadding)`：库摘要卡、导出/导入（SAF，`ArrowPreference`）、兼容性说明卡 + 徽标、当前设置卡（`themeModeLabels()` 与 `toggle_on/off`）。
  - 设置 `SettingsContent`：外观入口、更新、安装方式（系统安装器 / Shizuku / 第三方安装器 / Root）和关于。`ArrowPreference` 打开 `ui/AppearanceScreen.kt` 的 `AppearanceContent`，各项使用 `vm.updateSettings` 即时保存；顶栏返回键和系统返回均回到设置。切换导航样式时保持在外观页，可直接预览底栏或侧栏。
- **主题**：`ObtainXTheme` 使用 `ThemeColorSpec.Spec2025`；仅保留跟随系统/浅色/深色三种主题模式，不再包含 Monet 动态取色；`themeModeLabels()` 本地化。
- **图标**：`ui/AppSymbols.kt` 用 `MiuixIcons.Symbol.*.toImageVector(28.dp)`（Add、Backup、ChevronBackward、Close1、Delete、Download、GridView、Install、Pin、Refresh、Search、Settings、Update），RTL 下 `ChevronBackward` 镜像。
- **依赖**：`app/build.gradle.kts` 新增 `miuix-blur`、`miuix-glass`、`kotlinx-collections-immutable:0.5.2`（均为离线缓存可用版本）。

### 0.5 新增 / 变更文件清单

| 文件 | 类型 | 说明 |
| --- | --- | --- |
| `data/AppStrings.kt` | 新增 | 非 Composable 本地化单例（语言标签、`init`、`setLanguage`、`normalizeLanguage`、`contextFor`、`get`） |
| `data/RootInstaller.kt` | 新增 | `RootResult`、`RootCommand`、`RootInstaller` |
| `ui/AppSymbols.kt` | 新增 | 符号图标 |
| `ui/Blur.kt` | 新增 | 模糊开关、`LayerBackdrop` 状态、`PageBackdropBox`、`BlurredBar` |
| `ui/WindowUtils.kt` | 新增 | `LocalTopBarStartInset`、`rememberIsWideScreen`、`horizontalCutoutPadding`、`sidebarStartInset`、`isInMultiWindowMode` |
| `ui/AdaptiveTopAppBar.kt` | 新增 | 玻璃顶栏适配、返回/顶栏图标按钮、overscroll 扩展 |
| `ui/GroupedCards.kt` | 新增 | `CardSegment`、`CardItem`、`groupedCardItems` |
| `ui/GlassDialogTextButton.kt` | 新增 | 对话框文字按钮封装 |
| `ui/Localization.kt` | 新增 | `LocalizedApp`、语言/主题/来源标签辅助 |
| `res/values-zh-rCN/strings.xml` | 新增 | 简体中文翻译（270 键） |
| `res/values/strings.xml` | 重写 | 英文默认资源（270 键） |
| `MainActivity.kt` | 重写 | 根 Scaffold + Glass 导航（底栏/侧栏）+ `LocalizedApp` + 页面分发 + Snackbar/权限事件 |
| `ObtainXViewModel.kt` | 重写 | Root 安装/卸载与状态检测、`copyApkLink`、`AppStrings` 消息、语言同步 |
| `data/Models.kt`、`data/AppStore.kt` | 修改 | `Settings` 新增 `rootInstall`、`blurEnabled`、`language` 及 JSON 读写 |
| `data/Installer.kt`、`data/Sources.kt` | 修改 | 错误文案资源化；`InstallEvent.Success` 增加 `viaRoot` |
| `ui/{AppList,AppDetail,AddApp,Backup,Settings}Screen.kt` | 重写 | Glass UI + 全量字符串资源化 + 新签名（见 §0.4） |
| `ui/Theme.kt`、`ui/Components.kt` | 重写 | Spec2025、标签本地化、squircle 组件 |
| `app/src/test/.../RootInstallerTest.kt`、`AppStringsTest.kt` | 新增 | Root 命令/解析单测（5 例）、语言标签单测（2 例） |
| `app/src/main/AndroidManifest.xml` | 修改 | `xmlns:tools` + `<uses-sdk tools:overrideLibrary="top.yukonga.miuix.kmp.blur"/>` |
| `app/build.gradle.kts` | 修改 | 新增 `miuix-blur`、`miuix-glass`、`kotlinx-collections-immutable` |

### 0.6 验证记录（2026-12-24，Android 16 / API 36 google_apis arm64 模拟器，`[已验证]`）

自动化与构建：

| 验证项 | 结果 |
| --- | --- |
| `./gradlew --offline :app:testDebugUnitTest` | 通过：`AppStringsTest` 2 + `RootInstallerTest` 5 + `VersionCompareTest` 3 = 10 用例，0 失败 |
| `./gradlew --offline :app:assembleRelease`（含 `lintVitalRelease`） | 通过；`app-release.apk` 10,001,163 字节，SHA-256 `05b8fa31c72ad19edc7282e34a28898e8942a969382be6d7c525ab4b13e29279` |
| `apksigner verify --print-certs` | V3 签名，证书 SHA-256 `0caefb07…b8fe1` 与 2026-12-23 交付 APK 一致（可覆盖升级） |
| `aapt2 dump badging` | `dev.bikram.obtainx`、versionCode 23700、versionName `2.37.0-miuix`、minSdk 26、targetSdk 37、`native-code: arm64-v8a`、`locales` 含 `zh-CN` |
| 字符串审计脚本 | `values` 与 `values-zh-rCN` 各 270 键、键集合一致；代码中 `R.string.*` 引用全部存在 |

模拟器手工验证（release APK，覆盖安装保留数据）：

| 验证项 | 结果 |
| --- | --- |
| 启动、各 Tab 切换、玻璃顶栏（折叠大标题/渐进模糊/玻璃圆形按钮）、底部玻璃导航栏（更新数角标槽位） | 通过，无 crash |
| 详情页：头部卡、版本行、状态徽标、`Root 静默安装` 徽标逻辑（模拟器 root 不可用时不显示）、滚动后内容穿过顶栏并模糊、按钮区 | 通过 |
| 编辑选项 `GlassDialog`（4 个 `GlassTextField`、开关、取消/保存）与删除确认 `GlassDialog`（`Destructive`「移除」） | 通过（玻璃面板 + 背景模糊 + 遮罩正常；修改 `PageBackdropBox` 位置前曾出现面板不可见，已修复并复测） |
| 设置页 `GlassDropdownPreference` 语言下拉（跟随系统 / 简体中文 / English）；切换中文后全界面中文，且仍停留在设置 Tab；切英文再切回中文正常 | 通过 |
| 模糊开关关闭后各页面回退为不透明表面（设置页、详情页） | 通过 |
| 添加页：输入 GitHub URL → `已识别：GitHub Releases`；高级选项展开 4 个 `GlassTextField`；提交后真实请求 GitHub API，404 错误以中文错误卡展示（`未找到（404）：…`） | 通过 |
| 备份页中文渲染（库摘要、导出/导入、兼容性、当前设置） | 通过 |
| 搜索浮层：打开、输入 `obt`、过滤出 `Obtainium` 结果（顺带修复了结果行版本号重复前缀 `vv…`） | 通过 |
| 宽屏（`wm size 2560x1600` + `wm density 320` ≈ 800dp 宽）：`GlassNavigationRail` 展开显示左侧栏，顶栏与内容右移，应用/设置页正常；恢复窄屏后回到底部导航栏 | 通过 |
| 无 root 模拟器：设置页显示「Root 状态：不可用」「无 Root 权限：将回退到系统安装器」 | 通过 |
| `adb install -r` 覆盖安装 release APK（同签名） | 通过 |

未验证（`[未验证]`）：

- 真机（Magisk / KernelSU 等已授权 `su`）上的 Root 静默安装、静默卸载与 `PendingInstall` 走 root 续装链路（代码与 JVM 单测已覆盖命令生成/解析，未在真机执行 `pm install`）。
- Android 13 以下（API 26–32）设备上的启动与玻璃退化表现（`miuix-blur` 被 `overrideLibrary` 强制引入，运行时由 `isRuntimeShaderSupported()` 守卫）。
- 真机宽屏/折叠屏/分屏（`isInMultiWindowMode` 已实现但当前页面未使用）。

### 0.7 v3 更新（2026-12-24，versionName `v3` / versionCode 30000）

> 本节保留更名前的 v3 实现及验证记录。§0.1–§0.6 与 §10.2 的模拟器记录均属 23700 基线，不代表后续版本已真机验收。

| 需求 | 实现方式 | 主要文件 | 状态 |
| --- | --- | --- | --- |
| 版本号更新到 v3 | `versionCode 30000`、`versionName "v3"`；`HttpClient.USER_AGENT = "ObtainX-Miuix/v3"`；两语言 `about_desc` 为「版本 v3」；`VERSION.md`、`docs/RELEASE.md` 同步 | `app/build.gradle.kts`、`data/Sources.kt`、`res/values*/strings.xml`、`VERSION.md`、`docs/RELEASE.md` | `[已确认]`；`aapt2 dump badging` 确认 30000 / v3 |
| 去除 Monet 调色 | `Theme.kt` 删除 `AccentSeeds`、调色板/强调色标签、Monet 主题模式与 `LocalAppMonetEnabled`，仅保留跟随系统/浅色/深色；`Settings` 删除 `paletteStyle`、`keyColorIndex`；`AppStore.normalizeThemeMode` 把旧值 3/4/5 归一化为 0/1/2，未知值回退 0；旧偏好与旧备份中的这两个键被忽略且不再导出；删除对应字符串与设置页下拉 | `ui/Theme.kt`、`ui/SettingsScreen.kt`、`data/Models.kt`、`data/AppStore.kt`、`data/BackupCodec.kt`、`res/values*/strings.xml` | `[已确认]`；`ThemeSettingsTest` 6 项 |
| 安装方式可选 Shizuku / 第三方安装器 | 设置页四选一，默认系统安装器，可选 Shizuku、第三方安装器、Root（su）；旧 `rootInstall=true` 迁移为 Root；Shizuku 经 `dev.rikka.shizuku:api`/`provider` 13.1.5 流式执行 `pm install -S <size> -r -d`（仅安装，不提供静默卸载），安装超时 120 秒，超时、协程取消或异常时销毁远程进程、关闭管道并限时回收读写线程；第三方安装器枚举用户安装的非系统安装器候选，可设首选或每次询问：首选命中时直接向该包授权并启动，否则打开 `ThirdPartyChooserActivity`，用户选定后仅向所选包授权；APK 副本保留在 `filesDir/third_party_install/`，超 24 小时清理（启动时 `cleanupStale` 及每次保留前清理）；交出后记 `HandedOff` 而非成功；卸载不走 Shizuku，仅 Root 可用时走 `su`，其余方式（含 Shizuku、第三方）走系统 `ACTION_DELETE` 确认 | `data/InstallCoordinator.kt`、`data/ShizukuInstaller.kt`、`data/ThirdPartyInstaller.kt`、`data/Installer.kt`、`ObtainXViewModel.kt`、`ui/SettingsScreen.kt`、`AndroidManifest.xml`、`res/xml/file_paths.xml`、`res/values*/installer_extra.xml` | `[已确认]`；`InstallMethodsTest` 17 项；真机 Shizuku/第三方/Root `[未验证]` |
| 主页排序 + 删除文件夹分组 | 新增 `AppSort`（5 种，默认名称 A → Z，置顶始终最前）与纯函数 `sortApps`；`Settings.sortMode` 持久化并随备份导出，旧 `pinned_first` 与未知值归一化为 `name_asc`；排序仅在 `ObtainXViewModel.appStates` 单点计算；主页顶栏排序按钮 + 列表上方「排序：<当前方式>」入口打开排序对话框；删除 `CategoryManager.kt`、`CategoriesTest.kt`、`categories.xml`，列表/添加/详情/备份/字符串不再有分类字段或 UI，旧备份 `category`/`categories` 导入时忽略 | `data/AppSorting.kt`、`data/Models.kt`、`data/AppStore.kt`、`data/BackupCodec.kt`、`ObtainXViewModel.kt`、`ui/AppListScreen.kt`、`ui/Components.kt`、`ui/AddAppScreen.kt`、`ui/AppDetailScreen.kt`、`ui/BackupScreen.kt`、`res/values*/strings.xml` | `[已确认]`；`AppSortingTest` 10 项、`BackupCodecTest` 7 项 |

**v3 验证（2026-12-24）**：

- `:app:testDebugUnitTest --rerun`：**79/79 通过，0 跳过，0 失败**（11 个测试类，明细见 §10.1 与 RELEASE.md「v3 验证记录」）。
- `:app:assembleDebug` 成功；`aapt2 dump badging`：`dev.bikram.obtainx`、versionCode 30000、versionName v3、minSdk 26、compileSdk 37。
- 字符串：`values` 与 `values-zh-rCN` 各 306 个键、键集合一致（分类相关键已删除，安装方式相关键在 `installer_extra.xml`）。
- Release 正式签名已完成（2026-12-24 15:03）：通过 `OBTAINX_*` 环境变量注入 `signing/obtainx-release.jks` 后 `:app:assembleRelease` 成功，`apksigner verify` 确认 v2/v3 签名通过，证书 SHA-256 `0caefb073a5ff7d179fd2ffcd9a766b6242006f9bb98e177d4e6465cec7b8fe1` 与原正式包一致。
- 未做：真机/模拟器端到端验证（Shizuku 授权与流式安装（不含静默卸载，卸载走系统确认）、第三方安装器交接与返回刷新、Root 安装/卸载、排序切换、主题切换、旧备份回导）。

**v3 新增 / 变更文件**：

| 文件 | 类型 | 说明 |
| --- | --- | --- |
| `data/AppSorting.kt` | 新增 | `enum AppSort(id)`、`DEFAULT = NAME_ASC`、`LEGACY_PINNED_FIRST_ID`、`fromId`、`sortApps(states, sort)` |
| `data/ShizukuInstaller.kt` | 新增 | Shizuku 状态流（未安装/未运行/未授权/已授权）、权限请求、`install(apk)` 流式安装（120 秒超时，超时/取消销毁进程并回收管道线程）、`openManager`；不提供静默卸载 |
| `data/ThirdPartyInstaller.kt` | 新增 | `ThirdPartyInstall` 纯函数（候选过滤、`actionFor`、`retain`、`cleanup`、APK 副本 24h）、`availableInstallers()`、`launch`、`ThirdPartyChooserActivity` |
| `data/InstallCoordinator.kt` | 新增 | 单入口安装协调：队列、系统安装权限请求、按 `InstallMethod` 分派系统/Shizuku/Root/第三方、包名不匹配与目标变更检测、`HandedOff` |
| `data/Models.kt`、`data/AppStore.kt`、`data/BackupCodec.kt` | 修改 | 删除 `category`/`paletteStyle`/`keyColorIndex`；新增 `InstallMethod`、`Settings.installMethod`、`thirdPartyInstallerPackage`、`sortMode`；主题归一化；备份兼容旧字段 |
| `ObtainXViewModel.kt` | 修改 | 经 `InstallCoordinator` 安装；`appStates` 单点排序；Shizuku/第三方/Root 状态流；`updateSettings` 同步 `rootInstall` 与触发检测；卸载按安装方式分派（仅 Root 且可用时走 `su`，其余走系统 `ACTION_DELETE`） |
| `ui/AppListScreen.kt`、`ui/Components.kt` | 修改 | 排序按钮与排序对话框；删除分类筛选、分类徽标；`appSortLabel()` |
| `ui/SettingsScreen.kt` | 修改 | 安装方式下拉 4 项、Shizuku 状态行、首选第三方安装器下拉与刷新、Root 状态行；外观仅主题/语言/模糊 |
| `ui/Theme.kt`、`ui/AddAppScreen.kt`、`ui/AppDetailScreen.kt`、`ui/BackupScreen.kt` | 修改 | 去除 Monet；去除分类输入/徽标/统计 |
| `AndroidManifest.xml`、`res/xml/file_paths.xml` | 修改/新增 | Shizuku 权限与 Provider、`REQUEST_INSTALL_PACKAGES`、`ThirdPartyChooserActivity`、FileProvider |
| `data/CategoryManager.kt`、`res/values*/categories.xml`、`CategoriesTest.kt` | 删除 | 文件夹/分类分组功能整体移除 |
| `app/build.gradle.kts` | 修改 | 版本 30000 / `v3`；新增 `dev.rikka.shizuku:api:13.1.5`、`dev.rikka.shizuku:provider:13.1.5` |
| 测试 | 新增/修改 | `AppSortingTest` 10、`InstallMethodsTest` 17、`ThemeSettingsTest` 6；`BackupCodecTest` 7、`InstallQueueTest` 8、`RootInstallerTest` 5 等更新，合计 79 |
| 文档 | 修改 | `VERSION.md`、`docs/RELEASE.md`、本文档 §0.7 与相关章节同步到 v3 |

---

### 0.8 Release 自动版本（2026-12-26，v4.2 起）

> 完整策略、并发与重试步骤、CI 触发方式见 [RELEASE.md](RELEASE.md)「Release 自动版本」；版本列表见 [VERSION.md](../VERSION.md)。本节记录开发侧要点。

- **问题**：`app/build.gradle.kts` 的 `defaultConfig` 固定写 `versionCode = 30001`、`versionName = "v4"`，`v4` 与 `v4.1` 两个标签都用了 30001；只跑 `:app:assembleRelease` 会得到与已发布包相同的 versionCode（无法覆盖安装或造成更新比较异常）。手工改常量再提交又有冲突与忘改风险。
- **版本真源**：Git 标签 `v4.<N>`（annotated tag，N≥1）。`versionName = "v4.<N>"`，`versionCode = 30000 + N`。遗留 `v4` / `v4.1` 只占基线序号 1（30001），所以第一个自动分配是 `v4.2` / `30002`，永远高于已发布基线。非 `v4.<N>` 的标签（`v2.37.0-miuix-23701`、`v3` 等）不参与；遗留 `v4` 不能被 `resolve`。
- **唯一入口**：`scripts/release-version.sh`（`allocate [--trigger <name>]`、`resolve --tag <v4.N>`），stdout 输出 `versionName=`、`versionCode=`、`versionTag=`。
  - `allocate`：先尽力 `git fetch --tags origin` 同步远端标签（`OBTAINX_RELEASE_SKIP_FETCH=1`、无 origin、fetch 失败都只在 stderr 警告）；取本地最大序号 +1（至少 2），用 `git -c user.name=... tag -a v4.<N> -m ... HEAD` **原子创建**。若 `refs/tags/v4.<N>` 已存在（并发进程/其它克隆刚创建）则顺延尝试下一个；遇到 Git 引用锁则短暂重试同一序号（最多 40 次）；绝不覆盖、删除或复用已有标签。标签消息为 `Obtain-Next release allocation` 并记录 `versionName=`、`versionCode=`、`versionTag=`、`trigger=`（`gradle`、`build-release.sh` 或 `github-actions:<run_id>`）。**从不推送**。
  - `resolve --tag v4.<N>`：只解析已存在的标签（缺失时再尝试 fetch 一次），不分配、不改任何引用；非法名（含旧 `v4`）直接报错。
- **Gradle（`app/build.gradle.kts`）**：`defaultConfig` 保留 30001 / `v4` 给 Debug 与 JVM 单测用；`androidComponents.onVariants` 只对 `variant.buildType == "release"` 用 `variant.outputs.forEach { output.versionName.set(provider { ... }); output.versionCode.set(provider { ... }) }`。provider 在 AGP 实际打包、读取产物版本时（晚于配置阶段）求值：环境变量 `OBTAINX_RELEASE_TAG` 非空则 `resolve --tag`，否则 `allocate --trigger gradle`。同一 Gradle 调用内结果缓存在同一 Pair，保证名称与 code 来自同一次分配；脚本失败或输出非法会抛 `GradleException`，不回退到固定版本。Debug 不读这些 provider，始终 `v4` / `30001`，不产生标签。
- **发布脚本（`scripts/build-release.sh`）**：在注入签名变量之后、Gradle 之前分配（`OBTAINX_RELEASE_TAG` 非空时解析）并导出 `OBTAINX_RELEASE_TAG`；构建后读 `app/build/outputs/apk/release/output-metadata.json` 核对 `versionName` / `versionCode` 与分配值一致，再复制 `../Obtain-Next-v4.<N>-arm64-v8a-release.apk` 并打印 SHA-256。分配发生在测试/编译/签名之前；本地任一步失败不会删除标签，同一克隆内该编号已被占用（重试跳号正常），但尚未共享，只有成功推送到共享远端后才保证永久消耗。
- **失败重试**：重跑同一标签用 `OBTAINX_RELEASE_TAG=v4.<N> ./scripts/build-release.sh`（或直接带该变量 `./gradlew :app:assembleRelease`），不再分配；不带变量再跑会得到下一个编号。CI 空 `tag` dispatch 若在 `git push` 标签失败时会在测试/构建前退出（无 APK/artifact），标签随临时 runner 销毁，不保证消耗，下次 dispatch 可能重新分配同一编号，重新 dispatch 即可。标签成功推送到共享远端后编号才永久消耗，之后 CI 重跑同一 tag 即同一版本。已发布版本永不复用 versionCode。
- **CI（`.github/workflows/release.yml`）**：`push` 标签 `v4.*` 时 `resolve` → 测试 + `:app:assembleRelease` → 核对 `output-metadata.json` → 上传 artifact `obtain-next-release-v4.<N>`（APK + `output-metadata.json`）；`workflow_dispatch` 且 `tag` 留空时在 CI 上 `allocate --trigger github-actions:<run_id>` 并**非强制** `git push origin refs/tags/v4.<N>`（只有推送成功、远端已持久化该标签才继续构建；推送失败则 job 立即失败退出，不构建不上传，编号不保证消耗），填 `tag` 时只 `resolve`。`concurrency: group: obtain-next-release`、`cancel-in-progress: false` 串行化全部 Release 运行；`GITHUB_TOKEN`（`permissions: contents: write`）推送的标签不会递归再次触发 workflow。workflow 用 `fetch-depth: 0` 检出全部标签，不接触签名密钥，无签名环境时产物为未签名包。**未在 GitHub Actions 实跑**（本机离线），步骤命令与本地验证等价。
- **对齐与发布**：本地构建只创建标签，不推送、不改文档、不提交。验收通过后 `git push origin v4.<N>` 即发布并触发 CI；GitHub Release 使用同一 tag 与校验过版本元数据的 APK；随后手工更新 `VERSION.md`、`docs/RELEASE.md` 记录。离线或陈旧克隆发生同名标签冲突时不得 `--force` 推送，`git fetch --tags origin` 后换下一个编号（步骤见 RELEASE.md）。
- **仍需手改的内容**：自动版本只管 `versionName` / `versionCode`。若要对齐新的上游功能版本，仍需按需手工修改 `HttpClient.USER_AGENT`、关于页/Settings 展示文案等；若版本线/编号规则要升级（例如 `v5`），需改 `scripts/release-version.sh` 的 `TAG_PREFIX` / `CODE_BASE` / `BASELINE_SEQ` 并同步文档、CI 触发模式及 §7.1 矩阵。
- **验证（2026-12-26，本地 `--offline`）**：`:app:assembleDebug` → 元数据 30001 / `v4`，不新增标签；第一次 `:app:assembleRelease` → 分配 `v4.2`，元数据与 `aapt2 dump badging` 均为 30002 / `v4.2`；第二次 → `v4.3` / 30003；`OBTAINX_RELEASE_TAG=v4.2` → 回到 30002 / `v4.2` 且不新增标签；文档更新后的 `:app:assembleRelease` → 分配 `v4.4` / 30004（元数据与 badging 一致）；评审修订后复核 `:app:assembleRelease` → 分配 `v4.5` / 30005（`output-metadata.json` 一致），`:app:assembleDebug` 仍为 30001 / `v4` 且不新增标签；临时克隆 8 路并发 `allocate` → `v4.2`–`v4.9` 八个互异编号全部成功。本仓库现有本地标签 `v4.2`、`v4.3`、`v4.4`、`v4.5` 为本次验证创建并占用（仅本地标签，未推送到共享远端），不是已发布版本。

---

## 1. 项目定位与功能范围

### 1.1 项目定位

**Obtain-Next** 是 [ObtainX](https://github.com/bikram-agarwal/ObtainX) 的原生 Android 重写版。它直接从应用发布源跟踪 Android 应用更新，使用独立包名 `dev.bikram.obtainnext`，可与上游应用并存；以 Kotlin、Jetpack Compose 和 [miuix](https://github.com/compose-miuix-ui/miuix) 实现界面。

- 上游 ObtainX 是 Flutter 应用（`lib/` 下约 165 个 Dart 文件），无法直接复用 miuix（Kotlin/Compose Multiplatform 库），因此本项目属于**功能等价的子集重写**，不是原仓库的 UI 层替换分支。
- 应用形态：单 Activity、单 ViewModel、无第三方导航库/DI 框架的轻量 Compose 应用；数据全部保存在本机（SharedPreferences + 应用私有目录），无自建后端。
- 版本标识：`versionName = "v3"`、`versionCode = 30000`（v3 更新，基线为上游 2.37.0 版本线 23701）`[已确认]`。

### 1.2 功能范围

| 能力域 | 已实现能力 | 状态 | 主要代码位置 |
| --- | --- | --- | --- |
| 应用跟踪列表 | 卡片列表、固定顺序（置顶优先，分别按更新状态及名称排序）、空状态引导、更新数角标 | `[已确认]`（排序有 JVM 单测）；真机 `[未验证]` | `ui/AppListScreen.kt`、`data/AppSorting.kt`、`ObtainXViewModel.appStates` |
| 添加应用 | 自动识别来源、解析并入库、预发布开关、高级选项（显示名覆盖、版本正则、APK 过滤正则；分类输入已删除）、重复 URL 拦截 | `[已确认]`；GitHub、F-Droid 基线 `[已验证]` | `ui/AddAppScreen.kt`、`ObtainXViewModel.addApp` |
| 来源解析 | GitHub Releases、F-Droid、GitLab Releases、Codeberg/Gitea Releases、直链 APK、HTML 页 `.apk` 链接 | `[已确认]`；GitHub/F-Droid `[已验证]`；GitLab/Codeberg/直链/HTML 仅核对过接口形态或静态逻辑，`[未验证]` 端到端 | `data/Sources.kt` |
| 更新检测 | 自然版本号比较、预发布/草稿过滤、跳过指定版本、启动时静默全量检查、下拉刷新全量检查、单个检查、全部更新 | `[已确认]`；全量/单个 `[已验证]`；`updateAll` 逻辑 `[未验证]` 端到端 | `data/VersionCompare.kt`、`ObtainXViewModel.refreshAll/refreshApp/updateAll` |
| 下载与安装 | 流式下载含进度、APK ZIP 头校验、解析 APK 包名/版本、四种安装方式（系统安装器 `PackageInstaller` 会话、Shizuku 静默安装（仅安装，不提供静默卸载；超时/取消销毁进程并清理管道）、第三方安装器交接、Root `su` 可选）、未知来源权限引导与恢复后续装、安装结果回调；第三方交接记为 `HandedOff` | `[已确认]`（JVM 单测覆盖方法分派与第三方保留/清理）；真机四种方式 `[未验证]` | `data/Installer.kt`、`data/InstallCoordinator.kt`、`data/ShizukuInstaller.kt`、`data/ThirdPartyInstaller.kt`、`ObtainXViewModel` |
| 应用详情 | 版本信息卡、状态徽标、Release Notes、选项编辑弹窗、删除确认弹窗、打开应用、卸载（系统界面 / Root（su），Shizuku 与其余方式均走系统界面；Root 失败或不可用回退系统界面）、打开源页面、复制 APK 链接；分类徽标与分类编辑已删除 | `[已确认]` | `ui/AppDetailScreen.kt` |
| 外观主题 | 3 种主题模式（System/Light/Dark）、miuix 组件随主题联动；已去除 Monet 动态取色/调色板/强调色种子 | `[已确认]` | `ui/Theme.kt`、`ui/SettingsScreen.kt` |
| 设置 | 主题三项、语言、模糊开关、启动检查开关、新应用默认预发布开关、立即检查全部、安装方式（系统安装器 / Shizuku / 第三方安装器 / Root，含 Shizuku 状态与授权、首选第三方安装器与刷新、Root 状态）、关于与外部链接 | `[已确认]` | `ui/SettingsScreen.kt` |
| 备份/恢复 | SAF 选择位置导出 JSON、导入合并去重（支持本应用格式与 Obtainium/ObtainX 导出格式）；不含分类字段与设备级安装偏好，旧备份中的 `category`/`categories`/`rootInstall` 等被忽略 | `[已确认]`（`BackupCodecTest` 7 项） | `ui/BackupScreen.kt`、`data/BackupCodec.kt`、`ObtainXViewModel.buildBackupJson/importBackup*` |

### 1.3 明确不包含（与上游 ObtainX 的差距）

以下能力在上游 README/源码中存在，但**本仓库没有实现**，开发时不要假设可用：除 6 类外的其它应用商店源（APKPure、APKMirror、Aptoide、酷安、华为/三星/vivo 商店、RustStore、Telegram 等）、批量从设备已安装应用导入、F-Droid 仓库搜索、On-Demand Only 模式、左右滑动行手势、自定义/备份应用图标、构建验证与 VirusTotal 扫描、GitHub Stars 导入、应用自身的自更新。说明：后台检查与通知、删除撤销 Snackbar、GitHub Token、深色启动背景、Root 静默安装已在基线/增量中实现；Shizuku 与第三方安装器在 v3 实现；分类/文件夹分组（含动态文件夹与自动分类规则）在 v3 整体删除，不是“未实现”，也不应恢复。

---

## 2. 目录结构与入口

### 2.1 目录树（`[已确认]`）

```
Obtain-Next/
├── settings.gradle.kts            # 单模块工程，rootProject "Obtain-Next"，include(":app")
├── build.gradle.kts               # 仅声明 AGP / Compose 编译器插件版本（apply false）
├── gradle.properties              # JVM 内存、并行、缓存、AndroidX、Kotlin 代码风格
├── .gitignore                     # 排除本地配置、签名和构建输出
├── gradle/wrapper/                # Gradle Wrapper 9.9.4（distributionUrl 指向腾讯镜像）
├── gradlew / gradlew.bat
└── app/
    ├── build.gradle.kts           # 模块配置与依赖（详见 §7）
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── java/dev/bikram/obtainnext/
        │   │   ├── MainActivity.kt          # 唯一 Activity + 根 Composable ObtainXApp（275 行）
        │   │   ├── ObtainXViewModel.kt      # 全部业务状态与操作（619 行）
        │   │   ├── data/
        │   │   │   ├── Models.kt            # 数据模型与枚举（72 行）
        │   │   │   ├── AppStore.kt          # SharedPreferences JSON 持久化（178 行）
        │   │   │   ├── Sources.kt           # HTTP 客户端 + 6 类来源解析（445 行）
        │   │   │   ├── Installer.kt         # 下载、安装、结果广播接收器（163 行）
        │   │   │   ├── VersionCompare.kt    # 版本号比较算法（126 行）
        │   │   │   └── ImageLoader.kt       # 远程图标/已安装图标内存缓存（73 行）
        │   │   └── ui/
        │   │       ├── Theme.kt             # 主题、配色模式（跟随系统/浅色/深色）
        │   │       ├── Components.kt        # AppIcon / StatusBadge / FilterChip（88 行）
        │   │       ├── AppListScreen.kt     # 首页列表（377 行）
        │   │       ├── AddAppScreen.kt      # 添加页（253 行）
        │   │       ├── AppDetailScreen.kt   # 详情页 + 两个弹窗（503 行）
        │   │       ├── BackupScreen.kt      # 备份页（139 行）
        │   │       └── SettingsScreen.kt    # 设置页（124 行）
        │   └── res/
        │       ├── drawable/ic_launcher_foreground.xml
        │       ├── mipmap-anydpi-v26/ic_launcher.xml
        │       └── values/{colors.xml,strings.xml,themes.xml}
        └── test/java/dev/bikram/obtainnext/
            └── VersionCompareTest.kt        # 版本比较 JVM 单测（38 行）
```

> 行数为 2026-12-23 基线统计，仅用于评估模块体量；工程根目录下若出现 `build/`、`app/build/` 为构建产物，不属于源码。

### 2.2 应用入口与 Android 组件

- **Application**：`AndroidManifest.xml` 未指定 `android:name`，使用系统默认 `Application`；**没有自定义 Application 类**，没有全局初始化逻辑 `[已确认]`。
- **Activity**：`dev.bikram.obtainnext.MainActivity`（`exported=true`，`windowSoftInputMode=adjustResize`，LAUNCHER 入口；没有处理外部 URL 的 `VIEW` intent-filter）`[已确认]`。
  - `onCreate`：`enableEdgeToEdge()` → `setContent { ObtainXTheme(settings) { ObtainXApp(vm) } }`，其中 `vm` 通过 `androidx.activity.viewModels()` 获取 `ObtainXViewModel` `[已确认]`。
  - `onResume`：调用 `vm.onAppResume()`（刷新已安装版本；若存在因缺少"安装未知应用"权限而挂起的安装且权限已授予，则续接安装）`[已确认]`。
- **BroadcastReceiver**：`dev.bikram.obtainnext.data.InstallResultReceiver`（`exported=false`，清单静态注册），接收 `PackageInstaller` 会话的 `PendingIntent` 广播，转发为应用内 `InstallBus` 事件 `[已确认]`。
- **权限**：声明 `INTERNET`、`REQUEST_INSTALL_PACKAGES`、`QUERY_ALL_PACKAGES`、`POST_NOTIFICATIONS` 和 Shizuku `API_V23`。不申请存储权限（备份走 SAF）。`PermissionDialog` 负责首次引导与「设置 → 应用权限」入口；`PermissionHelper` 将首次引导关闭及通知申请记录存入本机 `permission_guide` 偏好，不随 JSON 迁移。Android 13+ 的通知权限仅在用户点击后申请，拒绝后改为系统设置入口。后台检查仍需单独开启。
- **包可见性**：用户跟踪的包名事先未知，可能没有启动器，因此声明 `QUERY_ALL_PACKAGES`，不是动态权限。权限页在 IO 线程检测应用列表，只展示可读、仅系统应用或受限，不保留列表。厂商系统可能仅返回部分包，无法保证任一特定包可见；MIUI / HyperOS 用户可从应用详情调整「获取应用列表」。返回前台通过 `onAppResume` 复查权限及跟踪包版本。
- **页面导航**：无 Navigation 组件、无多 Activity。`ObtainXApp` 内用两个 `rememberSaveable` 状态驱动：`tab: Int`（0 Apps / 1 Add / 2 Backup / 3 Settings）与 `detailId: String?`（非空时展示详情页并隐藏底部导航栏）`[已确认]`。

### 2.3 资源文件

| 文件 | 作用 |
| --- | --- |
| `values*/strings.xml`、`values*/permissions.xml` 等 | 中英双语资源；`app_name = Obtain-Next`，权限引导独立维护 |
| `values/themes.xml` | `Theme.ObtainNext`，继承自 `BaseTheme.ObtainNext`，透明状态栏/导航栏，`windowBackground` 使用 `launch_background` |
| `values/colors.xml` | `ic_launcher_background = #3482FF` |
| `drawable/ic_launcher_foreground.xml` | 自适应图标前景（白色下载箭头 + 托盘矢量） |
| `mipmap-anydpi-v26/ic_launcher.xml` | 自适应图标（minSdk 26，无传统 PNG 兜底） |

### 2.4 工程外工具链位置（本机环境，`[已确认]`）

工程本身不包含 JDK/Android SDK/Gradle，均位于 `~/Documents/workbuddy/tools/`：`jdk-21.0.13.1+2`（构建用 JDK 21）、`jdk-17.0.21.1+2`、`gradle-9.9.4/`、`sdk/`（`platforms/android-37.2`、`build-tools/37.0.0`、`platform-tools`、`emulator`、`system-images/android-36/google_apis/arm64-v8a`）。换机器开发时需重新准备（见 §7.5）。

---

## 3. 架构总览

### 3.1 分层

```
┌──────────────────────────────────────────────────────────────────────┐
│ 展示层 (ui/*.kt + MainActivity.kt)                                    │
│  Compose + miuix 组件；无本地业务状态（仅输入框草稿/弹窗开关等 UI 态）    │
│  MainActivity/ObtainXApp：Scaffold + SmallTopAppBar + NavigationBar   │
│  + SnackbarHost + BackHandler + 事件收集                               │
└───────────────▲───────────────────────────────┬──────────────────────┘
                │ StateFlow (collectAsState)     │ 用户回调 → vm.xxx()
┌───────────────┴───────────────────────────────▼──────────────────────┐
│ 状态/业务编排层 (ObtainXViewModel.kt, AndroidViewModel)                │
│  appStates 派生、检查/下载/安装/导入导出/设置 全部入口                   │
└───────────────▲───────────────────────────────┬──────────────────────┘
                │ Flow                           │ 调用
┌───────────────┴───────────────────────────────▼──────────────────────┐
│ 数据层 (data/*.kt)                                                    │
│  AppStore(持久化) │ SourceResolver(网络/解析) │ Installer(下载/安装)    │
│  VersionCompare(纯算法) │ ImageLoader/InstalledIconCache(图标缓存)     │
└──────────────────────────────────────────────────────────────────────┘
```

### 3.2 依赖约束（现状，`[已确认]`）

- `data/*` 除 `ImageLoader.kt` 中的 `@Composable rememberRemoteImage` 外**不依赖 UI 层**；不依赖 ViewModel。
- `ui/*` 通过参数接收 `ObtainXViewModel` 或状态/回调；`AddAppScreen` 是唯一直接调用数据层的界面（`SourceResolver.describeSource` 用于输入时预览来源），属当前既成事实，扩展时注意别扩大这类跨层调用。
- `MainActivity` 同时依赖 `ObtainXViewModel`、`ui/*` 和 `data.UpdateStatus`。
- 无仓库层接口/抽象（无 `interface` 注入点），网络、存储均为具体实现（`object`/`class`）；如需替换实现需自行引入接口。

### 3.3 数据流与状态载体

| 载体 | 类型 | 定义位置 | 消费方 |
| --- | --- | --- | --- |
| `apps` | `StateFlow<List<TrackedApp>>` | `AppStore`，ViewModel 透出 | ViewModel、`BackupScreen` |
| `settings` | `StateFlow<Settings>` | `AppStore`，ViewModel 透出 | `MainActivity`（主题/默认预发布）、`BackupScreen` |
| `appStates` | `StateFlow<List<AppUiState>>` | `ObtainXViewModel`（`combine(apps, installedVersions)`，`SharingStarted.Eagerly`） | `ObtainXApp` → 各页面 |
| `installedVersions` | `MutableStateFlow<Map<String, String?>>`（key=packageName） | `ObtainXViewModel` | `appStates` |
| `refreshing` / `checking` / `busyInstalling` | `StateFlow<Boolean>` / `StateFlow<Set<appId>>` | `ObtainXViewModel` | 顶栏/列表/详情按钮禁用与进度态 |
| `downloadProgress` / `downloading` | `StateFlow<Map<appId, Float>>` / `StateFlow<Set<appId>>` | `Installer`，ViewModel 透出 | 列表/详情进度展示 |
| `messages` | `SharedFlow<String>`（`extraBufferCapacity=16`） | `ObtainXViewModel` | `ObtainXApp` → Snackbar |
| `events` | `SharedFlow<UiEvent>`（`extraBufferCapacity=8`） | `ObtainXViewModel` | `ObtainXApp`（目前仅 `RequestInstallPermission`） |
| `InstallBus.events` | 全局 `MutableSharedFlow<InstallEvent>`（容量 32） | `data/Installer.kt` | `ObtainXViewModel.init` 中收集 |

---

## 4. 核心模块职责

### 4.1 `MainActivity.kt`（含 `ObtainXApp`）

- 承载 `ObtainXViewModel`（`by viewModels()`）并套 `ObtainXTheme(settings)`。
- `ObtainXApp(vm)` 负责：
  - `rememberSaveable { mutableIntStateOf(0) }` 保存 `tab`，`rememberSaveable { mutableStateOf<String?>(null) }` 保存 `detailId`。
  - 收集 `vm.messages` → `SnackbarHostState.showSnackbar`；收集 `vm.events` → `RequestInstallPermission` 时弹 Snackbar 并调用 `vm.openInstallPermissionSettings()`。
  - `LaunchedEffect(detailId, detailState)`：详情对应的应用被删除后自动清空 `detailId` 返回列表。
  - 两个互斥 `BackHandler`：详情页返回列表；非首页 Tab 返回 Apps Tab（其余情况交给系统）。
  - 顶栏：详情态用 `SmallTopAppBar(标题=应用名, 副标题=已安装/最新版本, 返回按钮, 刷新按钮)`；列表态 Actions 为"刷新全部"和"全部更新"（后者仅 `updateCount > 0 && !refreshing` 可用）；其它 Tab 用固定标题。
  - 底部 `NavigationBar`：Apps（`GridView` 图标 + 更新数 `Badge`，>99 显示 `99+`）、Add（`Add`）、Backup（`Backup`）、Settings（`Settings`）；仅 `detailId == null` 时显示。
  - 内容区：`detailState != null` → `AppDetailContent`，否则按 `tab` 渲染 `AppListContent` / `AddAppContent` / `BackupContent` / `SettingsContent`；外层 `Box.padding(innerPadding)`。
- 图标使用 miuix 符号：`MiuixIcons.Symbol.X.toImageVector()`（导航）与 `rememberSymbolPainter(MiuixIcons.Symbol.X)`（顶栏/卡片内）`[已确认]`。

### 4.2 `ObtainXViewModel.kt`

构造时创建 `AppStore(app)` 与 `Installer(app)`。`init` 中：收集 `InstallBus.events`、执行 `refreshInstalledVersions()`，若 `checkOnLaunch && apps 非空` 则 `delay(500)` 后 `refreshAll(silent = true)` `[已确认]`。

**状态判定规则**（`appStates` 的 `combine` 内，`[已确认]`）：

1. `TrackedApp.uiState` 仅按有效包名读取 `installedVersions` 中的本机版本，不回退到备份或历史缓存。未查询、不可见、无权限、无包名以及空白或字面量 `null`、`undefined` 均视为无有效安装版本。列表、详情、批量更新和后台通知使用相同判定。
2. 状态：
   - `installed == null` → `NOT_INSTALLED`；
   - `latestVersion == null` → `UP_TO_DATE`（尚无远端数据，视作无更新提示）；
   - `latestVersion == skipVersion` → `UP_TO_DATE`；
   - `VersionCompare.isNewer(latestVersion, installed)` → `UPDATE_AVAILABLE`；
   - 否则 `UP_TO_DATE`。
3. 固定顺序：置顶在前；置顶和非置顶分别按有更新、已安装、未安装排列，同组按名称升序（不区分大小写，同名保持输入顺序）。

**公开方法一览**（详见 §6.2）：`refreshInstalledVersions`、`onAppResume`、`refreshApp`、`refreshAll`、`addApp`、`updateOptions`、`setIncludePrereleases`、`togglePin`、`skipVersion`、`deleteApp`、`downloadAndInstall`、`updateAll`、`openApp`、`openUrl`、`uninstallApp`、`openInstallPermissionSettings`、`buildBackupJson`、`importBackup`、`updateSettings`、`exportBackup`、`importBackupFrom`。

**内部实现要点**：

- `applyRelease(cur, rel)`：把 `AppRelease` 合并进 `TrackedApp`（空字符串字段不覆盖旧值；`iconUrl` 仅远端非空时覆盖；清空 `lastError`；写入 `lastCheckedAt`）。
- `performDownloadAndInstall(appId)`（`private suspend`）：委托 `InstallCoordinator.install(appId)`（见 §5.3 链路 4）；`busyInstalling` 由 `InstallQueue` 维护；旧的 `pendingInstall` 暂存已移除，系统安装权限由 `InstallCoordinator` 内的 `InstallPermission` 请求并在返回前台后继续。
- `onInstallEvent`：成功 → 写 `installedVersion`（事件 version 为空时回退 `latestVersion`）、清 `lastError`、`InstalledIconCache.clear()`、`refreshInstalledVersions()`、发 Snackbar；`HandedOff`（APK 已交给第三方安装器）→ 不写 `installedVersion`、仅提示 `msg_install_handed_off`，回到前台由 `onAppResume` 刷新真实已装版本；失败 → 清图标缓存并发 Snackbar，不修改已安装版本。
- `refreshAll`/`updateAll` 均有 `if (refreshing.value) return` 防重入；`refreshApp` 用 `checking` 集合按 id 防重入；`performDownloadAndInstall` 用 `busyInstalling` + `downloading` 防重入。
- `deleteApp` 仅移除跟踪记录，**不会卸载已安装应用**，也无撤销。
- `skipVersion` 为切换语义：当前 `skipVersion == latestVersion` 时再次点击会取消跳过。

### 4.3 `data/Models.kt`

定义 `SourceType`、`TrackedApp`、`AppRelease`、`Settings`、`InstallMethod`、`UpdateStatus`、`AppUiState`、`SourceException`（字段详见 §6.1）。`sortApps(states)` 位于 `data/AppSorting.kt`。

### 4.4 `data/AppStore.kt`

- 存储：`context.getSharedPreferences("obtainx_store", MODE_PRIVATE)`，两个键：`apps_json`（`List<TrackedApp>` 的 JSON 数组字符串）、`settings_json`（`Settings` 的 JSON 对象字符串）`[已确认]`。
- 读写：构造时同步加载到 `MutableStateFlow`；每次 `upsert/update/remove/replaceApps/updateSettings` 在 `synchronized(lock)` 内更新内存状态并 `prefs.edit().putString(...).apply()` 全量重写（异步落盘）`[已确认]`。
- `update(id, transform)` 找不到 id 时静默返回。
- 序列化在 `companion object`：`newId()`（`UUID.randomUUID().toString()`）、`appToJson`、`appFromJson`、`settingsToJson`、`settingsFromJson`。
- `appFromJson` 解析容错：`sourceType` 非法枚举值回退 `HTML`；字符串字段 `strOrNull` 把空串/缺省/`null` 统一为 `null`；`addedAt` 缺省取当前时间；其余按字段默认值。
- **注意**：`AppStore.kt` 内还保留了一个未被调用的私有扩展 `JSONObject.optNullableString`，无副作用，可在清理时移除。

### 4.5 `data/Sources.kt`

包含 `object HttpClient` 与 `object SourceResolver`。

**HttpClient**：单例 `OkHttpClient`，`connectTimeout=20s`、`readTimeout=30s`、`callTimeout=45s`，跟随重定向与 SSL 重定向，`retryOnConnectionFailure(true)`；`USER_AGENT = "Obtain-Next/v3"`；`GITHUB_ACCEPT = "application/vnd.github+json"` `[已确认]`。

**来源识别顺序**（`detectSource(rawUrl)`，输入先 `trim()`，`[已确认]`）：

| 顺序 | 条件 | 结果 `SourceType` |
| --- | --- | --- |
| 1 | 匹配 `^https?://(www\.)?github\.com/{owner}/{repo}` | `GITHUB` |
| 2 | 匹配 `^https?://(www\.)?codeberg\.org/{owner}/{repo}` | `CODEBERG` |
| 3 | 匹配 `^https?://(www\.)?gitlab\.com/.+` 且不含 `gitlab.com/explore` | `GITLAB` |
| 4 | 匹配 `f-droid.org/(xx/)?packages/{pkg}`，或整体匹配包名正则 `^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$` | `FDROID` |
| 5 | 去掉 `?` 查询串后以 `.apk` 结尾（忽略大小写），或包含 `.apk?` | `DIRECT_APK` |
| 6 | 其它 | `HTML` |

`describeSource(rawUrl)` 返回用于 Add 页预览的英文名称（GitHub Releases / F-Droid / GitLab Releases / Codeberg Releases / Direct APK link / HTML page），空输入返回 `null`。

**统一入口**：`suspend fun fetch(app: TrackedApp): AppRelease`，在 `Dispatchers.IO` 上按 `app.sourceType` 分发。所有失败均抛出 `SourceException(message)`（英文消息，直接显示在 Snackbar/详情错误卡）。

**各来源实现**：

| 来源 | 请求 | 解析与选择规则 | 返回字段要点 |
| --- | --- | --- | --- |
| GitHub (`fetchGitHub`) | `GET https://api.github.com/repos/{owner}/{repo}/releases?per_page=50`（无 Token） | 仅取**第一页 50 条**；过滤 `draft` 与（未开预发布时的）`prerelease`；按 `published_at`（缺省 `created_at`）降序；取第一个具备"符合过滤器的 `.apk` asset"的 release；`chooseApk` 选分数最高者 | `version=tag_name`（经 `versionRegex`）；`name=repo`、`author=owner`；`iconUrl=https://github.com/{owner}.png?size=200`；`notes=body`；`releaseDate=published_at 前 10 位`；`apkSize=null` |
| F-Droid (`fetchFdroid`) | `GET https://f-droid.org/api/v1/packages/{pkg}`；再尽力 `GET https://f-droid.org/en/packages/{pkg}/` | 优先取 `suggestedVersionCode` 对应的版本项（若存在），否则取 `versionCode` 最大项；`apkUrl = https://f-droid.org/repo/{pkg}_{versionCode}.apk`；页面 HTML 用正则提取 `og:title`/`<title>`（取 `" | "` 前部分）作为名称、`og:image` 作为图标（回退 `repo/icons-640/{pkg}.png`）、`package-description` div 去标签作为 notes | `author="F-Droid"`、`packageName=pkg`、`versionCode` 有值、`releaseDate=null` |
| GitLab (`fetchGitLab`) | `GET https://gitlab.com/api/v4/projects/{URLEncoder.encode(path,"UTF-8")}/releases?per_page=30` | 仅 `gitlab.com`；路径为域名后的全部 path（去尾部 `.git`、`/-/...`）；取第一个含匹配 APK 链接的 release；链接取 `assets.links[]`，优先 `direct_asset_url`，回退 `url` | `version=tag_name`（缺省 `name`）；`name=路径末段`、`author=其余路径段连接（空则 "GitLab"）`；`iconUrl=null`；`releaseDate=released_at 前 10 位` |
| Codeberg (`fetchCodeberg`) | `GET https://codeberg.org/api/v1/repos/{owner}/{repo}/releases?limit=30`（Gitea API） | 过滤 `draft`/`prerelease`，按 `published_at` 降序，取第一个含匹配 APK asset 的 release；下载地址优先 `browser_download_url`，回退 `url` | 同 GitHub 结构；`iconUrl=null` |
| 直链 APK (`fetchDirectApk`) | 先 `HEAD url`，失败则 `GET` 带 `Range: bytes=0-0` | 取最终 URL 的文件名；`version` = 文件名中提取的版本号，否则 `build-` + (`ETag` ?: `Last-Modified` ?: finalUrl) 哈希前 8 位；`apkSize` 取 `Content-Length`（>0 时） | `name` = 文件名去 `.apk`、去版本及之后内容、分隔符转空格、首字母大写（空则 "Direct APK"）；`author=host`；`releaseDate=Last-Modified` |
| HTML (`fetchHtml`) | `GET url`，正则查找 `href="...apk..."`（忽略大小写），用 `URI.resolve` 解析相对地址并去重 | 候选按文件名过滤 `.apk` + `apkFilterRegex`，`scoreApk` 取最高；`name` 取 `og:title`/`<title>`/host；`version`：先对 HTML 前 200,000 字符应用 `versionRegex`（仅当配置了该正则且结果与原文不同），否则从 APK 文件名提取版本，否则固定 `"latest"`；`iconUrl` 取 `<link rel="icon">` 解析结果，回退 `{scheme}://{authority}/favicon.ico` | `author=host`；`notes=null` |

**公共辅助规则**：

- `applyVersionRegex(raw, regex)`：正则**第一个匹配**生效，优先取捕获组 1（非空时），否则取整个匹配；未配置正则原样返回；非法正则抛 `SourceException("Invalid version regex: …")`。
- `matchesApkFilter(name, regex)`：忽略大小写的 `containsMatchIn`；非法正则抛 `SourceException("Invalid APK filter regex: …")`。
- `chooseApk(candidates, filter)`：先要求候选名（去查询串）以 `.apk` 结尾，再应用过滤器；`scoreApk` 评分：`arm64/aarch64/arm64-v8a` +100；`universal/noarch/all` +60；`armeabi/armv7/arm-v7/独立 arm 词` -50；`x86/x64` -80；`debug` -20；取最高分（同分取先出现者，`maxByOrNull` 语义）`[已确认]`。
- `extractVersionFromName(fileName)`：正则 `(?i)(?:^|[^a-z0-9])v?(\d+(?:[._]\d+){1,3})(?=$|[^0-9])`，结果把 `_` 换成 `.`（`public`，也被 Add 页逻辑间接依赖）。
- HTTP 错误映射（`handleResponse`）：404 → `Not found (404): url`；403/429 且 `X-RateLimit-Remaining: 0` → `API rate limit reached. Try again later.`；401/403 → `Access denied (code)…`；429 → `Too many requests (429)…`；其它 → `Request failed (code) for url`；网络异常 → `Network error: …`。
- `JSONObject.s(key)` 私有扩展用于规避 Android `org.json` 对 JSON `null` 返回字符串 `"null"` 的行为。

> `[待确认]` GitHub/GitLab/Codeberg/F-Droid 的接口字段与限流策略由第三方决定，可能随服务端调整而变化；F-Droid 页面 HTML 结构变化会导致名称/图标/说明提取失败（这些提取包在 `runCatching` 中，失败时回退包名与默认图标，不阻断流程）。

### 4.6 `data/Installer.kt`

- 常量：`ACTION_INSTALL_STATUS = "dev.bikram.obtainnext.action.INSTALL_STATUS"`、`EXTRA_APP_ID`、`EXTRA_VERSION`。
- `InstallEvent` 三种终态：`Success(appId, version, viaRoot=false, viaShizuku=false)`、`HandedOff(appId, version)`（已交给第三方安装器，不等于安装成功）、`Failed(appId, message)`；`InstallBus.events: MutableSharedFlow<InstallEvent>(extraBufferCapacity=32)`。
- `InstallResultReceiver : BroadcastReceiver`：校验 action；读取 `PackageInstaller.EXTRA_STATUS`：
  - `STATUS_PENDING_USER_ACTION`：取出 `Intent.EXTRA_INTENT` 并 `addFlags(FLAG_ACTIVITY_NEW_TASK)` 后 `startActivity`（系统安装确认页）；
  - `STATUS_SUCCESS`：`InstallBus.events.tryEmit(Success(appId, version))`；
  - 其它状态：`tryEmit(Failed(appId, friendlyInstallError(...)))`，`friendlyInstallError` 覆盖 ABORTED/BLOCKED/CONFLICT/INCOMPATIBLE/INVALID/STORAGE，缺省用系统 `EXTRA_STATUS_MESSAGE` 或 `status N`。
- `class Installer(context)`：
  - `progress: StateFlow<Map<appId, Float>>`、`downloading: StateFlow<Set<appId>>`。
  - `canInstall()` → `packageManager.canRequestPackageInstalls()`（失败默认 `false`）。
  - `suspend fun download(app): File`（`Dispatchers.IO`）：校验 `latestApkUrl`；下载到 `filesDir/apks/{appId}.apk.part`；总长取 HTTP `Content-Length`（>0）否则 `app.latestApkSize`，未知则不报百分比；64KB 缓冲；每累计 >128KB 或完成时更新一次进度；完成后校验前两字节为 `PK`（否则删除临时文件并抛 `SourceException("Downloaded file is not a valid APK")`）；重命名为 `{appId}.apk`；`finally` 移除 `downloading` 与 `progress` 条目。**没有断点续传、大小上限和哈希校验**。
  - `installApk(appId, version, file)`：`PackageInstaller.SessionParams(MODE_FULL_INSTALL)` + `setSize`；创建会话并写入 `base.apk`；目标为显式指向 `InstallResultReceiver` 的 `PendingIntent.getBroadcast(..., FLAG_UPDATE_CURRENT or FLAG_MUTABLE)`（携带 `EXTRA_APP_ID`、`EXTRA_VERSION`）；`session.commit(intentSender)`；随后 `session.use` 关闭会话。**不等待也不阻塞**，结果异步回流；系统安装确认/失败与否由 Receiver 反馈。

- `InstallQueue`（`data/InstallQueue.kt`）：按 appId 串行化并维护 `busyInstalling`；`InstallBatch` 记录同批授权拒绝与超时；`InstallPermission` 负责系统安装权限请求与返回前台后的续接。

### 4.6.1 `data/InstallCoordinator.kt`、`data/ShizukuInstaller.kt`、`data/ThirdPartyInstaller.kt`

- `InstallCoordinator.install(appId, batch)`：单入口安装。校验目标仍匹配（`TrackedApp.matches`：id/url/sourceType/packageName/latestApkUrl/latestVersion/latestVersionCode/预发布与正则/跳过版本；纯展示字段变化不失效，不匹配报 `install_target_changed`）→ 经 `installer.withDownload(app)` 下载并清理临时 APK → 解析 APK 元数据（无效 APK `err_not_valid_apk`、已知包名不匹配 `install_package_mismatch`）→ 按 `InstallMethod.fromId(settings.installMethod)` 分派：
  - `SHIZUKU`：`shizukuInstaller.install(file)` → `Success(viaShizuku=true)` / `Unavailable` → `install_shizuku_unavailable` / `Failed` → `install_shizuku_failed`。
  - `THIRD_PARTY`：`retainApkForThirdParty` 复制到 `filesDir/third_party_install/` → `thirdPartyInstaller.launch(retained, settings.thirdPartyInstallerPackage)` → 成功 `HandedOff`；无可用安装器则删除副本并 `install_no_third_party_app`，交接失败 `install_handoff_failed`。
  - `ROOT`：`rootAvailable` 为 null 时先检测；可用则 `rootInstaller.install(file)`，`Unavailable` 置 `rootAvailable=false` 并提示 `msg_root_unavailable_fallback` 后落入系统路径，`Failed` 报 `msg_root_install_failed`。
  - `SYSTEM`（以及 ROOT 不可用时的回退）：`installer.canInstall()` 为 false 时经 `InstallPermission` 请求授权（同批已拒绝则直接失败；超时 `install_permission_timeout`）；授权后 `installer.installApk`。
- `ShizukuInstaller`（`data/ShizukuInstaller.kt`）：`MANAGER_PACKAGE = moe.shizuku.privileged.api`，`DOWNLOAD_PAGE = https://github.com/RikkaApps/Shizuku/releases/latest`；状态以 `Shizuku.pingBinder()` 且服务运行 + `checkSelfPermission()` 已授权为准（Sui 等仅提供 binder 的环境同样适用）；`start()/stop()` 注册/注销 `Shizuku.OnBinderReceivedListener`、`OnBinderDeadListener`、`OnRequestPermissionResultListener`；`requestPermission()`（请求码 4107）、`openManager()`；**仅安装，不提供静默卸载**：`install(apk)` 以 `sh -c "pm install -S <size> -r -d"` 启动 Shizuku 远程 shell，把 APK 流式写入 stdin，并用守护线程并发排空 stdout/stderr，结果用 `RootCommand.parseResult` 解析。`ShizukuShell.timeoutFor` 为安装命令设置 120 秒超时、其他命令默认 60 秒（卸载命令的超时条目仅保留在纯函数命令策略中，UI 卸载不调用 Shizuku）；超时、协程取消或异常时在 `finally` 执行 `process.destroy()`、关闭 stdin/stdout/stderr 管道，并限时 `join` 等待/读/写线程，避免挂起占用全局安装队列。UI 的卸载仅 `InstallMethod.ROOT` 且 `rootAvailable` 时走 `RootInstaller`；Shizuku 与其他方式均打开系统 `ACTION_DELETE` 确认。
- `ThirdPartyInstaller`（`data/ThirdPartyInstaller.kt`）：`ThirdPartyInstall` 常量 `DIR_NAME="third_party_install"`、`MAX_AGE_MS=24h`、`MIME_TYPE="application/vnd.android.package-archive"`；`actionFor(supportsInstallPackage, supportsView)` 优先 `ACTION_INSTALL_PACKAGE`，否则 `ACTION_VIEW`；`candidates(uri)` 通过 `queryIntentActivities(MATCH_DEFAULT_ONLY)` 收集，`isThirdPartyCandidate(pkg, ownPackage, isSystemApp)` 排除自身、系统应用与已知系统/OEM 安装器包名；`retain(source, dir)`、`cleanup(dir, now, maxAgeMs)`、`retainApkForThirdParty`/`deleteRetainedApk`；`launch(apk, preferredPackage)` 在首选包命中时直接向该包授权并 `startTarget` 启动目标安装器；否则启动 `ThirdPartyChooserActivity`（清单注册，extra `apk_path`），用户选定后仅向所选包授权并启动。`startTarget` 设置 `setDataAndType(uri, MIME_TYPE)` + `FLAG_GRANT_READ_URI_PERMISSION | FLAG_ACTIVITY_NEW_TASK` 并 `grantUriPermission(pkg, uri, FLAG_GRANT_READ_URI_PERMISSION)`，失败时撤销授权；`probeUri()` 使用 FileProvider 探测候选。

### 4.7 `data/VersionCompare.kt`

`object VersionCompare`，纯 Kotlin 无 Android 依赖（可 JVM 单测）`[已确认]`：

- `compare(a, b): Int`、`isNewer(candidate, current)`、`normalize`（`trim` 后去掉开头单个 `v`/`V`）。
- 分词（`tokenize`）：按非字母数字字符（`.`、`-`、`_`、`+`、空格等）和数字/字母切换切分为 token 序列；例如 `1.0.0-rc1` → `[1, 0, 0, rc, 1]`。
- 逐位比较：数字 token 用 `BigInteger` 比较（忽略前导零，`2024.01 == 2024.1`）；文本 token 按以下规则：预发布关键字排名 `dev/snapshot/nightly/canary=0 < alpha/a=1 < beta/b=2 < pre/preview/m/milestone=3 < rc=4`，已知关键字低于未知文本；发行词 `final/release/stable/ga` 高于普通文本；其余按小写字典序。
- 数字 token 与文本 token 相遇时：数字侧视为更大（`1.0 > 1.0-beta`）。
- 公共前缀结束后，剩余 token 在较长一方：数字且非零 → 较长者更大，数字 0 则继续；文本以 `build`/`commit`/`sha` 开头 → 较长者更大（构建元数据）；发行词 → 继续（视作相等）；其它文本 → 较长者**更小**（如 `1.0.0 > 1.0.0-foss`、`1.0.0 > 1.0.0-rc1`）。
- `null`/空串：均空相等；`a` 空而 `b` 非空返回 -1；反之返回 1。

> 该算法为项目自研的 Obtainium 风格近似，不等同于上游 Obtainium 的完整版本比较实现；对特殊后缀（如日期版本、字母版本）可能给出不同结果 `[待确认]`。

### 4.8 `data/ImageLoader.kt`

- `object ImageLoader`：`LruCache<String, ImageBitmap>(96)` 内存缓存 + `failed` 集合避免重复请求失败 URL；`suspend load(url)` 用 OkHttp 拉取并 `BitmapFactory.decodeByteArray`（`Dispatchers.IO`）；`peek(url)` 同步取缓存。
- `@Composable rememberRemoteImage(url): ImageBitmap?`：先取缓存，`LaunchedEffect(url)` 异步加载；`url == null` 直接返回 `null`。
- `object InstalledIconCache`：`HashMap<String, ImageBitmap?>` 缓存已安装包图标（`PackageManager.getApplicationIcon` → `toBitmap(128,128)`），`clear()` 在安装成功/失败事件时被调用。
- 图标选择优先级由 `ui/Components.kt` 的 `AppIcon` 实现：已安装图标（`InstalledIconCache`）→ 远程 `app.iconUrl` → 名称首字母字母块。

### 4.9 UI 模块（`ui/*.kt`）

| 文件 | 导出符号 | 职责与要点 |
| --- | --- | --- |
| `Theme.kt` | `LocalAppDarkMode`、`themeModeLabels()`（3 项：跟随系统/浅色/深色）、`ObtainXTheme(settings, content)` | 由 `settings.themeMode`（经 `AppStore.normalizeThemeMode` 归一化到 0..2）构造 `ThemeController(colorSchemeMode, colorSpec = ThemeColorSpec.Spec2025)` 并包裹 `MiuixTheme(controller)`；不再包含 Monet 动态取色、调色板风格与强调色种子 `[已确认]` |
| `Components.kt` | 共享 UI 组件：`StatusBadge`、`AppIcon` |
| `AppListScreen.kt` | 主页卡片列表、搜索、下拉刷新、空状态与卡片操作。直接使用 `appStates` 提供的顺序，无排序入口。 |
| `AddAppScreen.kt` | 添加应用页：URL 输入与来源预览、显示名覆盖、预发布开关、高级选项（版本正则、APK 过滤正则）；分类输入已删除 |
| `AppDetailScreen.kt` | 详情页：版本信息、状态徽标、Release Notes、选项编辑、打开/卸载/更新/删除/跳过/置顶、复制链接、源页面；分类徽标与分类编辑已删除；卸载按安装方式分派 |
| `BackupScreen.kt` | 备份/恢复页：导出到 SAF、从 SAF 导入、合并统计与结果提示；文案不含分类 |
| `SettingsScreen.kt` | 设置页：外观（主题三项/语言/模糊）、更新（启动检查/默认预发布/立即检查全部）、安装方式（四选一 + Shizuku 状态与授权 + 首选第三方安装器与刷新 + Root 状态）、关于；Monet 调色相关下拉已删除 |

**miuix 组件依赖的实际 API 形态**（升级 miuix 时重点核对，`[已确认]`）：`TopAppBar` 在代码中用的是 `SmallTopAppBar(title, subtitle, navigationIcon, actions)`；按钮 `Button(onClick, modifier, enabled, minHeight, insideMargin, colors)` 的 `content` 为 `RowScope`；`Text` 来自 `top.yukonga.miuix.kmp.basic.Text`；`OverlayDialog(show, title, summary, onDismissRequest, content)` 依赖 `Scaffold` 默认提供的 `MiuixPopupHost`；`OverlayDropdownPreference` 弹层同样依赖该 popup host；图标通过 `top.yukonga.miuix.kmp.icon.MiuixIcons.Symbol.<Name>`（`miuix-icons-symbol`）获取。

---

## 5. 模块间依赖关系与调用链路

### 5.1 模块依赖图

```
MainActivity.kt ──▶ ui/Theme.kt ──▶ data.Models.Settings
      │
      ├──▶ ui/AppListScreen.kt ──┐
      ├──▶ ui/AddAppScreen.kt ───┼──▶ (回调 vm.*) ──▶ ObtainXViewModel
      ├──▶ ui/AppDetailScreen.kt ├                    │
      ├──▶ ui/BackupScreen.kt ───┤                    ├──▶ data.AppStore ──▶ data.Models
      ├──▶ ui/SettingsScreen.kt ─┘                    ├──▶ data.SourceResolver ──▶ data.HttpClient / data.Models
      │        ui/AddAppScreen ─(SourceResolver.describeSource)─┤
      └──▶ (状态 collectAsState)                        ├──▶ data.Installer ──▶ data.HttpClient
                                                        ├──▶ data.VersionCompare
                                                        ├──▶ data.InstallBus ◀── data.InstallResultReceiver（系统广播）
                                                        └──▶ data.InstalledIconCache
ui/Components.kt ──▶ data.ImageLoader(rememberRemoteImage, InstalledIconCache)
```

### 5.2 启动与初始化链路

1. 系统拉起 `MainActivity` → `onCreate` → `enableEdgeToEdge()`。
2. `setContent` 中通过 `viewModels()` 创建 `ObtainXViewModel`（默认 `AndroidViewModelFactory`，构造参数为 `Application`）。
3. `ObtainXViewModel.init`：
   - `viewModelScope.launch { InstallBus.events.collect { onInstallEvent(it) } }`；
   - `refreshInstalledVersions()`：遍历 `store.apps`，对每个有 `packageName` 的应用读取 `PackageManager.getPackageInfo(pkg, 0).versionName`（`[已确认]` 使用已弃用 API 并 `@Suppress("DEPRECATION")`，在 API 33+ 仍可工作）；
   - 若 `settings.checkOnLaunch` 且列表非空：延迟 500ms 后 `refreshAll(silent = true)`。
4. `ObtainXApp` 组合：`appStates`/`settings` 等 `collectAsState()`；渲染 `Scaffold`。
5. `MainActivity.onResume` → `vm.onAppResume()`（每次回到前台都会刷新已安装版本表，必要时续接待安装任务）。

### 5.3 关键业务链路

**链路 1：添加应用（`AddAppContent` → `ObtainXViewModel.addApp` → `SourceResolver.fetch`）**

```
用户输入 URL → 本地实时 describeSource(url) 显示 Detected 徽标
点击 Add app → loading=true → vm.addApp(rawUrl, includePrereleases, nameOverride, versionRegex, apkFilterRegex)（无 category 参数）→ SourceResolver.fetch → 成功：
  ├─ trim 空 → onResult(false, "Enter an app URL or package name")
  ├─ 重复判定：url.trimEnd('/').lowercase() 与现有 apps 相同 → onResult(false, "<name> is already tracked")
  └─ viewModelScope.launch
       ├─ type = detectSource(url)；seed = TrackedApp(id=newId, url, type, name="", includePrereleases, versionRegex?, apkFilterRegex?)
       ├─ rel = SourceResolver.fetch(seed)  // Dispatchers.IO
├─ app = applyRelease(seed, rel).copy(includePrereleases=…, versionRegex=…, apkFilterRegex=…, addedAt=now)（不再写 category）
       ├─ store.upsert(app)  → apps StateFlow 更新 → appStates 重算
       ├─ refreshInstalledVersions()
       ├─ _messages.tryEmit("Added <name> <version>")
       └─ onResult(true, null) → 页面清空表单并 onAdded() → tab=0（Apps）
  任一异常 → onResult(false, e.message ?: "Could not resolve this source") → 页面错误卡
```

**链路 2：检查更新**

- 单个（详情页 `Check now` 或顶栏刷新）：`vm.refreshApp(id, silent=false)` → `checking += id` → `launch` → `SourceResolver.fetch` → `store.update(id){ applyRelease }` → `refreshInstalledVersions()` → 非静默时读取 `appStates` 生成结果 Snackbar；异常写 `lastError` 与 `lastCheckedAt` 并 Snackbar；`finally` `checking -= id`。
- 全量（Apps 顶栏刷新、下拉刷新、设置"Check all apps now"、启动静默）：`vm.refreshAll(silent)` → 置 `refreshing=true` → **串行**遍历当前 `store.apps`（逐应用 `fetch` + `store.update`，失败记 `lastError`）→ `refreshInstalledVersions()` → `refreshing=false` → 非静默时发汇总 Snackbar（`No apps to check` / `Checked N app(s)` / `Checked ok, failed failed`）。注意：循环使用的是进入时的列表快照，执行期间新添加的应用不会纳入本轮。
- `updateApp` 选项变更（`updateOptions`/`setIncludePrereleases`）会立即 `refreshApp(id, silent=true)` 重新解析。

**链路 3：一键全部更新（`vm.updateAll`）**

```
if (refreshing) return
launch:
  refreshing=true → 串行 refresh 全部应用（同 refreshAll 内部逻辑，但不发汇总 Snackbar）
  refreshInstalledVersions()；refreshing=false
  updatable = store.apps 中 appStates 状态为 UPDATE_AVAILABLE 且 latestApkUrl 非空者
  updatable 为空 → Snackbar "All apps are up to date" 结束
否则 Snackbar "Updating N app(s)…" → 逐个 performDownloadAndInstall(app.id) → delay(350) → 若返回 HandedOff 或本批授权被拒则停止本批（msg_batch_handed_off / 授权提示）→ 汇总 Snackbar（失败/完成）
```

> `[未验证]` 多应用连续提交安装会话时依赖系统 `PackageInstaller` 的队列与确认弹窗行为，未在真实设备完整走过两个以上应用的连续安装。

**链路 4：下载与安装（`performDownloadAndInstall` → `Installer` → `InstallResultReceiver` → `InstallBus` → ViewModel）**

```
下载并安装（列表 Update/Install、详情 Update/Install、updateAll）
  └─ vm.performDownloadAndInstall(appId)  [busyInstalling += appId；InstallQueue 按 appId 串行化]
       └─ InstallCoordinator.install(appId, batch)
            1. TrackedApp.matches(current) 为 false → Failed(install_target_changed)
            2. installer.withDownload(app) → 下载到 filesDir/apks/{id}.apk(.part)（进度→downloadProgress），
               getPackageArchiveInfo 解析 packageName / versionName；无效 APK 或已知包名不匹配 → Failed
            3. 按 Settings.installMethod 分派：
               SHIZUKU    → shizukuInstaller.install(file) → Success(viaShizuku=true)
                            | Unavailable → Failed(install_shizuku_unavailable) | 其它失败 → Failed(install_shizuku_failed)
               THIRD_PARTY→ retainApkForThirdParty（filesDir/third_party_install/）
                            → thirdPartyInstaller.launch(retained, preferredPackage) → HandedOff（不写 installedVersion）
                            | 无安装器 → 删除副本 + Failed(install_no_third_party_app)
               ROOT       → rootAvailable 为 null 先检测；可用则 rootInstaller.install(file)
                            | Unavailable → rootAvailable=false + msg_root_unavailable_fallback，落入系统路径
                            | Failed → msg_root_install_failed
               SYSTEM（及 ROOT 回退）→ installer.canInstall() 为 false 时经 InstallPermission 请求授权
                            （emit UiEvent.RequestInstallPermission → MainActivity 拉起设置页；同批已拒绝/超时直接失败），
                            授权后回到前台 onAppResume → 续接；已授权则 installer.installApk(...)（PackageInstaller 会话，commit(PendingIntent)）
            4. finally：withDownload 清理临时 APK；busyInstalling -= appId
系统安装确认页（仅 SYSTEM / ROOT 回退路径）→ 用户确认/取消
  └─ 广播 InstallResultReceiver（action=ACTION_INSTALL_STATUS）
第三方安装器路径：首选包命中时直接向该包授权并 startTarget → 目标安装器；否则 ThirdPartyChooserActivity → 用户选定后仅向所选包授权并启动目标安装器（ACTION_INSTALL_PACKAGE 或 ACTION_VIEW + URI 读授权）。本应用不等待安装结果，回到前台由 onAppResume 刷新真实版本
       ├─ STATUS_PENDING_USER_ACTION → startActivity(EXTRA_INTENT) 弹出确认页
       ├─ STATUS_SUCCESS → InstallBus.events.emit(Success(appId, version))
       └─ 其它 → InstallBus.events.emit(Failed(appId, friendlyMessage))
ObtainXViewModel.onInstallEvent
  ├─ Success：store.update(id){ installedVersion = event.version 或 latestVersion；lastError=null }
  │            InstalledIconCache.clear() → refreshInstalledVersions() → Snackbar "Installed <name> <ver>"
  └─ Failed：InstalledIconCache.clear() → Snackbar "Install failed: <msg>"
```

补充：`installer.download` 返回的 APK 版本号通常来自 `getPackageArchiveInfo` 的 `versionName`，它可能带或不带 `v` 前缀，与 `latestVersion` 展示值不保证相同；状态判定用 `VersionCompare` 归一化比较 `[已确认]`。`busyInstalling` 在 `commit()` 返回后即释放，不覆盖系统确认页停留时间；`downloading`/`progress` 在下载 `finally` 中清除，不覆盖后续安装阶段 `[已确认]`。

**链路 5：备份导出/导入**

- 导出：`BackupScreen` 的 `CreateDocument` launcher 返回 `uri` → `vm.exportBackup(uri)` → `buildBackupJson()`（见 §6.6）→ `withContext(Dispatchers.IO)` 打开 `ContentResolver.openOutputStream` 写 UTF-8 → Snackbar `Backup exported · N app(s)`；失败 `Export failed: …`。
- 导入：`OpenDocument` launcher 返回 `uri` → `vm.importBackupFrom(uri)` → IO 读全文 → `importBackup(text)` → 按 §6.6 规则合并 → `store.replaceApps(现有 + imported)` → `refreshInstalledVersions()` → Snackbar `Imported N app(s)` 或 `No new apps found in the backup`；解析异常 `Import failed: …`。

**链路 6：主题切换**

`SettingsScreen` 下拉选择 → `vm.updateSettings { copy(themeMode = …) }` → `AppStore.updateSettings` 写 prefs + `settings` StateFlow 发射 → `MainActivity.setContent` 中 `collectAsState()` 触发重组 → `ObtainXTheme(settings)` 重建 `ThemeController` → `MiuixTheme` 更新 `LocalColors` → 全部 miuix 组件变色。

### 5.4 线程模型

| 操作 | 线程/调度器 |
| --- | --- |
| ViewModel 所有 `launch` 块（除显式切换外） | `viewModelScope`（Main.immediate） |
| `SourceResolver.fetch` 全流程（含 HTTP 解析） | `Dispatchers.IO`（`withContext`） |
| `Installer.download` | `Dispatchers.IO`（`withContext`） |
| 备份读写文件 | `Dispatchers.IO`（`withContext`） |
| 远程图标加载 `ImageLoader.load` | `Dispatchers.IO` |
| 已安装图标读取 `InstalledIconCache.get` | 在 Compose 组合阶段同步调用（有内存缓存；首次触发 `PackageManager` 调用，量小，但属于主线程 I/O，属可改进点） |
| SharedPreferences 写入 | 内存同步更新 + `apply()` 异步落盘 |
| 安装结果回调 | 系统进程发广播 → 主线程 `onReceive` → `MutableSharedFlow.tryEmit`（额外缓冲 32） |

---

## 6. 主要接口与数据结构

### 6.1 数据模型（`data/Models.kt`，`[已确认]`）

**`SourceType`**：`GITHUB("GitHub Releases","GitHub")`、`FDROID("F-Droid","F-Droid")`、`GITLAB("GitLab Releases","GitLab")`、`CODEBERG("Codeberg Releases","Codeberg")`、`DIRECT_APK("Direct APK link","Direct")`、`HTML("HTML page","HTML")`；`label` 用于详情页来源名，`short` 用于列表副标题。

**`TrackedApp`**（持久化主实体）：

| 字段 | 类型（默认值） | 说明 |
| --- | --- | --- |
| `id` | `String`（无默认） | UUID 字符串，作为持久化键、下载文件名、进度/忙碌集合键 |
| `url` | `String`（无默认） | 用户输入或导入的源地址（F-Droid 可为包名） |
| `sourceType` | `SourceType`（无默认） | 创建/导入时由 `detectSource` 确定，之后不自动变更 |
| `name` | `String`（无默认） | 显示名（可由 `nameOverride` 覆盖） |
| `author` | `String = ""` | 作者/组织 |
| `packageName` | `String? = null` | F-Droid 解析得到；其它来源在首次下载后由 `getPackageArchiveInfo` 回填 |
| `latestVersion` | `String? = null` | 最近一次解析得到的版本标签 |
| `latestVersionCode` | `Long? = null` | 仅 F-Droid 提供 |
| `latestApkUrl` | `String? = null` | 最近一次解析得到的 APK 下载地址 |
| `latestNotes` | `String? = null` | Release Notes / 描述纯文本 |
| `latestReleaseDate` | `String? = null` | 发布日（多数来源为 `yyyy-MM-dd`；直链为 `Last-Modified` 原文） |
| `latestApkSize` | `Long? = null` | 仅直链在 `Content-Length` 可用时有值 |
| `iconUrl` | `String? = null` | 远程图标地址 |
| `installedVersion` | `String? = null` | 备份或上次安装的历史记录，不能作为本机安装依据；UI 中使用系统实测值 |
| `includePrereleases` | `Boolean = false` | 是否纳入预发布 |
| `versionRegex` | `String? = null` | 版本提取正则（组 1 优先） |
| `apkFilterRegex` | `String? = null` | APK 资产名过滤正则（忽略大小写 contains 匹配） |
| `skipVersion` | `String? = null` | 被跳过的最新版本标签 |
| `pinned` | `Boolean = false` | 置顶 |
| `addedAt` | `Long = now` | 添加时间戳（ms） |
| `lastCheckedAt` | `Long? = null` | 最近检查时间戳（ms） |
| `lastError` | `String? = null` | 最近一次检查失败消息（成功后清空） |

**`AppRelease`**（来源解析结果）：`version`、`apkUrl`、`name`、`author`（以上必填），`packageName?`、`versionCode?`、`notes?`、`releaseDate?`、`iconUrl?`、`apkSize?`。

**`Settings`**：默认值见 §6.5。`themeMode` 为跟随系统、浅色、深色（0/1/2；旧 Monet 模式 3/4/5 归一化，未知值回退 0）。`rootInstall` 是 `InstallMethod.ROOT` 的旧表示，加载与更新时与 `installMethod` 同步。`thirdPartyInstallerPackage` 为空表示每次询问。安装方式和 `backgroundChecks` 仅保留在本机，不从备份恢复。外观偏好随备份保存。旧版 `sortMode`、`paletteStyle`、`keyColorIndex` 与 `category` 被忽略。

**`InstallMethod`**：`SYSTEM("system")`、`SHIZUKU("shizuku")`、`THIRD_PARTY("third_party")`、`ROOT("root")`。

**主页顺序**：`data/AppSorting.kt` 的 `sortApps(states)` 使用 §4.2 的固定规则，不再读取排序偏好。

**`UpdateStatus`**：`NOT_INSTALLED` / `UP_TO_DATE` / `UPDATE_AVAILABLE`。**`AppUiState`**：`app: TrackedApp`、`installedVersion: String?`、`status: UpdateStatus`。**`SourceException(message)`**：`Exception` 子类，作为来源解析/下载的可展示错误。

> `AppRelease.versionCode` 仅由 F-Droid 填充；`applyRelease` 中采用 `rel.versionCode ?: cur.latestVersionCode`，因此 F-Droid 应用保留版本码，其它来源不会清除已有值（但其它来源也不产生该值）`[已确认]`。

### 6.2 `ObtainXViewModel` 公开接口

| 方法/属性 | 签名要点 | 行为摘要 |
| --- | --- | --- |
| `apps` / `settings` | `StateFlow<List<TrackedApp>>` / `StateFlow<Settings>` | 透传 `AppStore` |
| `appStates` | `StateFlow<List<AppUiState>>` | 合并实际安装状态后由 `sortApps(states)` 排序（见 §4.2） |
| `downloadProgress` / `downloading` | `StateFlow<Map<String, Float>>` / `StateFlow<Set<String>>` | 透传 `Installer`（key=appId） |
| `installedVersions` | `MutableStateFlow<Map<String, String?>>` | key=packageName，值为系统 `versionName` 或 null |
| `refreshing` / `checking` / `busyInstalling` | `MutableStateFlow<Boolean>` / `Set<String>` ×2 | 并发/忙碌状态 |
| `messages` | `SharedFlow<String>` | 一次性提示（Snackbar 文案） |
| `events` | `SharedFlow<UiEvent>` | 仅 `UiEvent.RequestInstallPermission(requestId)`（系统安装权限引导，由 `MainActivity` 拉起设置页） |
| `refreshInstalledVersions()` | `() -> Unit` | 重新查询所有带包名应用的系统安装版本 |
| `onAppResume()` | `() -> Unit` | 刷新已安装版本；若存在待授权的系统安装请求且已获授权则由 `InstallPermission` 续接安装；同时刷新 Shizuku/Root 状态与第三方交接后的真实已装版本 |
| `refreshApp(id, silent=false)` | `(String, Boolean) -> Unit` | 单应用检查（见 §5.3 链路 2） |
| `refreshAll(silent=false)` | `(Boolean) -> Unit` | 全量串行检查；`silent` 时不发汇总 Snackbar，失败仍写 `lastError` |
| `addApp(rawUrl, includePrereleases, nameOverride, versionRegex, apkFilterRegex, onResult)` | 末参 `(Boolean, String?) -> Unit`，在主线程回调 | 解析并新增；失败返回错误消息（含重复 URL 拦截）；无 `category` 参数 |
| `updateOptions(id, name, versionRegex, apkFilterRegex, includePrereleases)` | 空串清除可选字段；`name` 空则保留原名 | 保存后提示 `Options saved` 并静默刷新；无 `category` 参数 |
| `setIncludePrereleases(id, value)` | | 修改并静默刷新 |
| `togglePin(id)` / `skipVersion(id)` / `deleteApp(id)` | | 置顶切换 / 跳过版本切换 / 删除记录 |
| `downloadAndInstall(appId)` | 非 suspend，内部 `launch` | 下载 + 安装流程入口（委托 `InstallCoordinator`） |
| `updateAll()` | 全部检查后逐个更新有更新的应用；遇到 `HandedOff` 或同批授权被拒绝时停止本批并提示 |
| `openApp(pkg)` / `openUrl(url)` / `openSystemUninstall(pkg)` / `uninstallApp(pkg)` / `openInstallPermissionSettings()` | | `uninstallApp` 按 `installMethod` 分派：仅 Root 且可用 → `rootInstaller.uninstall`（不可用回退系统卸载）；其余（系统、Shizuku、第三方、Root 不可用）→ `openSystemUninstall`（`ACTION_DELETE` 系统确认）。`openApp` 用 `getLaunchIntentForPackage`，`openUrl` 用 `ACTION_VIEW`，失败时 Snackbar |
| `buildBackupJson()` | `() -> String` | 生成备份 JSON（§6.6） |
| `importBackup(text)` | `(String) -> Int` | 解析并合并，返回新增数量；非法输入抛异常（由调用方捕获）；保留本机安装偏好与 `backgroundChecks` |
| `updateSettings(transform)` | `((Settings)->Settings) -> Unit` | 透传 `AppStore.updateSettings`，并同步 `rootInstall = (installMethod == ROOT)`、刷新 Shizuku/Root/第三方安装器状态 |
| `exportBackup(uri)` / `importBackupFrom(uri)` | `(Uri) -> Unit` | SAF 读写 + Snackbar 结果 |

### 6.3 `SourceResolver` 接口

- `detectSource(rawUrl: String): SourceType`（纯函数，可在 UI 线程调用）。
- `describeSource(rawUrl: String): String?`。
- `suspend fetch(app: TrackedApp): AppRelease`（Io 线程；仅依赖 `url`、`sourceType`、`includePrereleases`、`versionRegex`、`apkFilterRegex`）。
- `extractVersionFromName(fileName: String): String?`（public）。
- 其余（`get`、`handleResponse`、`applyVersionRegex`、`matchesApkFilter`、`scoreApk`、`chooseApk`、`fetchGitHub/fetchFdroid/fetchGitLab/fetchCodeberg/fetchDirectApk/fetchHtml`、`stripHtml`、`cleanNameFromFile`）均为 `private`。

### 6.4 安装协议（Intent / 广播 / 文件）

| 项 | 值 |
| --- | --- |
| 广播 action | `dev.bikram.obtainnext.action.INSTALL_STATUS` |
| 接收器类 | `dev.bikram.obtainnext.data.InstallResultReceiver`（显式 `PendingIntent.getBroadcast`，请求码 = sessionId，`FLAG_UPDATE_CURRENT or FLAG_MUTABLE`） |
| Intent extras | `EXTRA_APP_ID = "dev.bikram.obtainnext.extra.APP_ID"`（String）、`EXTRA_VERSION = "dev.bikram.obtainnext.extra.VERSION"`（String） |
| 系统回传读取 | `PackageInstaller.EXTRA_STATUS`、`PackageInstaller.EXTRA_STATUS_MESSAGE`、`Intent.EXTRA_INTENT`（待用户确认的 Intent） |
| 事件总线 | `InstallBus.events: MutableSharedFlow<InstallEvent>`（`Success(appId, version, viaRoot, viaShizuku)` / `HandedOff(appId, version)` / `Failed(appId, message)`） |
| 下载落盘 | `${filesDir}/apks/${appId}.apk`（临时文件 `.apk.part`，成功校验 `PK` 后重命名）；`Installer.withDownload` 在下载/安装结束后清理临时 APK |
| 系统安装会话 | `PackageInstaller.Session`（`Installer.installApk`）→ `commit(PendingIntent)` → `InstallResultReceiver` → `InstallBus` |
| Shizuku | `ShizukuProvider`（`${applicationId}.shizuku`，权限 `moe.shizuku.manager.permission.API_V23`）；`ShizukuInstaller` 仅流式 `pm install -S <size> -r -d`（120 秒超时；超时/取消销毁进程并关闭管道）；Shizuku 与第三方/系统方式卸载走系统 `ACTION_DELETE`，仅 Root 可用时走 `su` |
| 第三方安装器 | `ThirdPartyChooserActivity`（action `dev.bikram.obtainnext.THIRD_PARTY_INSTALL`，extra `apk_path`）；`ACTION_INSTALL_PACKAGE` / `ACTION_VIEW`（APK MIME）+ `FLAG_GRANT_READ_URI_PERMISSION`；`FileProvider` authority `${applicationId}.fileprovider`，路径 `third_party_install/`（`res/xml/file_paths.xml`） |
| 安装权限 | `REQUEST_INSTALL_PACKAGES`；`ACTION_MANAGE_UNKNOWN_APP_SOURCES` 设置页；返回前台由 `InstallPermission` 续接 |
| 交接语义 | 第三方安装器接收 APK 后本应用无法确认安装结果，`HandedOff` 不写 `installedVersion`；回到前台由 `onAppResume` 刷新系统真实已装版本；APK 副本保留 24 小时后清理 |

### 6.5 本地持久化格式

`SharedPreferences` 文件 `obtainx_store`：

- `settings_json`：`{ "themeMode": 0, "checkOnLaunch": true, "includePrereleasesDefault": false, "rootInstall": false, "installMethod": "system", "thirdPartyInstallerPackage": null, "blurEnabled": true, "language": "system", "backgroundChecks": false, "wideScreenBottomBar": false, "showUpdateBadge": true, "topBarBlur": true, "topBarExpandable": true, "cardCompact": false }`。旧版缺少的外观字段使用这些默认值。
- `apps_json`：`TrackedApp[]`，每个元素键为：`id, url, sourceType(枚举名), name, author, packageName, latestVersion, latestVersionCode, latestApkUrl, latestNotes, latestReleaseDate, latestApkSize, iconUrl, installedVersion, includePrereleases, versionRegex, apkFilterRegex, skipVersion, pinned, addedAt, lastCheckedAt, lastError`（值可为 `null`；v3 起不再写入 `category`）。反序列化对缺失/非法字段使用默认值容错。

> 没有 Room/SQLite/文件数据库；每次变更全量重写 `apps_json`。数据体量在数百应用以内影响不大，更大规模需评估。

### 6.6 备份文件格式与导入映射（`[已确认]`）

**导出结构**（`root.toString(2)` 美化输出）：

```json
{
  "apps": [
    {
      "id": "…", "url": "…", "author": "…", "name": "…",
      "installedVersion": "… | null", "latestVersion": "… | null",
      "apkUrls": "[[\"<latestApkUrl>\", \"<name>.apk\"]]",   // 字符串化的二维数组
      "additionalSettings": "{\"includePrereleases\":true,\"versionExtractionRegEx\":\"…\",\"apkFilterRegEx\":\"…\",\"appId\":\"…\"}",
      "pinned": false, "changeLog": "… | null", "iconUrl": "…"
    }
  ],
  "settings": { "themeMode": 0, "checkOnLaunch": true, "includePrereleasesDefault": false },
  "obtainNext": { "version": 1, "apps": [ /* 完整 TrackedApp 对象，键同 §6.5 */ ] }
}
```

- `apps[]` 为兼容 Obtainium/ObtainX 导入的字段子集；`additionalSettings` 仅在该应用有 `packageName` 时输出 `appId`，`versionExtractionRegEx`/`apkFilterRegEx` 仅在非空时输出；`apkUrls` 仅在 `latestApkUrl` 非空时含一条记录。
- `obtainNext` 为本应用扩展段，用于恢复完整跟踪记录（含 `sourceType`、`skipVersion`、`lastCheckedAt`、`lastError` 等）。`settings` 示例仅列部分字段，还包括语言和外观偏好。

**导入识别规则**（`importBackup(text)`）：

1. 顶层数组视为 Obtainium 风格的应用数组，逐项走 `BackupCodec.compatibleAppFromJson`。
2. 否则解析为 JSON 对象：
   - 按优先级读取 `obtainNext.apps` 或旧版 `obtainxMiuix.apps` 完整数组，使用 `AppStore.appFromJson` 解析。两者均无时才读取顶层 `apps` 兼容数组。
   - 仅 `settings.themeMode in 0..5` 时恢复便携设置，主题经 `normalizeThemeMode` 归一化。不覆盖本机安装和后台偏好。
3. 去重键：`url.trimEnd('/').lowercase()`，同时与现有库及应用文件内部条目去重；仅追加新条目，**不覆盖**已有同 URL 应用，也不删除现有应用。
4. 导入条目会重新分配 `id`；包名、版本、APK 链接去除空白和空值占位符。完整段恢复 `lastCheckedAt`/`lastError`，`installedVersion` 仅为历史值，导入后刷新本机包信息。

**Obtainium 风格字段映射**（`BackupCodec.compatibleAppFromJson`）：

| 来源字段 | 映射到 `TrackedApp` | 备注 |
| --- | --- | --- |
| `url`（空则跳过） | `url` + `sourceType = detectSource(url)` | |
| `name` / `author` | `name`（空则回退 `url`）/ `author` | |
| `additionalSettings`（字符串或对象） | `includePrereleases`、`versionExtractionRegEx → versionRegex`、`apkFilterRegEx → apkFilterRegex`、`appId → packageName` | 解析失败时按空对象处理 |
| `apkUrls`（JSON 字符串或数组） | 取第 1 项的 `latestApkUrl` | 兼容 `[["url","name"]]`、`[{"url":…}]`、`["url"]` 三种形态，逐项 `runCatching` |
| `categories` | 忽略 | v3 已删除分类与文件夹分组，不再映射到任何字段 |
| `latestVersion` / `changeLog` / `iconUrl` / `installedVersion` | 同名对应字段（`latestNotes` ← `changeLog`） | 空串转 `null` |
| `pinned` | `pinned` | |

**未映射的 Obtainium/ObtainX 字段**（导入时忽略）：`category`、`categories`、`folders`/文件夹相关、`otherAssetUrls`、`preferredApkIndex`、`listingId`、`overrideSource`、`allowIdChange`、`releaseDate`、`updateHealth*`、各类验证/扫描状态、`settings` 中除本应用字段以外的键（例如上游的 `theme`、`autoCheckUpdates` 等，以及旧版的 `paletteStyle`、`keyColorIndex`、`rootInstall`、`installMethod`、`thirdPartyInstallerPackage`、`backgroundChecks` 等设备级偏好）`[待确认]`：上游导出完整键集合以其源码为准，本仓库只处理上述已知字段。

---

## 7. 配置与构建信息

### 7.1 版本矩阵（`[已确认]`）

| 项 | 值 | 来源 |
| --- | --- | --- |
| Gradle | 9.9.4（Wrapper `distributionUrl` 指向 `https://mirrors.cloud.tencent.com/gradle/gradle-9.9.4-bin.zip`） | `gradle/wrapper/gradle-wrapper.properties` |
| Android Gradle Plugin | 9.5.3 | 根 `build.gradle.kts` |
| Kotlin 编译器插件（Compose） | 2.5.0（`org.jetbrains.kotlin.plugin.compose`；AGP 9 内置 Kotlin，无单独 `kotlin-android` 插件） | 根 `build.gradle.kts` |
| compileSdk / buildTools | 37.2 / 37.0.0 | `app/build.gradle.kts` |
| targetSdk / minSdk | 37 / 26 | 同上 |
| Java 源/目标兼容 | 17 | `compileOptions` |
| versionCode / versionName | Debug：30001 / `v4`（固定）；Release：`30000+N` / `v4.<N>`（N 取自标签账本 `v4.<N>`，自 v4.2 起每次 Release 构建自动分配，见 §0.8） | Debug 与地板：`defaultConfig`；Release：`androidComponents.onVariants` 的 provider + `scripts/release-version.sh` |
| ABI 过滤 | `arm64-v8a`（`ndk.abiFilters`；工程无 C/C++/NDK 源码，aapt2 产物 `native-code` 仍报告 `arm64-v8a`） | 同上 |
| 构建用 JDK | JDK 21（AGP 9.5 工具链要求；本机 `tools/jdk-21.0.13.1+2`） | 本机环境 `[已验证]` |

### 7.2 `app/build.gradle.kts` 关键配置

- `plugins { id("com.android.application"); id("org.jetbrains.kotlin.plugin.compose") }`。
- `buildTypes.release`：`isMinifyEnabled = false`；正式签名只从环境变量注入。无签名配置时生成未签名包，不回退到 Debug 签名。
- Release 版本自动分配（§0.8）：`androidComponents.onVariants` 只对 release variant 设置 `output.versionName` / `output.versionCode` provider；未设 `OBTAINX_RELEASE_TAG` 时调用 `scripts/release-version.sh allocate --trigger gradle`，设了则 `resolve --tag`。`defaultConfig` 中的 `30001` / `v4` 只服务 Debug（与单测），不要为发布手工递增。
- `buildFeatures { compose = true }`；`packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"`。
- 无 flavor、无 `buildConfigField`、无 `resConfigs`、无 `ndk {}` 原生构建。

### 7.3 依赖清单

| 依赖 | 版本 | 用途/使用情况 |
| --- | --- | --- |
| `androidx.activity:activity-compose` | 1.13.1 | `ComponentActivity.setContent`、`enableEdgeToEdge`、`BackHandler`、`viewModels()`、`rememberLauncherForActivityResult` |
| `androidx.core:core-ktx` | 1.18.0 | `Drawable.toBitmap`（图标转换） |
| `androidx.lifecycle:lifecycle-runtime-compose` | 2.10.0 | 生命周期相关 Compose 集成（当前代码仅使用 `collectAsState`，此依赖为后续 `collectAsStateWithLifecycle` 预留） |
| `androidx.lifecycle:lifecycle-viewmodel-compose` | 2.10.0 | ViewModel/`viewModelScope` 相关 |
| `top.yukonga.miuix.kmp:miuix-ui` | 0.9.5-rc08 | 核心 miuix 组件与主题（`MiuixTheme`、`ThemeController`、`Scaffold`、`Card`、`Button`、`Text`、`PullToRefresh`、`OverlayDialog` 等） |
| `top.yukonga.miuix.kmp:miuix-preference` | 0.9.5-rc08 | `SwitchPreference`、`ArrowPreference`（下拉选择使用 `miuix-glass` 的 `GlassDropdownPreference`） |
| `top.yukonga.miuix.kmp:miuix-icons-symbol` | 0.9.5-rc08 | 矢量符号图标 `MiuixIcons.Symbol.*` |
| `top.yukonga.miuix.kmp:miuix-nav` | 0.9.5-rc08 | **当前源码未直接使用**（导航为手写状态切换），可清理 |
| `top.yukonga.miuix.kmp:miuix-squircle` | 0.9.5-rc08 | **当前源码未直接使用**（`miuix-ui` 自身也传递依赖它），可清理显式声明 |
| `com.squareup.okhttp3:okhttp` | 4.12.0 | 全部 HTTP（来源解析、下载、图标） |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.10.2 | `Dispatchers.IO`、`StateFlow/SharedFlow` 等 |
| `dev.rikka.shizuku:api` | 13.1.5 | Shizuku API（`Shizuku.pingBinder`、`newProcess`、权限回调） |
| `dev.rikka.shizuku:provider` | 13.1.5 | `ShizukuProvider`（Manifest 合并） |
| `junit:junit`（testImplementation） | 4.13.2 | JVM 单元测试 |

新增：`androidx.work:work-runtime:2.10.5`（后台任务）；`org.json:json:20250517`（仅 JVM 测试，运行时仍用 Android 内置实现）。
> 版本提示：`miuix-icons-symbol` 在 Maven Central 仅从 `0.9.5-rc03` 起发布；`miuix-blur`/`miuix-glass` 产物清单声明 `minSdk 33`，因此本项目未引入（保持 minSdk 26）`[已确认]`（基于构建报错与仓库元数据核实）。

### 7.4 签名配置

正式签名、历史包风险与轮换步骤见 [发布说明](RELEASE.md)。交付包不含密钥、口令或本机 SDK 配置。

### 7.5 构建命令

本机环境变量（每次新终端需要）：

```bash
export JAVA_HOME=$HOME/Documents/workbuddy/tools/jdk-21.0.13.1+2/Contents/Home
export PATH=$JAVA_HOME/bin:$PATH
export ANDROID_HOME=$HOME/Documents/workbuddy/tools/sdk
# 在 Obtain-Next 仓库根目录执行
GRADLE=$HOME/Documents/workbuddy/tools/gradle-9.9.4/bin/gradle

$GRADLE :app:assembleDebug      # Debug APK → app/build/outputs/apk/debug/app-debug.apk（固定 versionName=v4 / versionCode=30001，不分配标签）
$GRADLE :app:assembleRelease    # Release APK：先分配/解析版本并打标签 v4.N → app/build/outputs/apk/release/app-release.apk（未签名时为 app-release-unsigned.apk）
$GRADLE :app:testDebugUnitTest  # JVM 单元测试（报告：app/build/reports/tests/testDebugUnitTest/）；单测不分配版本
```

- Release 版本不要在命令行手改：`./gradlew :app:assembleRelease` 未设 `OBTAINX_RELEASE_TAG` 时会自动调用 `scripts/release-version.sh allocate` 创建下一个 `v4.<N>` 标签；设置 `OBTAINX_RELEASE_TAG=v4.<N>` 则只 `resolve` 该已有标签（重跑/复现，不再分配）。也可以用 `./scripts/build-release.sh`（签名变量就绪时）一步完成分配 → 单测 → Release → 元数据核对 → 复制交付名并打印 SHA-256。规则与重试见 §0.8、[RELEASE.md](RELEASE.md)「Release 自动版本」。
- Wrapper 方式：`./gradlew :app:assembleDebug --offline`、`./gradlew :app:assembleRelease --offline`、`./gradlew :app:testDebugUnitTest --offline` `[已验证]`（2026-12-26，JDK 21 + SDK 37.2 / Build Tools 37.0.0；Wrapper 9.9.4 已实际完成离线 Debug/Release 构建）。无网络首次仍会从 `mirrors.cloud.tencent.com` 下载 Gradle 9.9.4；若网络可达 `services.gradle.org` 可改回官方地址。
- 2026-12-26 离线验证：`:app:assembleDebug` 产物元数据 `v4` / 30001 且无新标签；`./gradlew :app:assembleRelease --offline` 依次自动得到 `v4.2` / 30002、`v4.3` / 30003、`v4.4` / 30004（`aapt2 dump badging` 一致）；`OBTAINX_RELEASE_TAG=v4.2` 再构建回到 `v4.2` / 30002 且不新增标签。完整验证记录见 [RELEASE.md](RELEASE.md)「本地验证记录（2026-12-26）」。

### 7.6 构建注意事项（踩坑记录）

1. 设置 `ANDROID_HOME` 或自行创建本机 `local.properties`，后者不进入版本控制。
2. **需安装的 SDK 组件**：`platforms;android-37.2`、`build-tools;37.0.0`、`platform-tools`（模拟器验证另需 `emulator` 与 `system-images;android-36;google_apis;arm64-v8a`）。
3. **JDK 版本**：AGP 9.5.3 需要 JDK 21 环境运行 Gradle（本机 JDK 17 未用于构建验证）。
4. **miuix 全模块版本必须统一**：`miuix-ui` 0.9.4 可用，但 `miuix-icons-symbol` 无 0.9.4（仅 0.9.5-rc03+），混用会引发传递依赖版本冲突，因此统一 `0.9.5-rc08`。
5. **不要引入 `miuix-blur`/`miuix-glass`**：除非把 `minSdk` 提到 33，否则 Manifest 合并失败。
6. **图标符号可用性**：已发布 `0.9.5-rc08` 的 `miuix-icons-symbol` 与实际图标子集和 miuix 仓库 HEAD 源文件不完全一致——例如 `Android`、`FilePackage`、`CloudDownload`、`MagicWand`、`Sync`、`LightDarkMode` 在该版本 AAR 中不存在（编译期会报 Unresolved reference）。新增图标前先确认是否在依赖产物中；当前代码使用的图标均已编译通过。
7. **下载环境**：本机访问 GitHub 的 release 附件域名与 services.gradle.org 不稳定/失败，JDK 走清华 Adoptium 镜像、Gradle 走腾讯镜像；升级依赖时若下载失败优先换镜像或重试。
8. **`build.gradle.kts` 中 `Properties()`**：脚本顶部需 `import java.util.Properties`，不能写 `java.util.Properties()`（`java` 在 Gradle Kotlin DSL 中解析为 `JavaPluginExtension`）。
9. **签名路径**：`storeFile` 必须用 `rootProject.file(...)`，`file(...)` 会相对 `app/` 解析导致找不到 keystore（已修复并验证）。
10. **Release 版本与标签账本**：`versionName`/`versionCode` 在 Release 打包时由 provider 求值，分配发生在测试/编译/签名之前；测试或构建失败仍会留下当前克隆中的 `v4.<N>` 标签（本克隆内已占用，重试跳号正常），但只有标签成功推送到共享远端后编号才保证永久消耗；`git push` 失败（远端未创建）时没有此保证，可重新分配。不要手改 `defaultConfig` 的 30001 / `v4`（Debug 依赖它），不要删除/移动已推送的标签，也不要 `--force` 推送同名标签；离线时 `allocate` 只看到本地标签，跨克隆协作前先 `git fetch --tags origin`（或 `git push origin v4.<N>` 发布）。

### 7.7 构建产物与校验

- Debug：`app/build/outputs/apk/debug/app-debug.apk`（约 13 MB，debug 签名）。
- Release：`app/build/outputs/apk/release/app-release.apk`（约 9.4 MB，release 签名，未混淆）；未配置签名环境变量时为 `app-release-unsigned.apk`（本地 `--offline` 自动版本验证即未签名产物）。
- 版本元数据：`app/build/outputs/apk/debug/output-metadata.json` 应为 `versionCode=30001` / `versionName=v4`；`app/build/outputs/apk/release/output-metadata.json` 应等于本次分配（或 `OBTAINX_RELEASE_TAG` 解析）的 `versionName` / `versionCode`。可用 `bash scripts/release-version.sh resolve --tag v4.<N>` 反查标签对应的期望值。
- 校验命令：

```bash
BT=$ANDROID_HOME/build-tools/37.0.0
$BT/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
$BT/aapt2 dump badging app/build/outputs/apk/release/app-release.apk | grep -E "package:|sdkVersion|targetSdkVersion|native-code|launchable-activity"
shasum -a 256 app/build/outputs/apk/release/app-release.apk
```

- 2026-12-23 已交付产物：`~/Documents/workbuddy/ObtainX-Miuix-arm64-v8a.apk`（9.4 MB，SHA-256 `e9ca430d35d4c9a3f747d6b450258df0e9e0e761e42e93d79c90483d78d2a537`），aapt2 输出 `package: name='dev.bikram.obtainx' versionCode='23700' versionName='2.37.0-miuix'`、`native-code: 'arm64-v8a'` `[已验证]`。

---

## 8. 扩展点

### 8.1 新增一个应用来源（如 IzzyOnDroid、APKPure）

1. `data/Models.kt`：在 `SourceType` 增加枚举值（`label`、`short`）。
2. `data/Sources.kt`：
   - 在 `SourceResolver` 增加 URL 正则与 `detectSource` 分支（注意顺序：具体域名优先于 `HTML` 兜底），同步更新 `describeSource`；
   - 增加 `private fun fetchXxx(app: TrackedApp): AppRelease`，复用 `get()`、`applyVersionRegex()`、`chooseApk()`、`matchesApkFilter()`；失败统一抛 `SourceException`（可展示的英文消息）；
   - 在 `fetch()` 的 `when` 中注册分支。
3. `ui/AddAppScreen.kt`：在 "Supported sources" 列表补充 `SupportedRow` 文案。
4. `ui/AppListScreen.kt` 无需改（`sourceType.short` 自动显示）。
5. 如来源需要独立 API 客户端/分页/缓存，建议在 `data/` 下新建文件而不是继续膨胀 `Sources.kt`。
6. 测试：目前无网络解析单测基础设施；如需单测，建议把“JSON → AppRelease”解析提取为纯函数（可注入 JSON 字符串）后再补 JVM 测试。
7. 兼容性：`SourceType` 是持久化枚举名，**不要重命名或删除已有枚举值**；删除会令旧数据回退为 `HTML`。

### 8.2 新增 per-app 选项（例如 `preferredApkIndex`、`overrideSource`）

1. `TrackedApp` 增加字段（给默认值，保证旧 JSON 可反序列化）。
2. `AppStore.appToJson` / `appFromJson` 增加读写（`appFromJson` 用 `strOrNull`/`longOrNull` 风格避免空串）。
3. `SourceResolver` 对应 `fetchXxx` 读取新字段；`ObtainXViewModel.updateOptions` 与 `AppDetailScreen` 的 Options 卡/编辑弹窗增加输入项。
4. 备份：同步 `BackupCodec` 的完整段与兼容段映射。仅在与上游 Obtainium/ObtainX 格式一致时写入 `apps[]` 兼容段，否则只放 `obtainNext` 段。

### 8.3 新增全局设置

1. `Settings` 加字段并给默认值；`AppStore.settingsToJson/settingsFromJson` 同步。
2. 在 `SettingsScreen`（外观项用 `AppearanceScreen`）增加对应 `SwitchPreference` / `GlassDropdownPreference`，`vm.updateSettings { it.copy(...) }`。
3. 便携设置写入顶层 `settings`；设备级偏好需在 `BackupCodec` 导出和导入路径排除。导入要求 `themeMode in 0..5` 后归一化为 0..2。

### 8.4 新增页面 / Tab / 详情子页

- 当前导航为 `ObtainXApp` 中的 `tab`、`detailId`、`appearanceOpen`，都使用 `rememberSaveable`。二级页面先处理返回，切换 Tab 则通过 `selectTab` 关闭二级页面。新增 Tab 需同时改 `when (tab)` 和底栏、侧栏共享的 `GlassNavigationItem` 列表。
- 新增详情子页（如"版本历史"）建议引入 `androidx.navigation:navigation-compose` 或扩展 `detailId` 为密封状态；当前 `androidx.navigation` 尚未引入，`miuix-nav` 依赖已在但未使用，可评估使用 `miuix-nav`。

### 8.5 后台检查与通知（上游有、当前无）

需要新增：`WorkManager` 周期任务（`PeriodicWorkRequest` 最小 15 分钟）、通知渠道与 `POST_NOTIFICATIONS` 权限（API 33+）、把 `SourceResolver.fetch` 复用进 Worker（当前 `AppStore`/`Installer` 直接接收 `Context`，Worker 中可重新构造 `AppStore(applicationContext)`；注意 `ObtainXViewModel` 中的编排逻辑需提取为不依赖 `AndroidViewModel` 的服务类才能复用）。同时需处理 `checkOnLaunch` 与后台任务的功能边界。

### 8.6 备份格式演进

- `obtainNext.version` 当前为 `1`。新增字段时保持向后兼容：`appFromJson` 对新字段用默认值；若做破坏性变更则提升版本号并在 `BackupCodec` 中按版本分支处理。
- 保持导入优先级：完整段 `obtainNext.apps` → 旧完整段 `obtainxMiuix.apps` → 兼容段 `apps[]`。

### 8.7 主题扩展

- 主题模式仅保留跟随系统/浅色/深色三项，`themeModeLabels()` 与 `ObtainXTheme` 的 `when` 分支必须一致；旧数据中的 `themeMode` 3/4/5 由 `AppStore.normalizeThemeMode` 分别归一化为 0/1/2，其它未知值回退为 0。
- v3 已去除 Monet 动态取色（调色板风格与强调色种子）；如需再次支持自定义配色，需重新引入 miuix 的 `keyColor`/`paletteStyle` 参数并在 `Settings`、设置页与备份编解码中同步。

---

## 9. 开发约定

### 9.1 分层与依赖

- UI 只通过 `ObtainXViewModel` 读写业务状态；不要把网络/存储调用写进 Composable（现有 `AddAppScreen` 调 `SourceResolver.describeSource` 为纯函数预览，属例外）。新增 UI 若需要数据层函数，优先在 ViewModel 暴露。
- 数据层不要引用 ViewModel；`ImageLoader.kt` 中的 `@Composable rememberRemoteImage` 是数据层唯一 Compose 依赖。
- 一个功能一个明确入口方法，保持"ViewModel 编排 + data 叶子模块"结构。

### 9.2 状态与异步

- 业务状态用 `StateFlow`，一次性提示用 `SharedFlow.tryEmit`（`extraBufferCapacity` 已设，不会丢事件但可能覆盖读取滞后）。
- 网络/磁盘/解析用 `suspend` + `withContext(Dispatchers.IO)`；不要在 Main 上做网络。
- 对新增长任务沿用现有防重入模式（集合/布尔 StateFlow 守卫）。
- 完成一次状态变更后，如涉及安装信息需调用 `refreshInstalledVersions()`；安装/卸载后需 `InstalledIconCache.clear()`（系统卸载由外部完成时图标缓存可能滞后，属已知限制）。

### 9.3 错误处理

- 来源/下载的可展示错误统一为 `SourceException(英文可读文案)`；ViewModel 捕获所有 `Exception`，将消息写入 `TrackedApp.lastError` 或 Snackbar，不崩溃、不打印日志。
- UI 层：`runCatching` 包裹外部 Intent 启动、图标加载、剪贴板等易失败路径。
- 不要静默吞掉错误而不给用户反馈（现有 `refreshAll` 静默模式除外，它通过 `lastError` 表面化）。

### 9.4 UI 约定（miuix）

- 所有界面组件必须使用 miuix（`top.yukonga.miuix.kmp.basic.*`、`preference.*`、`overlay.*`）及其主题颜色/字体（`MiuixTheme.colorScheme.*`、`MiuixTheme.textStyles.*`）；**不要混用 Material3 组件**（未引入 material3 依赖）；Compose 基础 `foundation`/`layout` 可用于布局与 `clickable`。
- 颜色只用语义色（`primary`、`onPrimary`、`secondaryContainer`、`errorContainer` 等），不写死色值。
- 卡片列表页统一 `LazyColumn` + `Card` + `padding(horizontal = 12.dp)`；页面顶部留白由外层 `Scaffold innerPadding` 负责，子页面不要再叠加系统栏 inset。
- 弹窗使用 `OverlayDialog`（依赖根 `Scaffold` 的 `MiuixPopupHost`）；下拉弹层用 `OverlayDropdownPreference`；Snackbar 统一由根级 `SnackbarHost` 展示（子页面通过 `vm.messages` 或回调触发）。
- 图标从 `MiuixIcons.Symbol` 选择并确认存在于当前依赖版本；`IconButton` 需给 `contentDescription`。

### 9.5 数据兼容

- 新增/修改 `TrackedApp`、`Settings` 字段必须保证 `AppStore.appFromJson`/`settingsFromJson` 对缺失键容错（使用 `optXxx` + 默认值）。
- 不修改 `SourceType` 已有枚举名；不改 `SharedPreferences` 文件名与 `apps_json`/`settings_json` 键名。
- 备份导入必须保持"仅追加、按 URL 去重、不覆盖已有条目"的合并语义，除非明确做迁移方案。
- 修改版本比较或 APK 选择规则会影响已有用户的更新判定，需补 `VersionCompareTest` 或新增用例。

### 9.6 安全与隐私

- 不要把 `keystore.properties`、`signing/*.jks`、`local.properties` 推入公共仓库；正式发布使用受控密钥库和环境变量/CI secrets。
- 网络请求仅 HTTPS（OkHttp 默认系统信任库）；未实现证书固定。所有 URL 来自用户输入，打开外部链接/下载前不做白名单校验，属产品取舍。
- 已禁止系统自动备份，设备专属设置与 GitHub Token 不进入手动备份。
- 下载校验 ZIP 魔数、APK 元数据和已知包名；系统负责安装签名校验，未独立核验发布者摘要。

### 9.7 文案与国际化

- 当前所有界面文案、Snackbar、错误信息均为**英文硬编码**（`strings.xml` 仅 `app_name`）。新增文案沿用英文风格；若引入多语言，建议先抽 `strings.xml`（Compose 可用 `stringResource`），注意 `SourceException` 消息来自数据层，需改为错误码或资源 id。

### 9.8 代码风格

- 4 空格缩进，Kotlin 官方风格（`gradle.properties` 设 `kotlin.code.style=official`）；文件按"数据模型 → 状态 → 行为"或"页面分块注释"组织；现有代码用 `// ---- 分节 ----` 注释划分区块。
- 无 ktlint/detekt/spotless 配置，提交前至少保证 `:app:compileDebugKotlin` 与 `:app:testDebugUnitTest` 通过。
- 无统一日志框架（无 `android.util.Log`/Timber），调试主要靠 adb logcat 与界面状态。

---

## 10. 测试与发布说明

### 10.1 自动化测试

更名及数据层修复后执行 `:app:testDebugUnitTest --rerun :app:assembleDebug`，11 个 JUnit 4 测试类 **83/83 通过**，Debug 构建成功。下表为更名前 v3 的历史测试基线，详见 [RELEASE.md](RELEASE.md)「v3 验证记录」：

| 测试类 | 用例数 | 覆盖点 |
| --- | --- | --- |
| `VersionCompareTest` | 3 | `numericOrdering`、`prereleasesSortBeforeRelease`、`suffixesAndNulls`（`1.10.0 > 1.9.0`、`v` 前缀、`+build`、`null` 比较等） |
| `SourceResolverTest` | 13 | 来源识别、版本提取、APK 过滤、GitHub/GitLab/Codeberg/F-Droid/直链/HTML 解析（离线 JSON/HTML 样例） |
| `UpdateChecksTest` | 4 | 后台检查筛选、通知判定等更新检查规则 |
| `BackgroundNotificationTest` | 4 | 后台通知渠道与文案 |
| `BackupCodecTest` | 7 | 本应用格式往返、兼容段、旧分类键忽略且不启用设备特性、仅追加去重、Obtainium 对象/数组容错、JSON null、非法文档拒绝 |
| `InstallMethodsTest` | 17 | `InstallMethod` 归一化与旧 `rootInstall` 迁移；`InstallCoordinator` 按方式分派（系统/Shizuku/Root/第三方）、包名不匹配、目标变更、权限拒绝/超时、Shizuku/Root 不可用回退、第三方交接 `HandedOff` 不写安装版本；Shizuku 安装命令与超时策略/超时文案（120 秒/60 秒）；第三方候选过滤、APK 保留与 24 小时边界清理（到期保留、过期删除）；Shizuku 可用性要求服务运行且已授权 |
| `InstallQueueTest` | 8 | 按 appId 串行化、去重入队、同批授权拒绝与超时、`busyInstalling` 维护 |
| `RootInstallerTest` | 5 | Root 命令构造、`parseResult` 成功/失败/超时解析 |
| `AppSortingTest` | 10 | 五种排序（名称升序/降序、最近添加、最近检查、有更新优先）、置顶始终最前、旧 `pinned_first` 与未知值回退 `name_asc`、默认值 |
| `ThemeSettingsTest` | 6 | 主题模式 0..2、旧 Monet 值 3/4/5 归一化、未知值回退 0、`paletteStyle`/`keyColorIndex` 不再读写 |
| `AppStringsTest` | 2 | 中英文 `strings.xml` 键集合一致、无遗漏/重复键 |

仍未引入仪器测试及 CI。
本版的离线解析与备份测试请见 [验证记录](RELEASE.md)。仍未引入仪器测试及 CI。

### 10.2 已执行的验证记录（2026-12-23，Android 16 / API 36 `google_apis` arm64 模拟器，`[已验证]`，**23700 基线历史记录**）

> 下表是 23700 基线（Monet 调色、分类 Chip、旧安装流程存在时）的模拟器冒烟记录，仅作沿革；其中「Monet · light」「分类 Chip」等条目在 v3 已不存在，不代表 v3 已验证。v3 的验证仅限 JVM 单测（79/79）与 Debug 构建，真机/模拟器端到端见 §10.3 与 RELEASE.md。

以下为开发过程中的手工 + adb 脚本验证（**不是仓库内的自动化测试**，脚本未入库）：

| 验证项 | 结果 |
| --- | --- |
| Debug 与 Release APK 构建、单元测试 | 通过；release 产物签名校验、aapt2 badging 通过 |
| 冷启动、空状态、底部 4 Tab 切换、顶栏、Snackbar | 通过，无 crash（`AndroidRuntime:E` 无记录） |
| Add 页输入 GitHub URL 识别 `Detected: GitHub Releases`、提交后抓取 `ImranR98/Obtainium` 最新 release（`v1.7.6`）并入列表、Snackbar 提示 | 通过 |
| 详情页展示（图标、版本信息、Release Notes、选项开关） | 通过 |
| 下载 APK → 未授权场景进入系统"安装未知应用"流程（用 `appops set ... REQUEST_INSTALL_PACKAGES allow` 预先授权后直接弹系统安装确认）→ 确认安装 → 系统装上 `dev.imranr.obtainium.fdroid` 1.7.6 → 应用状态变为 `Up to date` 且显示已安装版本与包名 | 通过（端到端） |
| 添加 F-Droid 包 URL，解析出名称、图标、版本；刷新后版本更新 | 通过 |
| 设置页 Theme 下拉切 Dark、切 `Monet · light` + 紫色强调色，全局配色变化 | 通过 |
| Backup 页导入标准 Obtainium 导出格式 JSON（2 个应用，含 `additionalSettings`/`apkUrls` 字符串、`pinned`、`categories`），合并后 3 个应用、分类 Chip、1 个应用显示 `Update` 与更新角标 | 通过 |
| 导出备份到 Downloads（`CreateDocument`），拉取文件核对 JSON 结构（`apps`/`settings`/`obtainxMiuix`） | 通过 |
| Release 包安装后再次冒烟：添加 GitHub 应用成功 | 通过 |

### 10.3 未验证事项（`[未验证]`）

- 真机（尤其国产 ROM / Android 8–15）上的行为、`PackageInstaller` 广播兼容性、通知/后台（本无后台能力）。
- GitLab、Codeberg、直链 APK、HTML 四类来源的完整添加→刷新→下载链路（仅用 `curl` 核对过 GitLab/Codeberg API 字段形态，对直链/HTML 只做了代码走查）。
- `updateAll` 对 2 个及以上同时可更新应用的连续安装（依赖系统安装确认队列）。
- v3 安装方式：Shizuku 未安装/未运行/未授权/已授权四种状态与授权回调、静默安装（仅安装，不提供静默卸载；超时/取消清理进程）、Shizuku 与其余非 Root 方式的卸载走系统确认；第三方安装器候选枚举、首选/每次询问、`ACTION_INSTALL_PACKAGE` 与 `ACTION_VIEW` 两种交接、返回前台刷新；Root 可用时安装/卸载与不可用时回退系统路径（`pendingInstall` 旧暂存已移除，续接由 `InstallPermission` 承担，同样未经真机验证）。
- v3 主页：排序对话框五种模式切换与持久化、置顶始终最前、旧 `pinned_first` 迁移、无分类 UI；主题切换（跟随系统/浅色/深色）与旧值迁移。
- v3 升级覆盖：从 23700 基线数据目录升级后旧偏好与旧备份回导（含 `category`/`categories`/`paletteStyle`/`keyColorIndex`/`rootInstall`）。
- 撤销/删除后的列表回退（删除当前详情应用自动返回列表由代码保证，未单独截图验证）。
- 导入本应用自己的 `obtainxMiuix` 完整格式的恢复路径（只验证了 Obtainium 兼容格式的导入；导出文件结构核对过，但未回导；v3 的 `BackupCodecTest` 仅在 JVM 层覆盖往返与旧键忽略）。

### 10.4 发布步骤（Checklist）

1. **不要手改** `versionCode` / `versionName`（`defaultConfig` 的 `30001` / `v4` 仅服务 Debug）；若对齐新上游功能版本，只改需要的 `HttpClient.USER_AGENT`、关于页/Settings 文案等，`strings.xml` 无需改。新标签 `v4.<N>` 由下一步自动分配。
2. 在受控环境注入签名配置并确认使用原正式证书。不要将密钥库放入工作树。
3. 运行 `OBTAINX_RELEASE_SKIP_FETCH=0 ./scripts/build-release.sh`（或先 `./gradlew :app:testDebugUnitTest` 后 `./gradlew :app:assembleRelease`）：脚本在测试/构建**之前**创建并占用本地下一个 `v4.<N>` 标签（尚未推送，不构成共享远端的永久消耗），导出 `OBTAINX_RELEASE_TAG`，构建后自动核对 `output-metadata.json`、复制为 `../Obtain-Next-v4.<N>-arm64-v8a-release.apk` 并打印 SHA-256。若本步失败：本地标签仍在，修复后重跑会得到下一个编号；需复现同一未发布编号时用 `OBTAINX_RELEASE_TAG=v4.<N> ./scripts/build-release.sh`。只有第 7 步成功推送该标签后，编号才保证永久消耗。
4. 按 §7.7 用 `apksigner`、`aapt2` 校验签名、`native-code` 与版本（`versionName='v4.<N>' versionCode='30000+N'`），记录 SHA-256；核对 `app/build/outputs/apk/release/output-metadata.json` 与 `bash scripts/release-version.sh resolve --tag v4.<N>` 一致。
5. 将 `app/build/outputs/apk/release/app-release.apk`（或脚本已复制的 `../Obtain-Next-v4.<N>-arm64-v8a-release.apk`）作为交付名；未经签名时产物为 `app-release-unsigned.apk`，不得作为正式包发布。
6. 至少在一台 arm64 真机上完成冒烟：安装、添加 GitHub 应用、下载并安装一个 APK（默认系统安装器；条件允许时覆盖 Shizuku、第三方安装器、Root 三条路径）、切换主题、验证置顶及固定排序、导出/导入备份，确认旧备份不会让未安装应用误报更新。
7. 验收通过后 `git push origin v4.<N>` 发布该**已有**标签（不要另打 tag、不要移动/删除/强制推送标签）；推送会触发 `.github/workflows/release.yml` 复现构建并上传 artifact。GitHub Release 使用同一 `v4.<N>` tag 与校验过版本的 APK；随后手工更新 `VERSION.md` 与 `docs/RELEASE.md` 的对应记录，并保留构建环境版本信息（Gradle/AGP/Kotlin/miuix 版本矩阵）。CI 与构建不会自动提交文档或创建 GitHub Release。

### 10.5 升级与签名注意事项

- **与上游共存**：Obtain-Next 的 `applicationId` 为 `dev.bikram.obtainnext`，上游 ObtainX 为 `dev.bikram.obtainx`，两者可以并存。因包名不同，Android 不会自动迁移旧应用数据；需要时通过 JSON 导出/导入跟踪列表。
- Obtain-Next 后续版本必须使用同一 `obtainx-release.jks` 才能覆盖安装；`versionCode` 必须递增。
- Release 未开混淆：若未来开启 `isMinifyEnabled = true`，需为 `InstallResultReceiver`（清单已声明）、OkHttp/Okio、org.json 反射使用路径补 keep 规则并回归验证。

### 10.6 交付物（2026-12-23）

| 文件 | 说明 |
| --- | --- |
| `~/Documents/workbuddy/ObtainX-Miuix-arm64-v8a.apk` | Release 签名 APK，9.4 MB，SHA-256 见 §7.7 |
| `~/Documents/workbuddy/ObtainX-Miuix-source.zip` | 源码与配置压缩包（含本文档所在 `docs/`；不含 `build/` 产物） |
| `~/Documents/workbuddy/projects/ObtainX-Miuix/` | 本工程工作目录（含 `signing/obtainx-release.jks`、`keystore.properties`、`local.properties`） |
| `~/Documents/workbuddy/screenshots/` | 验证过程截图（`01-home.png` … `15-release-added.png`） |

---

## 11. 当前限制与待改进项

### 11.1 功能限制

1. **仅 6 类来源**；无商店索引搜索、无多来源并列跟踪（同一应用多 listing）、无"换源"。
2. **后台检查**：用户开启并允许通知后由 WorkManager 联网调度，约 12 小时一次。仅通知已安装且可见的包。
3. **安装**：四种方式（系统安装器 / Shizuku / 第三方安装器 / Root）。系统安装器逐个等待确认与终态；Shizuku 需服务运行且已授权（Sui 等仅提供 binder 的环境同样适用），以 `pm install -S <size> -r -d` 流式安装；第三方安装器仅能交接 APK（`HandedOff` 不等于安装成功），由系统/安装器自行确认，回到前台才刷新真实版本；Root 仅在 `su` 可用时启用，不可用回退系统安装器。进程退出不会自动恢复队列。
4. **分类/文件夹分组**：v3 已整体删除（`CategoryManager.kt`、`categories.xml` 与相关 UI/字段/测试均移除），旧数据与旧备份中的分类字段被忽略。
5. **删除**：支持 Snackbar 撤销。`skipVersion` 仍仅跳过一个完整版本标签。
6. **Release Notes 纯文本**，不渲染 Markdown，超 14 行截断且无"展开"入口。
7. **F-Droid 图标/名称/说明依赖页面 HTML 正则**，页面改版即回退为包名/默认图标；F-Droid 无发布说明时 `notes` 为空，不区分版本更新日志。
8. **直链 APK / HTML 无可用版本号时**：直链退化为 `build-<hash>`（依赖 ETag/Last-Modified，服务器不支持则每次都是新"版本"或永不变）；HTML 退化为常量 `"latest"`，**不会检测到更新**（除非配置 `versionRegex`）。直链无法从文件名/文件名无版本时同理。
9. **GitHub**：支持 API 令牌；仍只读首 50 个 release，不含 tags-only 发布，令牌不用于私有资产下载。
10. **GitLab 仅支持 gitlab.com**（自建实例回退为 HTML）；GitLab/Codeberg 只识别 release 资产链接，不解析 CI 产物。
11. **备份导入**：支持本应用完整格式与 Obtainium 兼容格式；旧备份中的 `category`/`categories` 被忽略；不导入设备级安装偏好（`installMethod`、`thirdPartyInstallerPackage`、`rootInstall`）、`backgroundChecks` 与令牌；主题旧值 3/4/5 归一化。
12. **无应用自身更新检测**（不跟踪 Obtain-Next 自己的 release）。

### 11.2 健壮性与安全

1. 下载：未实现断点续传、文件大小上限或独立的发布者签名校验。已校验 APK 结构和已知包名，任务结束清理文件。
2. 只以系统查询为准；未知包名和包不可见时不使用备份版本判断安装状态，可能暂时显示为未安装。
3. `InstalledIconCache.get` 在组合线程同步访问 `PackageManager`；应用数量多时首屏滚动可能有轻微卡顿。
4. `AppStore` 每次变更全量重写 SharedPreferences 字符串，应用数量很大时有主线程序列化开销；`apply()` 不保证立即落盘（正常可接受）。
5. HTML/页面解析全部正则，无 HTML 解析库；不可信页面可能构造异常长内容（仅对 HTML 版本正则截取前 200,000 字符）。
6. 签名仅从受控环境注入；仍需所有者轮换历史口令，核查历史分发情况。
7. 已适配夜间启动背景与 API 31+ 启动画面。
8. 主题：v3 已移除 Monet 动态取色及"调色板风格""强调色"两个下拉，仅保留跟随系统/浅色/深色三种模式。

### 11.3 工程质量与测试

1. JVM 测试覆盖来源、备份、固定排序、外观设置、更新判定、通知、安装队列、安装方式分派、Shizuku 安装命令/超时策略、第三方候选过滤/APK 保留/24 小时清理与 Root 命令解析；无 Shizuku/第三方安装器的真机或仪器测试。
2. 无 Compose UI 测试、无仪器测试、无 CI 流水线；回归依赖手工脚本/模拟器。
3. 无日志与诊断信息；错误只体现在界面。
4. 代码体量（v3）：`ObtainXViewModel.kt`（664 行）、`AppDetailScreen.kt`（672 行）、`AppListScreen.kt`（624 行）、`SettingsScreen.kt`（506 行）、`Sources.kt`（462 行）偏大，后续可拆分（如 `BackupCodec`、`SourceFetchers` 按来源分文件、详情页拆子组件）；`AppStore` 内有一个未使用的私有扩展；`AddAppScreen` 直接调用数据层。
5. 依赖声明有两项未直接使用（`miuix-nav`、`miuix-squircle`）；`lifecycle-runtime-compose` 当前未用到 `collectAsStateWithLifecycle`。
6. 支持中文和英文，尚无 RTL 专项回归。
7. `miuix` 依赖为 RC 版本（`0.9.5-rc08`），上游 API 可能变化；并且已发布图标集合与仓库 HEAD 不一致（见 §7.6 第 6 条），升级前需重新核对图标与组件签名。
8. 构建脚本中 release 未开启 R8/资源裁剪、无 baseline profile、无 `dependenciesInfo` 排除（APK 体积 9.4 MB，可优化）；`build.gradle.kts` 中 `buildFeatures.compose = true` 在 AGP 9 + Compose 插件下可能冗余 `[待确认]`。

### 11.4 建议优先级路线

> 下表为原始需求。实施结果、未验证项和复测步骤见 [P0/P1 发布说明](RELEASE.md)。

| 优先级 | 事项 |
| --- | --- |
| P0（发布前强烈建议） | 真机全链路冒烟（尤其未授权→授权→续装分支）；把 `keystore.properties`/`local.properties` 移出版本控制并更换正式密钥口令；补 `SourceResolver` 与备份编解码的离线单测 |
| P1（下一迭代） | 真机端到端验证四种安装方式（尤其 Shizuku 授权/静默安装、第三方交接后返回刷新、Root 回退）；清理旧 APK 缓存与 `third_party_install/` 过期副本；`updateAll` 并发/队列优化与失败汇总；主题模式扩展；R8 与体积优化 |
| P2（体验与扩展） | 增加常用来源（IzzyOnDroid/APKMirror/APKPure 等）；应用图标备份与自定义图标；版本历史列表；Markdown 渲染 Release Notes；国际化；R8 与 APK 体积优化；引入 `miuix-nav` 或 Navigation 重构导航状态机；ViewModel 分层拆分 |

---

## 12. 附录：快速索引

| 我想改… | 先看 |
| --- | --- |
| 新增/调整来源解析 | `data/Sources.kt`（`SourceResolver`、`detectSource`、`fetch`、`chooseApk`），`data/Models.kt`（`SourceType`） |
| 新增/调整应用字段或选项 | `data/Models.kt` → `data/AppStore.kt`（序列化）→ `ObtainXViewModel.kt`（`applyRelease`/`updateOptions`）→ `ui/AppDetailScreen.kt` / `ui/AddAppScreen.kt` → 备份 `buildBackupJson`/`parseObtainiumApps` |
| 更新判定逻辑 | `ObtainXViewModel.appStates`（`combine` 内）、`data/VersionCompare.kt`、`ui/AppListScreen.kt` 卡片状态、`ui/AppDetailScreen.kt` 动作区 |
| 下载/安装/权限 | `data/InstallCoordinator.kt`、`data/ShizukuInstaller.kt`、`data/ThirdPartyInstaller.kt`、`data/Installer.kt`、`data/RootInstaller.kt`、`ObtainXViewModel.performDownloadAndInstall` / `onAppResume` / `onInstallEvent`、`AndroidManifest.xml`（Receiver、Provider、权限）、`MainActivity.kt`（`UiEvent.RequestInstallPermission` 处理）、`res/xml/file_paths.xml` |
| 安装方式设置 | `data/Models.kt`（`InstallMethod`）、`ui/SettingsScreen.kt`、`ObtainXViewModel.updateSettings`、`res/values*/installer_extra.xml` |
| 主页排序 | `data/AppSorting.kt`（`sortApps`）、`ObtainXViewModel.appStates` |
| 主题/配色 | `ui/Theme.kt`、`ui/SettingsScreen.kt`、`data/Models.kt`（`Settings.themeMode`、`AppStore.normalizeThemeMode`）；Monet 已移除 |
| 备份格式 | `ObtainXViewModel.buildBackupJson` / `importBackup` / `parseObtainiumApps` / `exportBackup` / `importBackupFrom`、`ui/BackupScreen.kt` |
| 页面结构与导航 | `MainActivity.kt`（`ObtainXApp`）、各 `ui/*Screen.kt` 的 `*Content` 入口参数 |
| 构建/签名/版本号 | `app/build.gradle.kts`、根 `build.gradle.kts`、`gradle/wrapper/gradle-wrapper.properties`、`docs/RELEASE.md` |
| 测试 | `app/src/test/java/dev/bikram/obtainnext/VersionCompareTest.kt`；运行命令见 §7.5 |
| 已知坑与边界 | §7.6（构建）、§10.3（未验证）、§11（限制与改进） |

---

*文档结束。若后续代码变更与本文档冲突，以代码为准，并请同步更新对应章节（尤其 §4、§6、§7 的版本矩阵与产物信息）。*
