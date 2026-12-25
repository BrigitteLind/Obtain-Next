# 版本记录

## Release 自动版本（v4 版本线，自 v4.2 起）— 2026-12-26

- **当前基线**：`v4` 与 `v4.1` 都固定使用 versionCode `30001`（`v4.1` 是 `v4` 线最后一个硬编码版本）。从 `v4.2` 起，每次 Release 构建都会自动分配新的版本名与 versionCode，不再在 `app/build.gradle.kts` 中写死。
- **版本来源**：Git 标签账本 `v4.<N>`（N 为 ≥1 的整数）。`versionName = v4.<N>`，`versionCode = 30000 + N`。`v4` / `v4.1` 只作为序号 1 的地板，因此第一个自动分配版本是 `v4.2`（`30002`）。
- **Debug**：`:app:assembleDebug` 始终保持 `versionName = v4`、`versionCode = 30001`，不触发版本分配。
- **Release**：`:app:assembleRelease` 未指定 `OBTAINX_RELEASE_TAG` 时，由 `scripts/release-version.sh allocate` 原子创建下一个 `v4.<N>` 标签后再构建；`scripts/build-release.sh` 先分配、再把同一编号传给 Gradle；CI 的 `Release` workflow 按标签构建并校验产物元数据。本地测试/构建/签名失败不会删除本地标签（同一克隆内该编号已被占用，重试默认下一个编号）；但**只有标签成功推送到共享远端后，编号才保证永久消耗**。`git push` 失败（远端未创建标签）时没有此保证，可重新分配（CI 空 `tag` dispatch 推送失败会在测试/构建前退出，不产出 APK，runner 销毁后下次 dispatch 可能得到同一编号）。重跑同一已持久化标签得到同一版本（不复用、不回退）。
- **发布**：新标签默认只在本地，验收后 `git push origin v4.N` 才发布并触发 Release workflow。发布标签、`versionName`、`versionCode` 与 `VERSION.md` 记录一一对应，标签发布后不移动、不删除。完整策略、重试、并发保障与对齐方式见 [docs/RELEASE.md](docs/RELEASE.md)「Release 自动版本」。
- **本次验证的本地分配**：2026-12-26 在本地仓库验证时依次创建并占用了本地标签 `v4.2`（30002）、`v4.3`（30003）、`v4.4`（30004）与 `v4.5`（30005），产物为未签名 Release APK，仅用于验证、未发布、标签未推送（未进入共享远端账本）。下一次本地分配由本地标签账本决定（不低于 `v4.6` / `30006`）；若在其它克隆或 CI 分配，以当地与已 fetch 的标签账本为准。

## Obtain-Next v4（versionCode 30001）— 2026-12-24

- **更名与版本号**：项目由 ObtainX-Miuix 更名为 Obtain-Next，`versionName` 递增至 `v4`、`versionCode` 递增至 `30001`（支持覆盖安装 v3）。`settings.gradle.kts` 的 `rootProject.name`、应用名与界面文案（中/英）、主题样式（`Theme.ObtainNext` / `BaseTheme.ObtainNext`）、备份默认文件名（`obtain-next-backup-*.json`）、Release 脚本输出名与 `HttpClient.USER_AGENT`（`Obtain-Next/v4`）同步更新；上游 ObtainX 链接与说明保留。
- **包名与数据迁移**：applicationId 从上游兼容包名 `dev.bikram.obtainx` 改为 `dev.bikram.obtainnext`，可与上游 ObtainX 并存。Android 将其视为独立应用，原应用数据不会自动迁移；可通过导出/导入 JSON 转移跟踪列表。Obtain-Next 内部 SharedPreferences 名 `obtainx_store` 及键名保持不变；备份写入新的全量段 `obtainNext`，保留 Obtainium 兼容段，并继续读取旧备份中的 `obtainxMiuix` 段；旧设置/备份中的 `sortMode` 被忽略。
- **权限引导**：声明 `QUERY_ALL_PACKAGES` 并新增新安装设备首次权限引导弹窗及设置页常驻权限管理入口，覆盖通知权限（Android 13+ 动态申请与系统/渠道设置回退）和读取已安装应用权限检测与 MIUI/HyperOS「获取应用列表」授权引导，返回前台自动刷新应用列表。
- **未安装应用误报更新修复**：字面量 `null` / `undefined` / 空白不再被当作版本号或包名（`cleanTextOrNull`）；应用状态只信任实时 `PackageManager` 查询结果，不再在缺少包名时回退到备份里陈旧的 `installedVersion`；无实时已装版本时固定判定为未安装，绝不显示更新或触发更新通知。导入备份、刷新已装版本、安装成功回调与版本比较路径统一清洗。
- **独立外观设置页**：设置页「外观」改为独立二级页面，汇总主题、语言、毛玻璃模糊总开关，并新增 `wideScreenBottomBar=false`（宽屏悬浮底栏）、`showUpdateBadge=true`（更新红色角标）、`topBarBlur=true`（顶栏渐进模糊）、`topBarExpandable=true`（主页大标题展开）、`cardCompact=false`（紧凑卡片）等即时生效的 Miuix 组件微调项；删除 `sortMode`。
- **主页列表与顶栏模糊**：移除排序按钮、排序条与排序对话框，固定排序为「置顶 → 有更新 → 已安装 → 未安装」（组内按名称忽略大小写稳定排序），并改用全屏背板与共享 `contentPadding` 恢复顶栏 Miuix 渐进模糊。

