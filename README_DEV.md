# Xachet 构建说明

0.19.78 起正式 APK 使用独立的 `native/` Kotlin / Jetpack Compose 工程。根目录 Flutter 工程保留为历史与行为对照。

## 环境

- JDK 21+，本地使用 Android Studio JBR。
- Android SDK 37（SDK Manager 包名 `platforms;android-37.0`）、platform-tools、build-tools 36.0.0。
- NDK 27.1.12297006、CMake 3.22.1。
- 工程固定 Gradle 9.6.0、AGP 9.4.1、Compose 插件 2.4.21；最低系统 Android 13 / API 33。
- 首次构建需联网获取依赖并接受 Android SDK 许可。

## 测试构建

Windows，在仓库根目录：

```powershell
.\native\build-native.ps1
```

脚本将源码暂存到 ASCII 路径，规避 Windows CMake 中文路径问题。默认构建 debug 并运行应用 JVM 测试；可用 `-BuildDirectory`、`-JavaDirectory`、`-Tasks` 覆盖。仅当依赖齐备时使用 `-Offline`。`SACHET_LOCAL_MAVEN` 可选指向本地 Maven 仓库，不是构建必需项。

Linux/macOS：

```sh
bash native/gradlew -p native :app:assembleDebug :app:testDebugUnitTest --console=plain
```

测试包名 `com.pluvist.xachet.localtest`，输出在所用构建目录的 `native/app/build/outputs/apk/debug/`。优化预览可运行 `:app:assemblePreview`；`.benchmark` 供合成数据性能测试。它们均不与正式版共享私有数据。

## 正式签名与通用 APK

在仓库外创建自己的签名配置，替换占位值：

```properties
storeFile=/absolute/path/to/your-release-key.p12
storePassword=YOUR_STORE_PASSWORD
keyAlias=YOUR_KEY_ALIAS
keyPassword=YOUR_KEY_PASSWORD
```

Windows：

```powershell
$env:XACHET_SIGNING_PROPERTIES = 'C:/private/xachet-key.properties'
.\native\build-native.ps1 -Tasks ':app:assembleRelease',':app:testDebugUnitTest'
```

Linux/macOS：

```sh
XACHET_SIGNING_PROPERTIES=/private/xachet-key.properties bash native/gradlew -p native :app:assembleRelease :app:testDebugUnitTest --console=plain
```

上述命令生成通用包 `native/app/build/outputs/apk/release/app-release.apk`，Windows 脚本将其写入暂存目录。需要分别构建三种架构时，可追加 `-PxachetReleaseAbis=arm64-v8a,armeabi-v7a,x86_64`。正式打包需要外部签名配置。发布前检查包名、版本、标签、最低系统、架构、签名和校验和。

默认 APK 支持 Android 13 起的设备，内置 Android 13/14 的离线成绩单 PDF 文本解析器。面向 Android 15 及以上设备构建时，可在同一条 Gradle 命令中追加 `-PxachetPlatformPdfOnly=true`。产物文件名前缀为 `app-api35`，最低 SDK 为 35，使用系统 PDF 文本接口。两种包采用相同的应用 ID、版本和对应构建类型的签名。需要同时保留两种构建产物时，请分别指定暂存目录或在下一次构建前复制 APK。

0.19.79 正式包使用 `com.pluvist.xachet`。由于包名变更，它不会覆盖旧版 `com.pluvist.sachet.next`，旧版账号、设置、课表缓存与桌面组件不会自动迁移。未来同一包名的升级仍必须保持签名一致；维护者发布私钥不在仓库中，自行构建的不同签名版本不能覆盖官方版。

## CI 与验证范围

### 体积和离线兼容性

使用 `python native/tools/apk_footprint.py new.apk --baseline old.apk --check` 比较同构建类型的通用包。检查范围包括最低系统版本 API 33、四种 ABI、DEX 与原生库对齐、92 份离线 PDF 字符映射的名称和数量。工具兼容旧版独立映射和新版分块索引。保持 DEX 不压缩并对齐，避免 Android 安装时将其再解出一份。安装目录还包括 ART 生成的文件，需在同一系统版本、架构和编译模式下实测。

通用包通过 `native/pdfbox-assets.gradle` 在本地构建 PDFBox AAR。打包工具校验原始依赖的 SHA-256，并使用运行时解码器逐字节核对所有 CMap。升级 PDFBox 时还需复核 `app/proguard-rules.pro` 中的反射构造函数。可变字体重建见 [Google Sans Flex](native/tools/GoogleSansFlex.md)。

应用内部课表、自定义课程和查询缓存使用兼容旧 UTF-8 JSON 的压缩存储。小于等于 4 KiB 的文件保留原文。文件管理页读写和导出使用普通 JSON。调试时不要直接把私有目录下的同名文件当作明文解析。

GitHub Actions 在手动触发或 main 的 Pull Request 时构建原生 debug APK、运行应用单元测试并上传测试产物，不读取发布密钥，不自动创建正式 Release。

真实教务查询、系统权限、桌面组件及实时活动需分别验证，单元测试或编译不能代替真实账号与厂商系统验证。参考 [原生说明](native/README.md)、[教务实测](docs/native-academic-repair-2026-10-31.md) 及 [迁移计划](docs/meilox-migration-plan.md)。

## 历史 Flutter 工程

`lib/`、`android/`、`test/` 使用 Flutter 3.24.5 / Dart 3.5.4，可对照旧版行为。本次正式发布不执行 Flutter 打包。历史版本号保留，当前版本以 `native/app/build.gradle.kts` 为准。其他平台旧工程未完成原生迁移。

## 分发许可

原生 APK 附带项目和上游许可、Cresto 许可、Google Sans Flex 字体许可及第三方声明。MiSans 使用设备自带字体，历史分发记录保存在 `third_party/misans/`。
