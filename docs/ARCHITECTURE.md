# Architecture, toolchain, and permissions

Detailed technical reference for Qing Gallery, split out of the README to keep it readable. The README keeps a short summary of each topic and links here.

## English

### Software Architecture

Qing Gallery follows a single-activity, layered architecture combining **Clean Architecture** boundaries with **MVI (Model-View-Intent)** state management in the UI layer and manual dependency injection (`QingGalleryApp` / `AppContainer`) to keep startup fast and dependencies transparent.

```text
app/src/main/java/io/github/wg2038/qinggallery/
├── MainActivity.kt              # Single-activity host, first-draw gate, FLAG_SECURE & Recents protection
├── QingGalleryApp.kt            # Application entry point, AppContainer, crash handler, startup tasks
├── core/
│   ├── designsystem/            # M3E theme (Monet dynamic color, 6 MaterialKolor palettes, AMOLED black),
│   │                            # custom expressive components, typography, shapes, and icons
│   ├── dispatchers/             # Coroutine DispatcherProvider abstraction for testability
│   ├── mvi/                     # MviViewModel<UiState, UiIntent, UiEffect> base contract
│   └── permission/              # Android 13/14+ granular media permission state reader
├── domain/
│   ├── model/                   # Pure Kotlin domain models (MediaItem, AlbumBucket, PrivacySettings, etc.)
│   ├── repository/              # Repository interfaces decoupled from Android frameworks
│   ├── update/                  # GitHub release metadata & repository configuration
│   ├── usecase/                 # Pure business rules (trash retention, PIN throttling, ISO-6709 parsing,
│   │                            # location normalization, image editor math)
│   └── util/                    # Shared domain utilities
├── data/
│   ├── exif/                    # EXIF metadata inspection, offline AI provenance (C2PA signature
│   │                            # verification against the bundled trust list, XMP), and EXIF stripping
│   ├── local/                   # Room database (QingDatabase, schema v1-v9 migrations, FTS5/FTS4 triggers)
│   ├── media/                   # Custom Coil MediaStore thumbnail fetcher and Motion Photo detector
│   ├── mediastore/              # Scoped-storage MediaStore queries, batch requests, and media export
│   ├── repository/              # Concrete MediaRepository & PreferencesRepository implementations
│   ├── security/                # PBKDF2-HMAC-SHA256 PIN verifier, monotonic-clock lockout & AppLockManager
│   ├── update/                  # GitHub Release checker and APK downloader (HTTPS allowlist, SHA-256 & signer checks)
│   └── worker/                  # WorkManager background jobs (TrashCleanupWorker, ReverseGeocodeWorker)
└── ui/
    ├── navigation/              # Jetpack Navigation Compose graph
    ├── shell/                   # Main two-tab shell (Photos / Albums) and shared scroll state
    ├── onboarding/              # First-launch media permission onboarding
    ├── photos/                  # Timeline grid with fast scrubbing, pinch density, and multi-selection
    ├── moments/                 # Offline memory curation, rediscover deck, and year capsules
    ├── albums/ & collections/   # Device albums, quick collections, hidden folders, and trash management
    ├── viewer/                  # Full-screen photo, GIF, Motion Photo, and ExoPlayer video viewer
    ├── editor/                  # Image editor (crop, straighten, tone/color adjustments, filters, markup)
    ├── video/                   # Video editor (trimming, playback preview, Media3 Transformer export)
    ├── map/                     # Local photo locations / footprint view
    ├── search/                  # Local full-text search (FTS5 with automatic FTS4 fallback)
    ├── security/                # App Lock overlay and 4-digit PIN setup flow
    ├── settings/ & about/       # Appearance, storage/trash retention, privacy, in-app updates, and licenses
    └── crash/                   # Isolated :crash process CrashRecoveryActivity
```

#### Key Architectural Details

