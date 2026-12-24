# 版本记录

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
| 2026-12-24 | 2.37.0-miuix | 23701 | 源码基线首次入库（本文件） |
