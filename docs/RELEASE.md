# Obtain-Next · §11.4 实施与发布核对

> Obtain-Next v4 使用独立包名 `dev.bikram.obtainnext`，可与上游 ObtainX（`dev.bikram.obtainx`）并存。包名变化意味着 Android 将 v4 作为独立应用安装，旧应用数据不会自动迁移；跟踪列表可通过 JSON 备份导入。下方 v3 验证记录对应旧包名 `dev.bikram.obtainx`，仅作历史记录。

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