- **Unidirectional Data Flow (MVI):** Feature ViewModels extend `MviViewModel<UiState, UiIntent, UiEffect>`, exposing immutable `StateFlow` state for Compose rendering and one-shot `Effect` streams for navigation, intents, and snackbars.
- **Local Indexing & Search:** `QingDatabase` (Room, schema version 9 with non-destructive migrations from v1 through v9) mirrors MediaStore metadata locally and installs an external-content `media_fts` virtual table using SQLite FTS5, automatically falling back to FTS4 on devices whose system `libsqlite` is compiled without FTS5.
- **Security & Privacy:** App Lock credentials live in an isolated DataStore (`qing_security_prefs`), excluded from Android cloud backup (`android:allowBackup="false"`, `data_extraction_rules.xml`) and JSON settings exports. PINs are salted and hashed with PBKDF2-HMAC-SHA256 (100,000 iterations), verified in constant time, and protected against brute-force attempts using a monotonic clock (`SystemClock.elapsedRealtime()`) that re-anchors across device reboots.
- **Crash Isolation:** Uncaught exceptions are routed to `CrashRecoveryActivity` running in a dedicated `:crash` process so crash diagnostics can be displayed cleanly without re-entering a broken main process.

### Toolchain & Dependencies

#### Build Toolchain

| Tool / SDK | Version | Purpose |
| :--- | :--- | :--- |
| Kotlin | `2.5.0` | Primary language and Compose Compiler plugin |
| KSP | `2.3.15` | Kotlin Symbol Processing for Room code generation |
| Android Gradle Plugin (AGP) | `9.5.3` | Android build system, R8 minification, resource shrinking |
| Gradle Wrapper | `9.9.4` | Reproducible project build runner |
| Java Compatibility | `JDK 17` | Source and target bytecode level (`JavaVersion.VERSION_17`) |
| Android SDK | `minSdk 33` / `compileSdk 37.2` / `targetSdk 37` | Targets Android 13 and newer with the Android 37.2 SDK |

#### Runtime Libraries

| Component / Artifact | Version | Purpose |
| :--- | :--- | :--- |
| `androidx.compose:compose-bom` | `2026.12.00` | Aligns Compose UI, Graphics, Animation, Foundation, and Material Icons Extended |
| `androidx.compose.material3:material3` | `1.5.0` | Material 3 Expressive components (`MaterialExpressiveTheme`, `MotionScheme.expressive()`, `ButtonGroup`, `HorizontalFloatingToolbar`, `LinearWavyProgressIndicator`, `LoadingIndicator`) |
| `androidx.graphics:graphics-shapes` | `1.1.0` | Rounded polygon and morphing shapes for expressive UI elements |
| `com.materialkolor:material-kolor` | `5.0.1` | Generates Material 3 (2025 spec) color schemes for the 6 built-in seed palettes |
| `androidx.navigation:navigation-compose` | `2.10.2` | Declarative screen routing and back-stack management |
| `androidx.core:core-ktx` | `1.20.0` | Android core Kotlin extensions (`SharedPreferences.edit`, URI helpers, `WindowCompat`) |
| `androidx.activity:activity-compose` | `1.13.0` | Edge-to-edge activity integration and Compose host |
| `androidx.lifecycle:lifecycle-*-compose` | `2.11.1` | Lifecycle-aware state collection (`collectAsStateWithLifecycle`) and `ViewModel` |
| `io.coil-kt.coil3:coil-compose`, `coil-video`, `coil-gif` | `3.7.0` | Asynchronous image, animated GIF, and video frame loading |
| `androidx.media3:media3-common`, `exoplayer`, `effect`, `transformer` | `1.11.1` | Inline video playback, Motion Photo playback, and hardware-accelerated video trimming/export |
| `androidx.room:room-runtime`, `room-ktx`, `room-compiler` | `2.8.5` | Local SQLite media index, DAO queries, and schema migrations |
| `androidx.datastore:datastore-preferences` | `1.3.0` | Persistent user preferences and isolated security/PIN throttle storage |
| `androidx.work:work-runtime-ktx` | `2.12.0` | Scheduled trash retention cleanup and incremental background reverse geocoding |
| `androidx.exifinterface:exifinterface` | `1.4.2` | EXIF metadata parsing, image orientation correction, and EXIF stripping on export |
| `androidx.biometric:biometric` | `1.4.0` | System biometric authentication prompt for App Lock |
| `androidx.profileinstaller:profileinstaller` | `1.4.1` | Baseline Profile installation to improve cold-start and scrolling performance |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.11.0` | Structured concurrency across UI, database, media, and network operations |

#### Testing Libraries

| Component / Artifact | Version | Purpose |
| :--- | :--- | :--- |
| `junit:junit` | `4.13.2` | Unit test runner and assertions |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test` | `1.11.0` | Deterministic coroutine and `Flow` testing |
| `androidx.room:room-testing` | `2.8.5` | Room database schema and migration verification |
| `androidx.test:core` | `1.7.0` | Android test context utilities |
| `org.robolectric:robolectric` | `4.18.1` | JVM-based Android framework and Compose UI behavior tests |

