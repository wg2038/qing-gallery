<div align="center">

<img src="docs/assets/logo.png" width="96" alt="Qing Gallery">

# Qing Gallery

**A minimalist, offline-first photo and video gallery for Android, built with Jetpack Compose and Material 3 Expressive.**

[![Latest release](https://img.shields.io/github/v/release/wg2038/qing-gallery)](https://github.com/wg2038/qing-gallery/releases/latest)
[![CI](https://img.shields.io/github/actions/workflow/status/wg2038/qing-gallery/ci.yml?branch=main)](https://github.com/wg2038/qing-gallery/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
![Android 13+](https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&logoColor=white)
![SDK 37](https://img.shields.io/badge/SDK-37.2-3DDC84?logo=android&logoColor=white)
<br>
[![Kotlin](https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
![Jetpack Compose](https://img.shields.io/badge/Jetpack_Compose-2026.12.00-4285F4?logo=jetpackcompose&logoColor=white)
![Material 3 Expressive](https://img.shields.io/badge/M3_Expressive-1.5.0-6750A4?logo=materialdesign&logoColor=white)

[Download APK](https://github.com/wg2038/qing-gallery/releases/latest) · [English](#english) · [简体中文](#简体中文)

</div>

## English

Qing Gallery is a local photo and video gallery for Android 13 and newer. It is built with Jetpack Compose, Material 3 Expressive, and the Android 37 SDK, with no cloud sync, account, telemetry, or network requirement for browsing your library.

### Highlights

- **Photos Timeline**: Fast scrolling with a date bubble, drag-to-select, and fluid two-finger pinch to switch between 3, 4, and 5 columns with a GPU snapshot crossfade and zero black edges.
- **Albums & Collections**: Quick-access capsules for Favorites, Videos, Screenshots, Places, Downloads, and Trash, plus device folders with pin/hide management and 2/3/4-column layouts.
- **Moments Curation**: Offline rediscovery cards, year capsules, trips, event bursts, and favorite spotlights generated entirely on-device, with a persistent rediscover deck between visits.
- **Full-Screen Viewer**: Smooth photo, GIF, Motion Photo, and video viewing with EXIF details, offline C2PA provenance, histograms, local places, zoom, and shared-element transitions.
- **Non-Destructive Editing**: Crop, straighten, adjust light and color, apply filters, and draw markup, or trim and export videos with Media3 Transformer without modifying originals.
- **Privacy & Appearance**: App lock with a 4-digit PIN and biometrics, optional EXIF stripping when sharing, Wallpaper Dynamic Color, six built-in MaterialKolor palettes, and an AMOLED black mode.
- **Local Search & Places**: SQLite FTS5 full-text search with FTS4 fallback, a local places view, an adaptive trash cleanup schedule, and in-app GitHub release updates with signature verification.

### Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/01-photos.jpg" width="210" alt="Photos timeline"><br>Photos</td>
    <td align="center"><img src="docs/screenshots/02-albums.jpg" width="210" alt="Albums and collections"><br>Albums</td>
    <td align="center"><img src="docs/screenshots/06-moments.jpg" width="210" alt="Moments curation"><br>Moments</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/03-viewer-details.jpg" width="210" alt="Viewer and EXIF details"><br>Viewer &amp; EXIF</td>
    <td align="center"><img src="docs/screenshots/04-image-editor.jpg" width="210" alt="Image editor"><br>Image Editor</td>
    <td align="center"><img src="docs/screenshots/05-video-player.jpg" width="210" alt="Video playback"><br>Video Playback</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/07-settings.jpg" width="210" alt="Settings and themes"><br>Settings</td>
    <td align="center"><img src="docs/screenshots/08-about.jpg" width="210" alt="About Qing Gallery"><br>About</td>
    <td align="center"><img src="docs/screenshots/09-changelog.jpg" width="210" alt="Changelog"><br>Changelog</td>
  </tr>
</table>

### Tech Stack

| Area | Version / Tool |
| :--- | :--- |
| Language & Compiler | Kotlin `2.5.0`, Compose Compiler plugin, KSP `2.3.15` |
| Android Build | AGP `9.5.3`, Gradle `9.9.4`, JDK `17` |
| Android SDK | `minSdk 33`, `compileSdk 37.2`, `targetSdk 37` |
| UI | Jetpack Compose BOM `2026.12.00`, Material 3 Expressive `1.5.0`, Graphics Shapes `1.1.0` |
| Navigation & Lifecycle | Navigation Compose `2.10.2`, Lifecycle `2.11.1`, Activity Compose `1.13.0` |
| Media | Coil `3.7.0` (compose/video/gif), Media3 `1.11.1` (ExoPlayer/Effect/Transformer) |
| Storage | Room `2.8.5` (schema v9), DataStore Preferences `1.3.0`, WorkManager `2.12.0` |
| Theming & Utilities | MaterialKolor `5.0.1`, Core KTX `1.20.0`, Coroutines `1.11.0`, ExifInterface `1.4.2` |

### Install & Build

Download the signed APK from [GitHub Releases](https://github.com/wg2038/qing-gallery/releases/latest). Android 14+ partial media access is supported, and all library indexing, viewing, editing, and curation work offline.

To build from source you need **JDK 17** and the **Android SDK 37.2** platform with matching Build-Tools. Common commands:

```bash
./gradlew :app:assembleDebug           # Debug APK
./gradlew :app:assembleOptimizedDebug  # R8-optimized, debug-signed APK
./gradlew :app:testDebugUnitTest       # JVM & Robolectric unit tests
./gradlew :app:lintDebug               # Android Lint
```

Architecture, signing setup, permissions, and detailed build notes live in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

### License

MIT. See [LICENSE](LICENSE) and [LICENSES.md](LICENSES.md).

## 简体中文

Qing Gallery 是一款面向 Android 13 及以上系统的本地图库应用，使用 Jetpack Compose、Material 3 Expressive 与 Android 37 SDK 构建。浏览本地照片和视频不依赖云端、账号或网络，也不包含任何数据追踪。

### 主要特性

- **照片时间轴**：支持带日期气泡的快速滚动、拖拽多选，以及双指捏合在 3 / 4 / 5 列之间切换；采用 GPU 快照交叉缩放，跟手顺滑且全程零黑边。
- **相册与合集**：顶部胶囊快捷入口覆盖收藏、视频、截图、地点、下载与回收站；设备相册支持置顶、隐藏及 2/3/4 列布局。
- **瞬间策展**：完全离线生成的重温卡片、年份胶囊、旅行、事件快照与收藏亮点，并在多次进入页面之间保持不重复的重温牌堆。
- **全屏浏览**：流畅查看照片、GIF、动态照片与视频，支持 EXIF 详情、离线 C2PA 来源识别、直方图、本地地点、手势缩放与共享元素转场。
- **无损编辑**：支持裁剪、拉直、光影与色彩调节、滤镜及涂鸦标注，也可使用 Media3 Transformer 剪辑并导出视频，始终不改动原文件。
- **隐私与外观**：支持 4 位数字密码与生物识别应用锁、分享时可选抹除 EXIF、壁纸动态取色、六套 MaterialKolor 预设配色以及 AMOLED 纯黑模式。
- **本地搜索与地点**：支持 SQLite FTS5 全文检索（自动降级 FTS4）、本地地点视图、可配置的回收站清理策略，以及带签名校验的应用内 GitHub 更新。

### 界面截图

界面截图见上方 [Screenshots](#screenshots)：照片、相册、瞬间、查看器与 EXIF、图片编辑、视频播放、设置、关于与更新日志。

### 技术栈

| 分类 | 版本 / 工具 |
| :--- | :--- |
| 语言与编译 | Kotlin `2.5.0`、Compose Compiler 插件、KSP `2.3.15` |
| Android 构建 | AGP `9.5.3`、Gradle `9.9.4`、JDK `17` |
| Android SDK | `minSdk 33`、`compileSdk 37.2`、`targetSdk 37` |
| UI | Jetpack Compose BOM `2026.12.00`、Material 3 Expressive `1.5.0`、Graphics Shapes `1.1.0` |
| 导航与生命周期 | Navigation Compose `2.10.2`、Lifecycle `2.11.1`、Activity Compose `1.13.0` |
| 媒体加载与播放 | Coil `3.7.0`（compose/video/gif）、Media3 `1.11.1`（ExoPlayer/Effect/Transformer） |
| 存储与后台 | Room `2.8.5`（Schema v9）、DataStore Preferences `1.3.0`、WorkManager `2.12.0` |
| 主题与基础组件 | MaterialKolor `5.0.1`、Core KTX `1.20.0`、Coroutines `1.11.0`、ExifInterface `1.4.2` |

### 下载与构建

前往 [GitHub Releases](https://github.com/wg2038/qing-gallery/releases/latest) 下载已签名 APK，支持 Android 14 及以上的部分照片授权模式；本地索引、看图、编辑与瞬间策展均可完全离线使用。

自行编译需要 **JDK 17** 以及 **Android SDK 37.2** 平台与对应 Build-Tools。常用命令：

```bash
./gradlew :app:assembleDebug           # 构建 Debug 安装包
./gradlew :app:assembleOptimizedDebug  # 构建 R8 优化、Debug 签名安装包
./gradlew :app:testDebugUnitTest       # 运行 JVM 与 Robolectric 单元测试
./gradlew :app:lintDebug               # 运行 Android Lint 静态检查
```

软件架构、签名配置、权限说明与完整构建细节见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

### 开源协议

基于 MIT 协议开源，详见 [LICENSE](LICENSE) 与 [LICENSES.md](LICENSES.md)。
