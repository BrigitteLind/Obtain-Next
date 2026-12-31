# Obtain-Next

用 Kotlin、Jetpack Compose 和 miuix 构建的 Android 应用更新跟踪器。支持 GitHub、GitLab、Codeberg、F-Droid、APK 直链及带 APK 链接的网页。

## 首次使用与权限

- 首次打开会显示权限引导。可以直接继续，之后从「设置 → 应用权限」重新查看。引导状态只保存在本机。
- Android 13 及以上可点「允许通知」申请系统权限。若已拒绝，或系统关闭了应用通知、更新渠道，可从「通知设置」调整。仅授权不会自动开启「后台检查更新」。
- 为核对没有桌面图标的应用和模块的版本，Obtain-Next 声明了 `QUERY_ALL_PACKAGES`。引导中的列表检测只在本机运行，不保存或上传应用清单。若已装应用仍显示未安装，点「打开应用详情」，在 MIUI / HyperOS 的「其他权限」中允许「获取应用列表」，返回后会自动刷新。具体入口因系统而异；标准 Android 没有此运行时开关。

## 升级与备份

- Obtain-Next 使用独立包名 `dev.bikram.obtainnext`，可与上游 ObtainX（`dev.bikram.obtainx`）并存。它作为独立应用安装，旧 ObtainX 的数据不会自动迁移；如需迁移，请先从旧应用导出 JSON，再在本应用导入。Obtain-Next 自身的后续版本覆盖升级仍需使用相同签名。
- 支持旧版 `obtainxMiuix` 全量备份、Obtainium / ObtainX 兼容格式和新的 `obtainNext` 全量段。导入时按 URL 追加去重，不从备份启用后台任务或改变本机安装方式。
- 导入的安装版本只是历史记录。仅在本机可读到包名对应的有效版本，且远端有未跳过的新版本时，才会提示更新。无法确认安装时仍可查看远端版本和手动安装。
- 首页优先显示置顶应用；置顶和普通列表内依次显示有更新、已安装和未安装的应用，同组按名称稳定排序。

## 外观

在「设置 → 外观」中可以通过示意图选择跟随系统、浅色或深色主题，也可以切换界面语言、应用图标取色、更新角标、主页大标题和紧凑卡片。宽屏默认显示侧边栏，也可切换为居中的悬浮底栏。关闭导航角标不会影响检查更新或通知。

玻璃模糊、顶栏渐进模糊和平滑圆角统一收在「外观 → 高级材质」二级页中。支持运行时着色器的设备可开启玻璃模糊，并单独控制顶栏渐进模糊。关闭玻璃模糊后，顶栏开关暂时停用，重新开启时保留原选择。

「设置 → 关于」提供独立关于页，展示应用图标、版本与包名，以及仓库、上游 ObtainX、Miuix 链接和开源许可证信息。

## 本地验证

配置 JDK 21、Android SDK Platform 37.2 和 Build Tools 37.0.0，设置 `JAVA_HOME` 和 `ANDROID_HOME` 后在仓库根目录运行：

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

详见[开发文档](docs/DEVELOPMENT.md)、[发布核对](docs/RELEASE.md)和[版本记录](VERSION.md)。上游项目：[ObtainX](https://github.com/bikram-agarwal/ObtainX)。