### Build Instructions

#### Prerequisites

- **JDK 17** installed and configured in `JAVA_HOME`
- **Android SDK** with **Android 37.2** platform and matching Build-Tools installed
- Configure the SDK location via `ANDROID_HOME` or a local `local.properties` file (not tracked by Git):

```properties
sdk.dir=/path/to/your/android-sdk
```

#### Common Gradle Commands

```bash
# Build Debug APK (applicationId: io.github.wg2038.qinggallery.debug)
./gradlew :app:assembleDebug

# Build Release APK (R8 minification + resource shrinking enabled)
./gradlew :app:assembleRelease

# Build Release-optimized APK signed with the debug key for on-device profiling
./gradlew :app:assembleOptimizedDebug

# Run all JVM & Robolectric unit tests
./gradlew :app:testDebugUnitTest

# Run Android Lint static analysis
./gradlew :app:lintDebug
```

#### Release Signing Configuration

By default, `:app:assembleRelease` produces an unsigned APK (`app/build/outputs/apk/release/app-release-unsigned.apk`). To produce a signed release build without committing secrets to version control, either create a root-level `keystore.properties` file:

```properties
storeFile=path/to/release.jks
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

or provide the same values through environment variables in CI:

- `QING_KEYSTORE_BASE64` (CI only, decoded by the release workflow)
- `QING_KEYSTORE_PATH`
- `QING_KEYSTORE_PASSWORD`
- `QING_KEY_ALIAS`
- `QING_KEY_PASSWORD`

Note: In-app update verification checks that downloaded APKs match the signing certificate of the installed app. Always sign subsequent release builds with the same release keystore.

### Permissions

Qing Gallery is designed as an offline-first local gallery. Photos and videos are never uploaded to external servers. Every permission declared in `AndroidManifest.xml` serves a specific on-device function:

| Permission | Required / Optional | Usage Description |
| :--- | :--- | :--- |
| `READ_MEDIA_IMAGES` | Required (Core) | Reads local images from Android MediaStore on Android 13+ for timeline, albums, viewer, and editing. |
| `READ_MEDIA_VIDEO` | Required (Core) | Reads local videos from Android MediaStore on Android 13+ for playback, trimming, and album browsing. |
| `READ_MEDIA_VISUAL_USER_SELECTED` | Optional (Android 14+) | Supports Android 14+ partial photo/video selection so users can grant access to specific items instead of the full library. |
| `ACCESS_MEDIA_LOCATION` | Optional | Reads unredacted GPS EXIF/ISO-6709 coordinates from original media files to power the local Places view and photo location metadata. |
| `MANAGE_MEDIA` | Optional (System Special Access) | Allows moving items to Trash, restoring, favoriting, or permanently deleting media without repeated system confirmation popups on Android 13+. If not granted, the app gracefully falls back to standard system confirmation dialogs. |
| `SET_WALLPAPER` | Optional (On-demand) | Sets a selected photo as the device home screen or lock screen wallpaper when invoked by the user. |
| `INTERNET` | Optional (Network Features Only) | Used strictly for: (1) Android's system `Geocoder` reverse-geocoding of GPS coordinates into city/region names, (2) checking GitHub Releases (`api.github.com` / `github.com` / `*.githubusercontent.com` HTTPS allowlist) for app updates and the About screen changelog/author avatar. No user media or telemetry is ever transmitted. |
| `ACCESS_NETWORK_STATE` | Optional | Used by WorkManager (`ReverseGeocodeWorker`) to defer reverse-geocoding retries until network connectivity is available. |
| `REQUEST_INSTALL_PACKAGES` | Optional (On-demand) | Launches the Android system package installer after an in-app GitHub Release APK passes archive header, signing-certificate, and SHA-256 integrity verification. |

---

## 简体中文

### 软件架构

Qing Gallery 采用单 Activity 分层架构，结合 **Clean Architecture** 模块边界与 UI 层的 **MVI（Model-View-Intent）** 单向数据流，并通过手写轻量依赖容器（`QingGalleryApp` / `AppContainer`）管理依赖，兼顾冷启动速度与代码可维护性。

```text
app/src/main/java/io/github/wg2038/qinggallery/
├── MainActivity.kt              # 单 Activity 宿主、首帧渲染门控、FLAG_SECURE 与最近任务防截屏保护
├── QingGalleryApp.kt            # Application 入口、AppContainer 依赖容器、全局异常捕获与启动迁移
├── core/
│   ├── designsystem/            # M3E 设计系统（Monet 动态取色、6 套 MaterialKolor 色板、AMOLED 纯黑）、
│   │                            # 自定义 Expressive 组件、字体、圆角与图标
│   ├── dispatchers/             # 协程 DispatcherProvider 抽象，便于单元测试注入
│   ├── mvi/                     # MviViewModel<UiState, UiIntent, UiEffect> 基类契约
│   └── permission/              # Android 13/14+ 细粒度媒体权限状态读取
├── domain/
│   ├── model/                   # 纯 Kotlin 领域模型（MediaItem、AlbumBucket、PrivacySettings 等）
│   ├── repository/              # 与 Android 框架解耦的仓库接口定义
│   ├── update/                  # GitHub Release 元数据与仓库配置
│   ├── usecase/                 # 纯业务逻辑（回收站保留策略、PIN 防爆破、ISO-6709 解析、
│   │                            # 地点名称规范化、图片编辑矩阵计算）
│   └── util/                    # 领域层通用工具
├── data/
│   ├── exif/                    # EXIF 信息解析、离线 AI 来源识别（C2PA 验签 + 内置信任列表 / XMP）与隐私 EXIF 擦除
│   ├── local/                   # Room 数据库（QingDatabase、v1-v9 无损迁移、FTS5/FTS4 同步触发器）
│   ├── media/                   # 自定义 Coil MediaStore 缩略图加载器与动态照片（Motion Photo）检测
│   ├── mediastore/              # 分区存储 MediaStore 查询、批量系统操作请求与媒体导出
│   ├── repository/              # MediaRepository 与 PreferencesRepository 具体实现
│   ├── security/                # PBKDF2-HMAC-SHA256 PIN 校验、单调时钟锁定与 AppLockManager
│   ├── update/                  # GitHub Release 检查与 APK 下载器（HTTPS 白名单、SHA-256 与签名校验）
│   └── worker/                  # WorkManager 后台任务（TrashCleanupWorker、ReverseGeocodeWorker）
└── ui/
    ├── navigation/              # Jetpack Navigation Compose 路由图
    ├── shell/                   # 照片 / 相册双 Tab 主框架与共享滚动状态
    ├── onboarding/              # 首次启动媒体权限引导页
    ├── photos/                  # 时间轴照片网格、快速滚动条、捏合换列与批量多选
    ├── moments/                 # 离线瞬间策展、重温牌堆与年份胶囊
    ├── albums/ & collections/   # 设备相册、快捷合集、隐藏文件夹与回收站管理
    ├── viewer/                  # 全屏看图、GIF、动态照片与 ExoPlayer 视频播放页
    ├── editor/                  # 图片编辑器（裁剪、拉直、光影/色彩调节、滤镜、涂鸦马赛克）
    ├── video/                   # 视频编辑器（剪辑片段、实时预览、Media3 Transformer 导出）
    ├── map/                     # 本地拍摄地点足迹视图
    ├── search/                  # 本地全文搜索（FTS5，不支持时自动降级 FTS4）
    ├── security/                # 应用锁遮罩与 4 位 PIN 设置流程
    ├── settings/ & about/       # 外观设置、存储与回收站保留期、隐私安全、应用内更新与开源许可
    └── crash/                   # 独立 :crash 进程运行的崩溃恢复页 CrashRecoveryActivity