## v3（versionCode 30000）— 2026-12-24

- **状态**：基于 2.37.0-miuix（23701）源码基线完成的 v3 更新
- **应用包名**：`dev.bikram.obtainx`（此版本仍使用上游兼容包名；Obtain-Next v4 起改为 `dev.bikram.obtainnext`）
- **versionName**：`v3`
- **versionCode**：`30000`
- **目标 ABI**：`arm64-v8a`
- **SDK**：minSdk 26 / targetSdk 37 / compileSdk 37.2 / Build Tools 37.0.0
- **JDK**：21
- **来源基线**：`v2.37.0-miuix-23701`（commit `cfe6cea`）

### v3 变更内容

1. **版本号**：`versionName` 更新为 `v3`，`versionCode` 递增为 `30000`（> 23701，支持覆盖安装）；`HttpClient.USER_AGENT` 改为 `ObtainX-Miuix/v3`，关于页文案与文档同步。
2. **去除 Monet 调色**：移除 `Theme.kt` 中的 `AccentSeeds`、调色板/强调色标签、Monet 主题模式与 `LocalAppMonetEnabled`；主题仅保留跟随系统 / 浅色 / 深色三种模式。`Settings` 删除 `paletteStyle`、`keyColorIndex`，旧偏好与旧备份中的 Monet 主题模式（3/4/5）分别迁移为跟随系统/浅色/深色，未知值回退为跟随系统；删除对应的字符串资源与设置页下拉。
3. **安装方式**：设置页新增安装方式四选一，默认「系统安装器」，可选「Shizuku」「第三方安装器」「Root（su）」；旧设置 `rootInstall=true` 迁移为 Root，旧备份不携带设备级安装偏好。
   - 系统安装器：PackageInstaller 会话 + 系统确认，首次需允许「安装未知应用」。
   - Shizuku：依赖 `dev.rikka.shizuku:api/provider` 13.1.5；需要 Shizuku 服务在运行并授予 `moe.shizuku.manager.permission.API_V23` 权限（Sui 等提供 binder 的环境同样以服务可用 + 已授权为准）；通过 Shizuku shell 流式执行 `pm install -S <size> -r -d` **安装（仅安装，不提供静默卸载）**，安装超时 120 秒；超时、协程取消或异常时销毁远程进程、关闭管道并限时回收读写线程。卸载不走 Shizuku：仅 Root 可用时走 `su`，Shizuku 与其余方式均走系统 `ACTION_DELETE` 确认。
   - 第三方安装器：列出用户安装的、声明 `ACTION_INSTALL_PACKAGE` 或 `ACTION_VIEW`（APK MIME）的候选安装器（排除系统/OEM 安装器与 ObtainX 自身），可设首选或每次询问；首选命中时直接向该包授权并启动，否则打开 `ThirdPartyChooserActivity`，用户选定后仅向所选包授权并启动；APK 副本保留在应用私有目录 `third_party_install/`（FileProvider 临时授权，超过 24 小时清理，启动时及每次保留前清理）；交出后记为「已交接」而非安装成功，因为现代 Android 不允许后台再次拉起安装确认。
   - Root（su）：仅在设备提供 `su` 时可用，不可用时回退系统安装器；Root 卸载失败/不可用回退系统卸载。
4. **主页应用列表**：新增排序功能，五种排序：名称 A → Z、名称 Z → A、最近添加、最近检查、有更新优先；默认「名称 A → Z」，置顶应用在所有排序中始终排在最前。设置项 `sortMode` 持久化并随备份导出；旧值 `pinned_first` 迁移为 `name_asc`，未知值回退默认。删除文件夹（分类）分组功能，包括分类管理、筛选、徽标、编辑与备份导出中的分类字段；旧备份中的 `category`/`categories` 字段在导入时忽略并保持兼容。

