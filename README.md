# Qing Gallery

Offline-first Android photo and video gallery built with Jetpack Compose and Material 3 Expressive.

Download the latest formal release from [GitHub Releases](https://github.com/wg2038/qing-gallery/releases/latest). Release versions are derived automatically from git tags such as `v1.0.0`. Manually dispatched releases increment the patch version by default, and `versionCode` increases automatically with every release instead of being hardcoded.

[English](#english) | [简体中文](#简体中文) | [繁體中文](#繁體中文)

## Screenshots

<table>
<tr><td align="center"><img src="docs/screenshots/01-photos.jpg" alt="Photos" width="220"><br>Photos</td><td align="center"><img src="docs/screenshots/02-albums.jpg" alt="Albums" width="220"><br>Albums</td><td align="center"><img src="docs/screenshots/03-viewer-details.jpg" alt="Viewer and EXIF details" width="220"><br>Viewer and EXIF details</td></tr>
<tr><td align="center"><img src="docs/screenshots/04-image-editor.jpg" alt="Image editor" width="220"><br>Image editor</td><td align="center"><img src="docs/screenshots/05-video-player.jpg" alt="Video playback" width="220"><br>Video playback</td><td align="center"><img src="docs/screenshots/06-licenses.jpg" alt="Licenses" width="220"><br>Licenses</td></tr>
<tr><td align="center"><img src="docs/screenshots/07-settings.jpg" alt="Settings" width="220"><br>Settings</td><td align="center"><img src="docs/screenshots/08-about.jpg" alt="About" width="220"><br>About</td><td align="center"><img src="docs/screenshots/09-changelog.jpg" alt="Changelog" width="220"><br>Changelog</td></tr>
</table>

---

## English

### Overview

Qing Gallery (`io.github.wg2038.qinggallery`) is a minimalist, offline-first Android photo and video gallery built with Jetpack Compose and Material 3 Expressive (M3E). It focuses on fast local media browsing, clean visual hierarchy, non-destructive photo and video editing, and privacy-respecting device storage access—without cloud sync, analytics, or bloated social features.

- **Package ID:** `io.github.wg2038.qinggallery`
- **Version:** derived automatically from the git release tag (`v1.0.0` for this release); `versionCode` is derived from the semantic version and increases with every release instead of being hardcoded
- **Minimum Android Version:** Android 13 (API 33)
- **Target / Compile SDK:** Android 16 (API 36)
- **License:** MIT (see [LICENSE](LICENSE) and [LICENSES.md](LICENSES.md))

### Developer's Note

The earliest sketches of this app go back to last December. I had been searching for a truly minimalist, offline photo gallery, so I tried building one myself. Looking back, my skills simply were not there yet. The few early prototypes I put together fell short in both performance and visual polish, and the project quietly sat on the shelf.

That changed this month. Seeing how seamlessly modern agent harnesses and LLMs now work together gave me the encouragement to pick it back up. Leaning on that workflow, I set aside a full week to focus solely on rebuilding and refining the app from the ground up.

On the design side, my choice was simple: embrace Material 3 Expressive (M3E) wholeheartedly. The design language is too lovely to resist, and shaping the interface around it felt natural. When it comes to features, the app stays intentionally lean, keeping only the everyday essentials that matter most to me. Earlier on, I experimented with OCR, local ONNX recognition models, and social additions like photo collages. With a little distance, though, I realized they did not quite belong in a quiet, focused gallery and offered little real value. Removing them felt slightly bittersweet, yet letting them go was the right call.

This release is finally the app I set out to create. It will continue to evolve over time, though I intend to keep it light and never let it drift into bloat. To be candid, Search is still a weak spot. I would genuinely like to make it useful, but I have not found an approach that feels right yet, so opening it feels rather underwhelming for now. Down the road, I may introduce features that fit more naturally and quietly give the Search button a smaller role.

cicada, Developer  
2026.12.12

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
│   ├── exif/                    # EXIF metadata inspection and privacy-safe EXIF stripping
│   ├── local/                   # Room database (QingDatabase, schema v1-v7 migrations, FTS5/FTS4 triggers)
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
    ├── photos/                  # Timeline grid with fast scrubbing and multi-selection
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
- **Local Indexing & Search:** `QingDatabase` (Room, schema version 7 with non-destructive migrations from v1 through v7) mirrors MediaStore metadata locally and installs an external-content `media_fts` virtual table using SQLite FTS5, automatically falling back to FTS4 on devices whose system `libsqlite` is compiled without FTS5.
- **Security & Privacy:** App Lock credentials live in an isolated DataStore (`qing_security_prefs`), excluded from Android cloud backup (`android:allowBackup="false"`, `data_extraction_rules.xml`) and JSON settings exports. PINs are salted and hashed with PBKDF2-HMAC-SHA256 (100,000 iterations), verified in constant time, and protected against brute-force attempts using a monotonic clock (`SystemClock.elapsedRealtime()`) that re-anchors across device reboots.
- **Crash Isolation:** Uncaught exceptions are routed to `CrashRecoveryActivity` running in a dedicated `:crash` process so crash diagnostics can be displayed cleanly without re-entering a broken main process.

### Toolchain & Dependencies

#### Build Toolchain

| Tool / SDK | Version | Purpose |
| :--- | :--- | :--- |
| Kotlin | `2.3.20` | Primary language and Compose Compiler plugin |
| KSP | `2.3.14` | Kotlin Symbol Processing for Room code generation |
| Android Gradle Plugin (AGP) | `9.2.1` | Android build system, R8 minification, resource shrinking |
| Gradle Wrapper | `9.4.1` | Reproducible project build runner |
| Java Compatibility | `JDK 17` | Source and target bytecode level (`JavaVersion.VERSION_17`) |
| Android SDK | `minSdk 33` / `compileSdk 36` / `targetSdk 36` | Targets Android 13 through Android 16 |

#### Runtime Libraries

| Component / Artifact | Version | Purpose |
| :--- | :--- | :--- |
| `androidx.compose:compose-bom` | `2026.03.01` | Aligns Compose UI, Graphics, Animation, Foundation, and Material Icons Extended |
| `androidx.compose.material3:material3` | `1.5.0-alpha08` | Material 3 Expressive components (`MaterialExpressiveTheme`, `MotionScheme.expressive()`, `ButtonGroup`, `HorizontalFloatingToolbar`, `LinearWavyProgressIndicator`, `LoadingIndicator`) |
| `androidx.graphics:graphics-shapes` | `1.1.0` | Rounded polygon and morphing shapes for expressive UI elements |
| `com.materialkolor:material-kolor` | `4.1.1` | Generates Material 3 (2025 spec) color schemes for the 6 built-in seed palettes |
| `androidx.navigation:navigation-compose` | `2.9.8` | Declarative screen routing and back-stack management |
| `androidx.core:core-ktx` | `1.18.0` | Android core Kotlin extensions (`SharedPreferences.edit`, URI helpers, `WindowCompat`) |
| `androidx.activity:activity-compose` | `1.13.0` | Edge-to-edge activity integration and Compose host |
| `androidx.lifecycle:lifecycle-*-compose` | `2.10.0` | Lifecycle-aware state collection (`collectAsStateWithLifecycle`) and `ViewModel` |
| `io.coil-kt.coil3:coil-compose`, `coil-video`, `coil-gif` | `3.4.0` | Asynchronous image, animated GIF, and video frame loading |
| `androidx.media3:media3-common`, `exoplayer`, `effect`, `transformer` | `1.3.0` | Inline video playback, Motion Photo playback, and hardware-accelerated video trimming/export |
| `androidx.room:room-runtime`, `room-ktx`, `room-compiler` | `2.7.1` | Local SQLite media index, DAO queries, and schema migrations |
| `androidx.datastore:datastore-preferences` | `1.1.2` | Persistent user preferences and isolated security/PIN throttle storage |
| `androidx.work:work-runtime-ktx` | `2.11.2` | Scheduled trash retention cleanup and incremental background reverse geocoding |
| `androidx.exifinterface:exifinterface` | `1.4.2` | EXIF metadata parsing, image orientation correction, and EXIF stripping on export |
| `androidx.biometric:biometric` | `1.1.0` | System biometric authentication prompt for App Lock |
| `androidx.profileinstaller:profileinstaller` | `1.4.1` | Baseline Profile installation to improve cold-start and scrolling performance |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.10.2` | Structured concurrency across UI, database, media, and network operations |

#### Testing Libraries

| Component / Artifact | Version | Purpose |
| :--- | :--- | :--- |
| `junit:junit` | `4.13.2` | Unit test runner and assertions |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test` | `1.10.2` | Deterministic coroutine and `Flow` testing |
| `androidx.room:room-testing` | `2.7.1` | Room database schema and migration verification |
| `androidx.test:core` | `1.7.0` | Android test context utilities |
| `org.robolectric:robolectric` | `4.18.1` | JVM-based Android framework and Compose UI behavior tests |

### Build Instructions

#### Prerequisites

- **JDK 17** installed and configured in `JAVA_HOME`
- **Android SDK** with **Android 16 (API 36)** platform and matching Build-Tools installed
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

### 项目简介

Qing Gallery（包名 `io.github.wg2038.qinggallery`）是一款基于 Jetpack Compose 与 Material 3 Expressive（M3E）构建的极简、离线优先 Android 本地图库应用。应用专注于流畅的本地照片与视频浏览、克制的视觉层级、无损导出式图片与视频编辑，以及尊重隐私的本地存储访问，不包含云同步、数据埋点或冗余的社交功能。

- **应用包名：** `io.github.wg2038.qinggallery`
- **当前版本：** 根据 Git 发布标签自动派生（本次发布为 `v1.0.0`）；`versionCode` 由语义化版本自动派生，每次发布自动递增，不硬编码
- **最低系统版本：** Android 13（API 33）
- **目标 / 编译 SDK：** Android 16（API 36）
- **开源协议：** MIT（详见 [LICENSE](LICENSE) 与 [LICENSES.md](LICENSES.md)）

### 开发者寄语

关于这款应用，最初的念头其实早在去年十二月就埋下了。那时候我一直想找一款纯粹、极简的离线图库，便试着自己动手去做。只是当时技术积累还不够深厚，折腾出来的几个早期版本，无论流畅度还是视觉观感都差强人意，最后也只能暂时搁置。

直到这个月，重新拾起这个想法的契机才真正成熟。如今的 Agent Harness 已经能与大模型形成相当默契的配合，借着这套顺手的新工作流，我沉下心来，用整整一周的时间将它重新打磨成型。

在界面设计上，我没有做太多多余的尝试，只是纯粹地拥抱了 Material 3 Expressive（M3E）。这套设计语言本身足够动人，顺着它的规范去构建，整体体验自然就很舒展。功能层面则保持着刻意的克制，只留下对我而言真正高频、核心的部分。回过头看，开发初期我也曾走过一些弯路，尝试加入 OCR 文字识别、基于 ONNX 的本地识别模型，还有拼图之类偏向社交的功能。可真正静下来用过之后才慢慢意识到，它们并不贴合一款纯粹图库的定位，实际用处寥寥。虽然心里多少有些舍不得，最终还是决定一一做减法。

眼前的这个正式版，终于贴近了我最初理想中的模样。未来它依然会慢慢生长，但我希望它始终保持轻盈，不要滑向臃肿。坦白说，目前的「搜索」功能还很欠缺火候。我一直想把它做得更实用，却始终没找到令人满意的思路，现在点进去难免有些食之无味。如果将来想到更契合这款图库的新方向，或许会顺势引入进来，并慢慢淡化这颗「搜索」按钮的存在感。

开发者 cicada  
2026.12.12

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
│   ├── exif/                    # EXIF 信息解析与导出时隐私 EXIF 擦除
│   ├── local/                   # Room 数据库（QingDatabase、v1-v7 无损迁移、FTS5/FTS4 同步触发器）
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
    ├── photos/                  # 时间轴照片网格、快速滚动条与批量多选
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
- **本地索引与全文检索：** `QingDatabase`（Room Schema v7，提供 v1 至 v7 完整无损迁移）在本地镜像缓存 MediaStore 元数据，并建立外部内容表 `media_fts`；优先启用 SQLite FTS5，若设备系统 `libsqlite` 未编译 FTS5 则自动降级为 FTS4。
- **隐私与安全隔离：** 应用锁凭据独立存储于 `qing_security_prefs` DataStore，已通过 `android:allowBackup="false"` 与 `data_extraction_rules.xml` 排除在系统云备份及 JSON 配置导出之外。PIN 码采用加盐 PBKDF2-HMAC-SHA256（100,000 次迭代）与常量时间比对，并结合 `SystemClock.elapsedRealtime()` 单调时钟实现跨重启防爆破锁定。
- **崩溃进程隔离：** 未捕获异常会拉起运行在独立 `:crash` 进程的 `CrashRecoveryActivity`，在主进程异常时不循环崩溃，清晰展示诊断信息。

### 工具链与组件依赖

#### 构建工具链

| 工具 / SDK | 版本 | 用途 |
| :--- | :--- | :--- |
| Kotlin | `2.3.20` | 主开发语言及 Compose 编译器插件 |
| KSP | `2.3.14` | 用于 Room 注解处理的 Kotlin 符号处理工具 |
| Android Gradle Plugin (AGP) | `9.2.1` | Android 构建系统、R8 代码混淆与资源压缩 |
| Gradle Wrapper | `9.4.1` | 统一可复现的项目构建版本 |
| Java 兼容性 | `JDK 17` | 源码与字节码目标版本（`JavaVersion.VERSION_17`） |
| Android SDK | `minSdk 33` / `compileSdk 36` / `targetSdk 36` | 兼容 Android 13 至 Android 16 |

#### 运行时依赖库

| 组件 / Artifact | 版本 | 用途 |
| :--- | :--- | :--- |
| `androidx.compose:compose-bom` | `2026.03.01` | 统一对齐 Compose UI、Graphics、Animation、Foundation 与 Material Icons Extended 版本 |
| `androidx.compose.material3:material3` | `1.5.0-alpha08` | Material 3 Expressive 组件库（`MaterialExpressiveTheme`、`MotionScheme.expressive()`、`ButtonGroup`、`HorizontalFloatingToolbar`、`LinearWavyProgressIndicator`、`LoadingIndicator`） |
| `androidx.graphics:graphics-shapes` | `1.1.0` | Expressive 多边形与形态过渡形状支持 |
| `com.materialkolor:material-kolor` | `4.1.1` | 基于 Material 3（2025 规范）为 6 套内置主题色板动态生成配色方案 |
| `androidx.navigation:navigation-compose` | `2.9.8` | 声明式页面导航与返回栈管理 |
| `androidx.core:core-ktx` | `1.18.0` | Android 核心 Kotlin 扩展（`SharedPreferences.edit`、URI 工具、`WindowCompat`） |
| `androidx.activity:activity-compose` | `1.13.0` | Edge-to-Edge 沉浸式适配与 Compose 宿主集成 |
| `androidx.lifecycle:lifecycle-*-compose` | `2.10.0` | 生命周期感知状态收集（`collectAsStateWithLifecycle`）与 `ViewModel` |
| `io.coil-kt.coil3:coil-compose`, `coil-video`, `coil-gif` | `3.4.0` | 异步图片、动图 GIF 与视频封面帧加载 |
| `androidx.media3:media3-common`, `exoplayer`, `effect`, `transformer` | `1.3.0` | 应用内视频播放、动态照片播放及硬件加速视频剪辑导出 |
| `androidx.room:room-runtime`, `room-ktx`, `room-compiler` | `2.7.1` | 本地 SQLite 媒体索引、DAO 查询与数据库迁移 |
| `androidx.datastore:datastore-preferences` | `1.1.2` | 用户偏好设置与隔离的安全/PIN 锁定计数持久化 |
| `androidx.work:work-runtime-ktx` | `2.11.2` | 定时回收站过期清理与增量后台逆地理编码任务 |
| `androidx.exifinterface:exifinterface` | `1.4.2` | EXIF 拍摄信息读取、方向校正及导出时隐私 EXIF 剥离 |
| `androidx.biometric:biometric` | `1.1.0` | 应用锁生物识别（指纹/人脸）系统认证弹窗 |
| `androidx.profileinstaller:profileinstaller` | `1.4.1` | 基准配置文件（Baseline Profile）安装，优化冷启动与列表滑动性能 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.10.2` | 贯穿 UI、数据库、媒体处理与网络请求的结构化并发 |

#### 测试依赖库

| 组件 / Artifact | 版本 | 用途 |
| :--- | :--- | :--- |
| `junit:junit` | `4.13.2` | 单元测试框架与断言库 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test` | `1.10.2` | 协程与 `Flow` 确定性测试支持 |
| `androidx.room:room-testing` | `2.7.1` | Room 数据库 Schema 与迁移测试 |
| `androidx.test:core` | `1.7.0` | Android 测试上下文工具 |
| `org.robolectric:robolectric` | `4.18.1` | JVM 端 Android 框架与 Compose UI 行为单元测试 |

### 构建说明

#### 环境要求

- 已安装 **JDK 17** 并配置好 `JAVA_HOME`
- 已安装 **Android SDK**，包含 **Android 16（API 36）** 平台及对应 Build-Tools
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

---

## 繁體中文

### 專案簡介

Qing Gallery（套件名稱 `io.github.wg2038.qinggallery`）是一款以 Jetpack Compose 與 Material 3 Expressive（M3E）打造的極簡、離線優先 Android 本地圖庫應用程式。專注於流暢的本地相片與影片瀏覽、克制的視覺層次、無損匯出式圖片與影片編輯，以及尊重隱私的裝置儲存存取，不包含雲端同步、追蹤分析或冗餘的社群功能。

- **套件名稱：** `io.github.wg2038.qinggallery`
- **目前版本：** 根據 Git 發布標籤自動派生（本次發佈為 `v1.0.0`）；`versionCode` 由語義化版本自動派生，每次發佈自動遞增，不硬編碼
- **最低系統版本：** Android 13（API 33）
- **目標 / 編譯 SDK：** Android 16（API 36）
- **開源授權：** MIT（詳見 [LICENSE](LICENSE) 與 [LICENSES.md](LICENSES.md)）

### 開發者寄語

這款應用程式最早的雛形，其實可以追溯到去年十二月。那時我很想擁有一個極簡、完全離線的圖庫，便試著自己動手開發。只是當時的技術累積還不夠深厚，陸續做出的幾個早期版本，無論是流暢度還是介面美感都不盡理想，最後只好先暫時放下。

直到這個月，重新出發的時機才真正成熟。如今的 Agent Harness 與大型語言模型已經能達成相當默契的協作，靠著這套得力的新工作流，我靜下心來，花了一整週的時間反覆雕琢，終於把想法落成了現實。

視覺風格方面，我選擇毫無保留地擁抱 Material 3 Expressive（M3E）設計語言。它的細節與生命力實在令人著迷，順著這套語彙去延展，整個介面自然流露出我很喜歡的質感。功能上則刻意維持克制，只保留對我來說最核心的日常所需。回頭檢視這段過程，早期我也曾嘗試加入 OCR 文字辨識、本地 ONNX 模型辨識，以及拼圖等偏向社群分享的功能。然而真正沉澱下來思考後，才發現這些設計與一款純粹圖庫的初衷並不相契，實際意義有限。雖然割捨起來難免有些遺憾，最後還是決定把它們一一卸下。

眼前的這個正式版，正是我心裡一直期待的樣子。未來它還會繼續演進，但我始終提醒自己，不要讓它一步步走向臃腫。老實說，目前的「搜尋」功能還留有一點遺憾。我很想把它打磨得更稱手，卻一時還沒有合適的靈感，現在點進去確實顯得有些多餘。之後如果有了更貼合的新點子，不排除會將其納入，並順勢淡化這顆「搜尋」按鈕的存在感。

開發者 cicada  
2026.12.12

### 軟體架構

Qing Gallery 採用單一 Activity 分層架構，結合 **Clean Architecture** 模組邊界與 UI 層的 **MVI（Model-View-Intent）** 單向資料流，並透過手動輕量依賴容器（`QingGalleryApp` / `AppContainer`）管理相依性，兼顧冷啟動速度與程式碼可維護性。

```text
app/src/main/java/io/github/wg2038/qinggallery/
├── MainActivity.kt              # 單一 Activity 宿主、首幀繪製閘門、FLAG_SECURE 與最近使用防截圖保護
├── QingGalleryApp.kt            # Application 進入點、AppContainer 依賴容器、全域例外攔截與啟動遷移
├── core/
│   ├── designsystem/            # M3E 設計系統（Monet 動態取色、6 套 MaterialKolor 色票、AMOLED 純黑）、
│   │                            # 自訂 Expressive 元件、字型、形狀與圖示
│   ├── dispatchers/             # 協程 DispatcherProvider 抽象，便於單元測試替換
│   ├── mvi/                     # MviViewModel<UiState, UiIntent, UiEffect> 基礎介面
│   └── permission/              # Android 13/14+ 細粒度媒體權限狀態讀取
├── domain/
│   ├── model/                   # 純 Kotlin 領域模型（MediaItem、AlbumBucket、PrivacySettings 等）
│   ├── repository/              # 與 Android 框架解耦的 Repository 介面
│   ├── update/                  # GitHub Release 中繼資料與儲存庫設定
│   ├── usecase/                 # 純業務邏輯（資源回收筒保留規則、PIN 防暴力破解、ISO-6709 解析、
│   │                            # 地點名稱正規化、圖片編輯矩陣計算）
│   └── util/                    # 領域層共用工具
├── data/
│   ├── exif/                    # EXIF 拍攝資訊讀取與匯出時隱私 EXIF 移除
│   ├── local/                   # Room 資料庫（QingDatabase、v1-v7 無損遷移、FTS5/FTS4 同步觸發器）
│   ├── media/                   # 自訂 Coil MediaStore 縮圖載入器與動態相片（Motion Photo）偵測
│   ├── mediastore/              # 分區儲存 MediaStore 查詢、批次系統操作請求與媒體匯出
│   ├── repository/              # MediaRepository 與 PreferencesRepository 實作
│   ├── security/                # PBKDF2-HMAC-SHA256 PIN 驗證、單調時鐘鎖定與 AppLockManager
│   ├── update/                  # GitHub Release 檢查與 APK 下載器（HTTPS 白名單、SHA-256 與簽章驗證）
│   └── worker/                  # WorkManager 背景任務（TrashCleanupWorker、ReverseGeocodeWorker）
└── ui/
    ├── navigation/              # Jetpack Navigation Compose 路由圖
    ├── shell/                   # 相片 / 相簿雙分頁主框架與共享捲動狀態
    ├── onboarding/              # 首次啟動媒體權限引導頁
    ├── photos/                  # 時間軸相片網格、快速捲軸與批次多選
    ├── albums/ & collections/   # 裝置相簿、快捷合集、隱藏資料夾與資源回收筒管理
    ├── viewer/                  # 全螢幕檢視、GIF、動態相片與 ExoPlayer 影片播放頁
    ├── editor/                  # 圖片編輯器（裁切、拉直、光影/色彩微調、濾鏡、塗鴉馬賽克）
    ├── video/                   # 影片編輯器（片段修剪、即時預覽、Media3 Transformer 匯出）
    ├── map/                     # 本地拍攝地點足跡檢視
    ├── search/                  # 本地全文搜尋（FTS5，不支援時自動降級為 FTS4）
    ├── security/                # 應用程式鎖遮罩與 4 位數 PIN 設定流程
    ├── settings/ & about/       # 外觀設定、儲存與回收筒保留期、隱私安全、應用內更新與開源授權
    └── crash/                   # 獨立 :crash 行程執行的當機恢復頁 CrashRecoveryActivity
```

#### 核心架構特點

- **單向資料流（MVI）：** 各功能 ViewModel 繼承自 `MviViewModel<UiState, UiIntent, UiEffect>`，透過不可變 `StateFlow` 驅動 Compose 畫面更新，並以一次性 `Effect` 處理導覽、系統 Intent 與 Snackbar 提示。
- **本地索引與全文檢索：** `QingDatabase`（Room Schema v7，提供 v1 至 v7 完整無損遷移）在本地鏡像快取 MediaStore 中繼資料，並建立外部內容表 `media_fts`；優先使用 SQLite FTS5，若裝置系統 `libsqlite` 未編譯 FTS5 則自動降級至 FTS4。
- **隱私與安全隔離：** 應用程式鎖憑證獨立儲存於 `qing_security_prefs` DataStore，並透過 `android:allowBackup="false"` 與 `data_extraction_rules.xml` 排除於系統雲端備份及 JSON 設定匯出之外。PIN 碼採用加鹽 PBKDF2-HMAC-SHA256（100,000 次迭代）與常數時間比對，搭配 `SystemClock.elapsedRealtime()` 單調時鐘實現跨重新開機防暴力破解鎖定。
- **當機行程隔離：** 未攔截例外會導向執行於獨立 `:crash` 行程的 `CrashRecoveryActivity`，避免主行程異常時陷入重複當機，能穩定顯示診斷資訊。

### 工具鏈與元件相依性

#### 建置工具鏈

| 工具 / SDK | 版本 | 用途 |
| :--- | :--- | :--- |
| Kotlin | `2.3.20` | 主要開發語言與 Compose 編譯器外掛 |
| KSP | `2.3.14` | 用於 Room 註解處理的 Kotlin 符號處理工具 |
| Android Gradle Plugin (AGP) | `9.2.1` | Android 建置系統、R8 程式碼混淆與資源壓縮 |
| Gradle Wrapper | `9.4.1` | 一致且可重現的專案建置執行器 |
| Java 相容性 | `JDK 17` | 原始碼與位元組碼目標層級（`JavaVersion.VERSION_17`） |
| Android SDK | `minSdk 33` / `compileSdk 36` / `targetSdk 36` | 支援 Android 13 至 Android 16 |

#### 執行階段函式庫

| 元件 / Artifact | 版本 | 用途 |
| :--- | :--- | :--- |
| `androidx.compose:compose-bom` | `2026.03.01` | 統一對齊 Compose UI、Graphics、Animation、Foundation 與 Material Icons Extended 版本 |
| `androidx.compose.material3:material3` | `1.5.0-alpha08` | Material 3 Expressive 元件庫（`MaterialExpressiveTheme`、`MotionScheme.expressive()`、`ButtonGroup`、`HorizontalFloatingToolbar`、`LinearWavyProgressIndicator`、`LoadingIndicator`） |
| `androidx.graphics:graphics-shapes` | `1.1.0` | Expressive 多邊形與形態變換形狀支援 |
| `com.materialkolor:material-kolor` | `4.1.1` | 依據 Material 3（2025 規範）為 6 套內建主題色票動態產生配色方案 |
| `androidx.navigation:navigation-compose` | `2.9.8` | 宣告式畫面路由與返回堆疊管理 |
| `androidx.core:core-ktx` | `1.18.0` | Android 核心 Kotlin 擴充（`SharedPreferences.edit`、URI 工具、`WindowCompat`） |
| `androidx.activity:activity-compose` | `1.13.0` | Edge-to-Edge 滿版整合與 Compose 宿主支援 |
| `androidx.lifecycle:lifecycle-*-compose` | `2.10.0` | 生命週期感知狀態收集（`collectAsStateWithLifecycle`）與 `ViewModel` |
| `io.coil-kt.coil3:coil-compose`, `coil-video`, `coil-gif` | `3.4.0` | 非同步圖片、動態 GIF 與影片影格載入 |
| `androidx.media3:media3-common`, `exoplayer`, `effect`, `transformer` | `1.3.0` | 應用內影片播放、動態相片播放與硬體加速影片剪輯匯出 |
| `androidx.room:room-runtime`, `room-ktx`, `room-compiler` | `2.7.1` | 本地 SQLite 媒體索引、DAO 查詢與資料庫遷移 |
| `androidx.datastore:datastore-preferences` | `1.1.2` | 使用者偏好設定與隔離的安全/PIN 鎖定狀態持久化 |
| `androidx.work:work-runtime-ktx` | `2.11.2` | 定期清理逾期回收筒項目與增量背景逆地理編碼任務 |
| `androidx.exifinterface:exifinterface` | `1.4.2` | EXIF 中繼資料解析、方向校正與匯出時隱私 EXIF 移除 |
| `androidx.biometric:biometric` | `1.1.0` | 應用程式鎖生物辨識（指紋/臉部）系統驗證視窗 |
| `androidx.profileinstaller:profileinstaller` | `1.4.1` | 基準設定檔（Baseline Profile）安裝，改善冷啟動與捲動流暢度 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.10.2` | 涵蓋 UI、資料庫、媒體處理與網路請求的結構化並行 |

#### 測試函式庫

| 元件 / Artifact | 版本 | 用途 |
| :--- | :--- | :--- |
| `junit:junit` | `4.13.2` | 單元測試執行器與斷言工具 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test` | `1.10.2` | 協程與 `Flow` 確定性測試支援 |
| `androidx.room:room-testing` | `2.7.1` | Room 資料庫 Schema 與遷移驗證 |
| `androidx.test:core` | `1.7.0` | Android 測試環境工具 |
| `org.robolectric:robolectric` | `4.18.1` | JVM 端 Android 框架與 Compose UI 行為單元測試 |

### 建置說明

#### 環境需求

- 已安裝 **JDK 17** 並設定 `JAVA_HOME`
- 已安裝 **Android SDK**，包含 **Android 16（API 36）** 平台與對應 Build-Tools
- 透過環境變數 `ANDROID_HOME` 或專案根目錄的 `local.properties`（不納入 Git 追蹤）指定 SDK 路徑：

```properties
sdk.dir=/path/to/your/android-sdk
```

#### 常用建置與測試指令

```bash
# 建置 Debug 安裝檔（套件名稱後綴 .debug）
./gradlew :app:assembleDebug

# 建置 Release 安裝檔（啟用 R8 混淆與資源壓縮）
./gradlew :app:assembleRelease

# 建置啟用 R8 最佳化但沿用 Debug 簽章與套件名稱的效能分析版本
./gradlew :app:assembleOptimizedDebug

# 執行所有 JVM 與 Robolectric 單元測試
./gradlew :app:testDebugUnitTest

# 執行 Android Lint 靜態分析
./gradlew :app:lintDebug
```

#### Release 簽章設定

預設情況下 `:app:assembleRelease` 會產出未簽章安裝檔（`app/build/outputs/apk/release/app-release-unsigned.apk`）。為了在不將金鑰提交至版本控制的前提下產出正式簽章版本，可在專案根目錄建立 `keystore.properties`：

```properties
storeFile=path/to/release.jks
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

或在 CI 環境中設定對應的環境變數：

- `QING_KEYSTORE_BASE64`（僅限 CI，由發布工作流程解碼）
- `QING_KEYSTORE_PATH`
- `QING_KEYSTORE_PASSWORD`
- `QING_KEY_ALIAS`
- `QING_KEY_PASSWORD`

注意：應用內更新會驗證下載的 APK 簽章憑證是否與目前已安裝應用程式一致，後續版本發佈請務必沿用同一份正式簽章金鑰庫。

### 權限使用說明

Qing Gallery 定位為離線優先的本地圖庫，使用者的相片與影片絕不會上傳至任何外部伺服器。`AndroidManifest.xml` 宣告的每一項權限皆對應明確的本地功能：

| 權限名稱 | 必要 / 選用 | 用途說明 |
| :--- | :--- | :--- |
| `READ_MEDIA_IMAGES` | 核心必要 | 於 Android 13+ 讀取系統 MediaStore 中的本地圖片，供時間軸、相簿、檢視與圖片編輯使用。 |
| `READ_MEDIA_VIDEO` | 核心必要 | 於 Android 13+ 讀取系統 MediaStore 中的本地影片，供播放、剪輯與相簿瀏覽使用。 |
| `READ_MEDIA_VISUAL_USER_SELECTED` | 選用（Android 14+） | 支援 Android 14+ 的「部分相片與影片授權」模式，讓使用者僅授權指定項目而非整個圖庫。 |
| `ACCESS_MEDIA_LOCATION` | 選用 | 讀取原始媒體檔案未去識別化的 GPS EXIF / ISO-6709 座標資訊，用於本地「地點」檢視與相片位置顯示。 |
| `MANAGE_MEDIA` | 選用（系統特殊權限） | 於 Android 13+ 移至資源回收筒、還原、收藏或永久刪除媒體時免除重複跳出系統確認視窗；未授予時會自動退回標準系統確認對話框。 |
| `SET_WALLPAPER` | 選用（按需觸發） | 當使用者主動點擊「設為桌布」時，將選取的相片套用為主畫面或鎖定畫面桌布。 |
| `INTERNET` | 選用（僅限聯網輔助功能） | 僅用於兩項非核心輔助功能：(1) 呼叫 Android 系統 `Geocoder` 將本地 GPS 座標反查為城市/區域名稱；(2) 存取 GitHub Release（僅限 `api.github.com` / `github.com` / `*.githubusercontent.com` HTTPS 白名單）檢查更新、取得更新紀錄與關於頁面作者頭像。絕不上傳任何使用者媒體或統計資料。 |
| `ACCESS_NETWORK_STATE` | 選用 | 供 WorkManager（`ReverseGeocodeWorker`）在離線時延後逆地理編碼重試，待網路恢復後再執行。 |
| `REQUEST_INSTALL_PACKAGES` | 選用（按需觸發） | 於應用內下載的 GitHub Release APK 通過檔案標頭、簽章憑證一致性與 SHA-256 完整性驗證後，呼叫系統安裝程式完成更新。 |