```

#### 核心架构特性

- **单向数据流（MVI）：** 各页面 ViewModel 继承自 `MviViewModel<UiState, UiIntent, UiEffect>`，通过不可变 `StateFlow` 驱动 Compose 界面刷新，通过一次性 `Effect` 流处理页面跳转、系统 Intent 和 Snackbar 提示。
- **本地索引与全文检索：** `QingDatabase`（Room Schema v9，提供 v1 至 v9 完整无损迁移）在本地镜像缓存 MediaStore 元数据，并建立外部内容表 `media_fts`；优先启用 SQLite FTS5，若设备系统 `libsqlite` 未编译 FTS5 则自动降级为 FTS4。
- **隐私与安全隔离：** 应用锁凭据独立存储于 `qing_security_prefs` DataStore，已通过 `android:allowBackup="false"` 与 `data_extraction_rules.xml` 排除在系统云备份及 JSON 配置导出之外。PIN 码采用加盐 PBKDF2-HMAC-SHA256（100,000 次迭代）与常量时间比对，并结合 `SystemClock.elapsedRealtime()` 单调时钟实现跨重启防爆破锁定。
- **崩溃进程隔离：** 未捕获异常会拉起运行在独立 `:crash` 进程的 `CrashRecoveryActivity`，在主进程异常时不循环崩溃，清晰展示诊断信息。

### 工具链与组件依赖

#### 构建工具链

| 工具 / SDK | 版本 | 用途 |
| :--- | :--- | :--- |
| Kotlin | `2.5.0` | 主开发语言及 Compose 编译器插件 |
| KSP | `2.3.15` | 用于 Room 注解处理的 Kotlin 符号处理工具 |
| Android Gradle Plugin (AGP) | `9.5.3` | Android 构建系统、R8 代码混淆与资源压缩 |
| Gradle Wrapper | `9.9.4` | 统一可复现的项目构建版本 |
| Java 兼容性 | `JDK 17` | 源码与字节码目标版本（`JavaVersion.VERSION_17`） |
| Android SDK | `minSdk 33` / `compileSdk 37.2` / `targetSdk 37` | 兼容 Android 13 及以上，使用 Android 37.2 SDK |

#### 运行时依赖库

| 组件 / Artifact | 版本 | 用途 |
| :--- | :--- | :--- |
| `androidx.compose:compose-bom` | `2026.12.00` | 统一对齐 Compose UI、Graphics、Animation、Foundation 与 Material Icons Extended 版本 |
| `androidx.compose.material3:material3` | `1.5.0` | Material 3 Expressive 组件库（`MaterialExpressiveTheme`、`MotionScheme.expressive()`、`ButtonGroup`、`HorizontalFloatingToolbar`、`LinearWavyProgressIndicator`、`LoadingIndicator`） |
| `androidx.graphics:graphics-shapes` | `1.1.0` | Expressive 多边形与形态过渡形状支持 |
| `com.materialkolor:material-kolor` | `5.0.1` | 基于 Material 3（2025 规范）为 6 套内置主题色板动态生成配色方案 |
| `androidx.navigation:navigation-compose` | `2.10.2` | 声明式页面导航与返回栈管理 |
| `androidx.core:core-ktx` | `1.20.0` | Android 核心 Kotlin 扩展（`SharedPreferences.edit`、URI 工具、`WindowCompat`） |
| `androidx.activity:activity-compose` | `1.13.0` | Edge-to-Edge 沉浸式适配与 Compose 宿主集成 |
| `androidx.lifecycle:lifecycle-*-compose` | `2.11.1` | 生命周期感知状态收集（`collectAsStateWithLifecycle`）与 `ViewModel` |
| `io.coil-kt.coil3:coil-compose`, `coil-video`, `coil-gif` | `3.7.0` | 异步图片、动图 GIF 与视频封面帧加载 |
| `androidx.media3:media3-common`, `exoplayer`, `effect`, `transformer` | `1.11.1` | 应用内视频播放、动态照片播放及硬件加速视频剪辑导出 |
| `androidx.room:room-runtime`, `room-ktx`, `room-compiler` | `2.8.5` | 本地 SQLite 媒体索引、DAO 查询与数据库迁移 |
| `androidx.datastore:datastore-preferences` | `1.3.0` | 用户偏好设置与隔离的安全/PIN 锁定计数持久化 |
| `androidx.work:work-runtime-ktx` | `2.12.0` | 定时回收站过期清理与增量后台逆地理编码任务 |
| `androidx.exifinterface:exifinterface` | `1.4.2` | EXIF 拍摄信息读取、方向校正及导出时隐私 EXIF 剥离 |
| `androidx.biometric:biometric` | `1.4.0` | 应用锁生物识别（指纹/人脸）系统认证弹窗 |
| `androidx.profileinstaller:profileinstaller` | `1.4.1` | 基准配置文件（Baseline Profile）安装，优化冷启动与列表滑动性能 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.11.0` | 贯穿 UI、数据库、媒体处理与网络请求的结构化并发 |

