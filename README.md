<div align="center">

<img src="docs/assets/logo.png" width="96" alt="Qing Gallery logo">

# Qing Gallery

**A minimalist, offline-first photo and video gallery for Android.**

[![Latest release](https://img.shields.io/github/v/release/wg2038/qing-gallery)](https://github.com/wg2038/qing-gallery/releases/latest)
[![CI](https://img.shields.io/github/actions/workflow/status/wg2038/qing-gallery/ci.yml?branch=main)](https://github.com/wg2038/qing-gallery/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
![Android 13+](https://img.shields.io/badge/Android-13%2B-3DDC84)

### [Download the latest release](https://github.com/wg2038/qing-gallery/releases/latest)

<img src="docs/screenshots/01-photos.jpg" width="300" alt="Timeline grid with fast scrubbing">

</div>

[English](#english) | [简体中文](#简体中文)

Qing Gallery (`io.github.wg2038.qinggallery`) is a local gallery built with Jetpack Compose and Material 3 Expressive. It focuses on fast media browsing, non-destructive photo and video editing, and privacy-respecting storage access — no cloud sync, no analytics, no social features.

- **Offline and private.** Photos and videos never leave the device. No account, no tracking.
- **Non-destructive editing.** Edits are exported as new files; originals stay untouched.
- **Quiet by design.** Monet dynamic color, six palettes, and an AMOLED black theme, around a lean feature set.

---

## English

[Features](#features) · [Screenshots](#screenshots) · [Install](#install) · [Build](#build) · [Architecture](#architecture) · [Permissions](#permissions) · [License](#license)

### Features

- Timeline grid with fast scrubbing, multi-selection, albums, quick collections, hidden folders, and a trash with retention cleanup
- Full-screen viewer for photos, GIFs, Motion Photos, and video, with EXIF details and a local places map
- Image editor: crop, straighten, tone/color adjustments, filters, and markup
- Video editor: trim, preview, and export with Media3 Transformer
- Local full-text search (FTS5, falling back to FTS4)
- App lock with a 4-digit PIN and biometrics, privacy-safe EXIF stripping on export, and set-as-wallpaper

### Screenshots

<table>
<tr><td align="center"><img src="docs/screenshots/02-albums.jpg" alt="Albums" width="220"><br>Albums</td><td align="center"><img src="docs/screenshots/03-viewer-details.jpg" alt="Viewer and EXIF details" width="220"><br>Viewer and EXIF details</td><td align="center"><img src="docs/screenshots/04-image-editor.jpg" alt="Image editor" width="220"><br>Image editor</td></tr>
<tr><td align="center"><img src="docs/screenshots/05-video-player.jpg" alt="Video playback" width="220"><br>Video playback</td><td align="center"><img src="docs/screenshots/07-settings.jpg" alt="Settings" width="220"><br>Settings</td><td align="center"><img src="docs/screenshots/08-about.jpg" alt="About" width="220"><br>About</td></tr>
</table>

### Install

Download the APK from the [latest release](https://github.com/wg2038/qing-gallery/releases/latest) and install it on Android 13 or newer. On first launch, grant photo and video access; Android 14 partial access is supported if you prefer to share only selected items.

### Build

You need JDK 17 and the Android SDK with the Android 16 (API 36) platform. Point `ANDROID_HOME` at your SDK, or set `sdk.dir` in a local `local.properties` (not tracked by Git).

```bash
./gradlew :app:assembleDebug        # debug APK (applicationId suffix .debug)
./gradlew :app:assembleOptimizedDebug  # R8-optimized, debug-signed, for profiling
./gradlew :app:testDebugUnitTest    # JVM and Robolectric unit tests
./gradlew :app:lintDebug            # lint
```

`:app:assembleRelease` produces an unsigned APK by default. To sign, create a root `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) or set the `QING_KEYSTORE_*` / `QING_KEY_*` environment variables in CI — see [Architecture, toolchain, and permissions](docs/ARCHITECTURE.md#release-signing-configuration). Always reuse the same keystore across releases: in-app updates verify the signing certificate.

### Architecture

Single-activity, layered architecture: Clean Architecture boundaries, MVI state management in the UI layer, and a manual dependency container (`QingGalleryApp` / `AppContainer`) for fast startup. MediaStore metadata is indexed locally in Room (schema v7), with an FTS5 search table that falls back to FTS4; PINs are stored salted and hashed (PBKDF2-HMAC-SHA256) outside Android backup, and crashes are isolated in a dedicated `:crash` process. The full module tree, toolchain and dependency versions, and build details are in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#software-architecture).

### Permissions

Required: `READ_MEDIA_IMAGES` and `READ_MEDIA_VIDEO`. Optional: `READ_MEDIA_VISUAL_USER_SELECTED` (Android 14+ partial access), `ACCESS_MEDIA_LOCATION` (local places view), `MANAGE_MEDIA` (trash and delete without repeated system dialogs), `SET_WALLPAPER`, and `INTERNET` — used only for system geocoding and checking GitHub Releases for updates, never to upload media. The full permission table is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#permissions).

### A note from the developer

The first sketch of Qing Gallery dates back to last December. I wanted a truly minimalist, offline gallery and tried to build one myself, but the early prototypes fell short in both performance and polish, so the project sat on the shelf. This month, with modern agent-based workflows making a rebuild practical, I spent a week rebuilding it from the ground up around Material 3 Expressive.

Features stay intentionally lean: experiments such as OCR, on-device ONNX recognition, and collages were removed along the way, because they did not belong in a quiet gallery. Search is still a weak spot — no approach feels right yet — so its button may eventually play a smaller role. The app will keep growing slowly, but it should stay light.

cicada, 2026.12.12

### License

MIT — see [LICENSE](LICENSE) and [LICENSES.md](LICENSES.md) for third-party notices.

---

## 简体中文

[功能](#功能) · [界面截图](#界面截图) · [安装](#安装) · [构建](#构建) · [架构](#架构) · [权限](#权限) · [许可证](#许可证)

### 功能

- 时间轴网格，支持快速滚动、多选、相册、快捷合集、隐藏文件夹与带保留期清理的回收站
- 全屏查看照片、GIF、动态照片与视频，含 EXIF 详情与本地地点地图
- 图片编辑：裁剪、拉直、光影/色彩调节、滤镜、涂鸦马赛克
- 视频编辑：剪辑、预览，并通过 Media3 Transformer 导出
- 本地全文搜索（FTS5，不支持时自动降级 FTS4）
- 应用锁（4 位 PIN + 生物识别）、导出时擦除隐私 EXIF、设为壁纸

### 界面截图

截图见上方 [Screenshots](#screenshots)（时间轴、相册、查看器、图片编辑器、视频播放、设置与关于）。

### 安装

从[最新发布](https://github.com/wg2038/qing-gallery/releases/latest)下载 APK，安装于 Android 13 及以上系统。首次启动时授予照片与视频访问权限；如只想授权部分媒体，可使用 Android 14 的部分访问模式。

### 构建

需要 JDK 17 以及包含 Android 16（API 36）平台的 Android SDK。通过 `ANDROID_HOME` 指向 SDK，或在本地 `local.properties`（不纳入 Git 追踪）中设置 `sdk.dir`。

```bash
./gradlew :app:assembleDebug        # 调试包（包名带 .debug 后缀）
./gradlew :app:assembleOptimizedDebug  # R8 优化、调试签名，供性能分析
./gradlew :app:testDebugUnitTest    # JVM 与 Robolectric 单元测试
./gradlew :app:lintDebug            # Lint 检查
```

`:app:assembleRelease` 默认输出未签名包。签名方式：在根目录创建 `keystore.properties`（`storeFile`、`storePassword`、`keyAlias`、`keyPassword`），或在 CI 中设置 `QING_KEYSTORE_*` / `QING_KEY_*` 环境变量，详见[架构、工具链与权限](docs/ARCHITECTURE.md#release-签名配置)。各版本必须沿用同一签名密钥：应用内更新会校验签名证书。

### 架构

单 Activity 分层架构：Clean Architecture 边界、UI 层 MVI 状态管理，以及手动轻量依赖容器（`QingGalleryApp` / `AppContainer`），兼顾启动速度与透明性。MediaStore 元数据用 Room 本地索引（Schema v7），FTS5 搜索表在不支持时降级 FTS4；PIN 加盐哈希（PBKDF2-HMAC-SHA256）后隔离存储、不参与系统备份；崩溃由独立 `:crash` 进程承接。完整模块树、工具链与依赖版本、构建细节见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#软件架构)。

### 权限

必需：`READ_MEDIA_IMAGES`、`READ_MEDIA_VIDEO`。可选：`READ_MEDIA_VISUAL_USER_SELECTED`（Android 14+ 部分访问）、`ACCESS_MEDIA_LOCATION`（本地地点视图）、`MANAGE_MEDIA`（免重复系统确认地移入回收站/删除）、`SET_WALLPAPER`，以及 `INTERNET`——仅用于系统地理编码与检查 GitHub Release 更新，绝不上传媒体。完整权限表见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#权限使用说明)。

### 开发者寄语

这款应用最初的念头可以追溯到去年十二月：我想找一款真正极简的离线图库，便试着自己做，但早期版本在流畅度和观感上都差强人意，只能暂时搁置。直到这个月，Agent 工作流让重新打磨变得可行，我用了整整一周从零重建它，并全面拥抱 Material 3 Expressive。

功能保持刻意克制：OCR、本地 ONNX 识别、拼图等试验最终都被删去，因为它们不属于一款安静的图库；未来它会慢慢生长，但不应走向臃肿。「搜索」目前仍是短板——还没有找到称手的思路，之后可能会淡化它的存在感。

开发者 cicada，2026.12.12

### 许可证

MIT——见 [LICENSE](LICENSE) 与 [LICENSES.md](LICENSES.md)。