### 验证

- JVM 单元测试 **79/79 通过，0 跳过，0 失败**（11 个测试类：AppSortingTest 10、AppStringsTest 2、BackgroundNotificationTest 4、BackupCodecTest 7、InstallMethodsTest 17、InstallQueueTest 8、RootInstallerTest 5、SourceResolverTest 13、ThemeSettingsTest 6、UpdateChecksTest 4、VersionCompareTest 3；2026-12-24 14:41 重跑 `:app:testDebugUnitTest --rerun`）。`:app:assembleDebug` 成功，`aapt2 dump badging` 确认 versionCode 30000 / versionName v3。
- Release 正式签名成功（2026-12-24 15:03）：通过 `OBTAINX_*` 环境变量注入 `signing/obtainx-release.jks` 后执行 `:app:assembleRelease`，`apksigner verify` 确认 v2/v3 签名通过，证书 SHA-256 `0caefb073a5ff7d179fd2ffcd9a766b6242006f9bb98e177d4e6465cec7b8fe1` 与原正式包一致。详见 `docs/RELEASE.md` 的「v3 验证记录」。

## 2.37.0-miuix（versionCode 23701）— 2026-12-24

- **状态**：源码基线，首次入库
- **应用包名**：`dev.bikram.obtainx`
- **versionName**：`2.37.0-miuix`
- **versionCode**：`23701`
- **目标 ABI**：`arm64-v8a`
- **SDK**：minSdk 26 / targetSdk 37 / compileSdk 37.2 / Build Tools 37.0.0
- **JDK**：21
- **来源归档**：`ObtainX-Miuix-23701-source.zip`
- **归档 SHA-256**：`dfcae923b817a07fe4f976930f234e9520aad6c7cedb3f58a2c4a937f8900025`
- **入库文件**：源码归档 73 个 + 本版本记录 1 个 + `.gitattributes` 1 个，共 75 个
- **Git 标签**：`v2.37.0-miuix-23701`

### 内容说明

本版本为 ObtainX-Miuix 2.37.0（23701）的完整源码快照，来自 `ObtainX-Miuix-23701-source.zip`，未做任何代码改动：

- `app/`：Android 应用源码（Kotlin / Compose）、资源与单元测试
- `docs/DEVELOPMENT.md`：开发说明
- `docs/RELEASE.md`：§11.4 实施与发布核对（含 23701 构建状态与签名说明）
- `gradle/`、`gradlew`、`gradlew.bat`、`gradle.properties`：Gradle Wrapper 与构建配置
- `build.gradle.kts`、`settings.gradle.kts`、`app/build.gradle.kts`：Gradle 构建脚本
- `.gitignore`：版本库忽略规则
- `.gitattributes`：换行符与二进制文件规则（`*.bat` 保持 CRLF）

### 已排除（不入库）

- 构建缓存与产物：`.gradle/`、`.kotlin/`、`**/build/`、`.idea/`、`*.iml`
- 机器与签名配置：`local.properties`、`keystore.properties`、`signing/`、`*.jks`、`*.keystore`、`*.p12`、`*.pfx`
- 环境与敏感文件：`.env*`
- 系统文件：`.DS_Store`
- 仓库外文件：`ObtainX-Miuix-*.apk`、`ObtainX-Miuix-*-source.zip` 等构建产物与归档不在本仓库内

### 备注

- 源码交付不含机器配置、构建缓存、密钥库或签名口令；详见 `docs/RELEASE.md`。
- 23701 仅生成未签名 Release，不可直接安装；正式签名需通过 `OBTAINX_*` 环境变量注入，详见 `docs/RELEASE.md`。

### 版本历史

| 日期 | versionName | versionCode | 说明 |
| --- | --- | --- | --- |
| 2026-12-25 | v4.1 | 30001 | 标签 `v4.1`；v4 线最后一个硬编码版本（`versionCode` 仍为 30001） |
| 2026-12-24 | v4 | 30001 | 更名为 Obtain-Next、完善首次权限引导、修复未安装应用 null 误报更新、新增独立外观设置页与 Miuix 微调、去除排序并恢复顶栏渐进模糊 |
| 2026-12-24 | v3 | 30000 | 版本号更新到 v3、去除 Monet 调色、安装方式可选 Shizuku/第三方安装器、主页排序并删除文件夹分组 |
| 2026-12-24 | 2.37.0-miuix | 23701 | 源码基线首次入库（本文件） |