#### 测试依赖库

| 组件 / Artifact | 版本 | 用途 |
| :--- | :--- | :--- |
| `junit:junit` | `4.13.2` | 单元测试框架与断言库 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test` | `1.11.0` | 协程与 `Flow` 确定性测试支持 |
| `androidx.room:room-testing` | `2.8.5` | Room 数据库 Schema 与迁移测试 |
| `androidx.test:core` | `1.7.0` | Android 测试上下文工具 |
| `org.robolectric:robolectric` | `4.18.1` | JVM 端 Android 框架与 Compose UI 行为单元测试 |

### 构建说明

#### 环境要求

- 已安装 **JDK 17** 并配置好 `JAVA_HOME`
- 已安装 **Android SDK**，包含 **Android 37.2** 平台及对应 Build-Tools
- 通过环境变量 `ANDROID_HOME` 或项目根目录的 `local.properties`（不纳入 Git 追踪）指定 SDK 路径：

```properties
sdk.dir=/path/to/your/android-sdk
```

#### 常用构建与测试命令

```bash
# 构建 Debug 安装包（包名后缀 .debug）
./gradlew :app:assembleDebug

# 构建 Release 安装包（开启 R8 混淆与资源压缩）
./gradlew :app:assembleRelease

# 构建带 R8 优化但使用 Debug 签名与包名的性能分析包
./gradlew :app:assembleOptimizedDebug

# 运行全部 JVM 与 Robolectric 单元测试
./gradlew :app:testDebugUnitTest

# 运行 Android Lint 静态代码检查
./gradlew :app:lintDebug
```

#### Release 签名配置

默认情况下 `:app:assembleRelease` 输出未签名安装包（`app/build/outputs/apk/release/app-release-unsigned.apk`）。为了在不将密钥提交到仓库的前提下产出正式签名包，可在项目根目录创建 `keystore.properties`：

```properties
storeFile=path/to/release.jks
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

或在 CI 环境中配置对应的环境变量：

- `QING_KEYSTORE_BASE64`（仅限 CI，由发布工作流解码）
- `QING_KEYSTORE_PATH`
- `QING_KEYSTORE_PASSWORD`
- `QING_KEY_ALIAS`
- `QING_KEY_PASSWORD`

注意：应用内更新流程会校验下载 APK 的签名证书是否与当前已安装应用一致，后续版本发布请始终使用同一正式签名密钥库。

### 权限使用说明

Qing Gallery 定位为离线优先的本地图库，用户的照片与视频绝不会上传到任何外部服务器。`AndroidManifest.xml` 中声明的每一项权限均对应明确的本地功能：

| 权限名称 | 必需 / 可选 | 用途说明 |
| :--- | :--- | :--- |
| `READ_MEDIA_IMAGES` | 核心必需 | 在 Android 13+ 上读取系统 MediaStore 中的本地图片，用于时间轴、相册、看图与图片编辑。 |
| `READ_MEDIA_VIDEO` | 核心必需 | 在 Android 13+ 上读取系统 MediaStore 中的本地视频，用于播放、剪辑与相册浏览。 |
| `READ_MEDIA_VISUAL_USER_SELECTED` | 可选（Android 14+） | 支持 Android 14+ 的“部分照片与视频授权”模式，允许用户仅授权指定媒体而非完整图库。 |
| `ACCESS_MEDIA_LOCATION` | 可选 | 读取原始媒体文件未脱敏的 GPS EXIF / ISO-6709 经纬度信息，用于本地「地点」视图与照片位置信息展示。 |
| `MANAGE_MEDIA` | 可选（系统特殊权限） | 在 Android 13+ 上移入回收站、恢复、收藏或永久删除媒体时免去反复弹出系统确认框；未授予时应用会自动降级为标准系统确认弹窗。 |
| `SET_WALLPAPER` | 可选（按需触发） | 在用户主动点击“设为壁纸”时，将所选照片应用为桌面或锁屏壁纸。 |
| `INTERNET` | 可选（仅限联网辅助功能） | 仅用于两项非核心辅助功能：(1) 调用 Android 系统 `Geocoder` 将本地 GPS 坐标反查为城市/地区名称；(2) 访问 GitHub Release（仅限 `api.github.com` / `github.com` / `*.githubusercontent.com` HTTPS 白名单）检查更新、拉取更新日志与关于页作者头像。绝不上传任何用户媒体或统计数据。 |
| `ACCESS_NETWORK_STATE` | 可选 | 供 WorkManager（`ReverseGeocodeWorker`）在无网络时延后逆地理编码重试，待网络恢复后再执行。 |
| `REQUEST_INSTALL_PACKAGES` | 可选（按需触发） | 在应用内下载的 GitHub Release APK 通过文件头、签名证书一致性与 SHA-256 完整性校验后，拉起系统安装器完成更新。 |
