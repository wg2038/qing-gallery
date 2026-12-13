<div align="center">

<img src="docs/assets/logo.png" width="96" alt="Qing Gallery">

# Qing Gallery

**A minimalist, offline-first photo and video gallery for Android.**

[![Latest release](https://img.shields.io/github/v/release/wg2038/qing-gallery)](https://github.com/wg2038/qing-gallery/releases/latest)
[![CI](https://img.shields.io/github/actions/workflow/status/wg2038/qing-gallery/ci.yml?branch=main)](https://github.com/wg2038/qing-gallery/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
![Android 13+](https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&logoColor=white)
<br>
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3.20-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
![Jetpack Compose](https://img.shields.io/badge/Jetpack_Compose-2026.03.01-4285F4?logo=jetpackcompose&logoColor=white)
![Material 3 Expressive](https://img.shields.io/badge/M3_Expressive-1.5.0--alpha08-6750A4?logo=materialdesign&logoColor=white)

[Download APK](https://github.com/wg2038/qing-gallery/releases/latest) · [English](#english) · [简体中文](#简体中文)

</div>

## English

Qing Gallery is a local photo and video gallery for Android 13+, built with Jetpack Compose and Material 3 Expressive. All media stays on your device, with no cloud sync, accounts, or tracking.

### Features

- **Timeline & Albums**: Fast-scrubbing timeline, multi-selection, device albums, quick collections, hidden folders, and a trash bin with scheduled cleanup.
- **Full-Screen Viewer**: Smooth viewing for photos, GIFs, Motion Photos, and videos, complete with EXIF details, color histograms, and a local places view.
- **Non-Destructive Editing**: Crop, straighten, adjust light and color, apply filters, draw markup, or trim and export videos without modifying the originals.
- **Privacy & Themes**: App lock with a 4-digit PIN and biometrics, optional EXIF stripping on share, Wallpaper Dynamic Color, six built-in palettes, and an AMOLED black mode.

### Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/01-photos.jpg" width="210" alt="Photos timeline"><br>Photos</td>
    <td align="center"><img src="docs/screenshots/02-albums.jpg" width="210" alt="Albums and collections"><br>Albums</td>
    <td align="center"><img src="docs/screenshots/03-viewer-details.jpg" width="210" alt="Viewer and EXIF details"><br>Viewer & EXIF</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/04-image-editor.jpg" width="210" alt="Image editor"><br>Image Editor</td>
    <td align="center"><img src="docs/screenshots/05-video-player.jpg" width="210" alt="Video player"><br>Video Playback</td>
    <td align="center"><img src="docs/screenshots/07-settings.jpg" width="210" alt="Settings and themes"><br>Settings</td>
  </tr>
</table>

### Install & Build

Download the APK from [GitHub Releases](https://github.com/wg2038/qing-gallery/releases/latest) and install it on Android 13 or newer. Android 14+ partial photo access is also supported.

To build from source, you need JDK 17 and the Android SDK (API 36), then run `./gradlew :app:assembleDebug`. Architecture, build commands, signing setup, and permission details are documented in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

### License

MIT. See [LICENSE](LICENSE) and [LICENSES.md](LICENSES.md).

## 简体中文

Qing Gallery 是一款适用于 Android 13 及以上系统的本地图库应用，基于 Jetpack Compose 与 Material 3 Expressive 构建。所有照片和视频均保留在本地设备中，没有云同步、账号体系或任何数据追踪。

### 主要功能

- **时间轴与相册**：支持快速滑动的时间轴网格、批量多选、设备相册、快捷合集、隐藏文件夹与支持定期自动清理的回收站。
- **全屏浏览与详情**：流畅查看照片、GIF、动态照片与视频，支持查看 EXIF 参数、直方图与本地拍摄地点。
- **无损编辑**：支持图片裁剪、旋转、光影调色、滤镜与涂鸦标注，以及视频片段剪辑与导出，始终以副本保存，不修改原文件。
- **隐私与外观**：支持 4 位数字密码与生物识别应用锁、分享时抹除敏感 EXIF 元数据、壁纸动态取色、六套预设配色与 AMOLED 纯黑模式。

### 界面截图

界面截图见上方 [Screenshots](#screenshots)，依次对应照片时间轴、相册、查看器与 EXIF 详情、图片编辑器、视频播放与设置页面。

### 下载与构建

前往 [GitHub Releases](https://github.com/wg2038/qing-gallery/releases/latest) 下载 APK 即可在 Android 13 及以上设备上安装，支持 Android 14 及以上的部分照片授权模式。

如需自行编译，请准备 JDK 17 与 Android SDK（API 36），在项目根目录执行 `./gradlew :app:assembleDebug`。软件架构、完整构建命令、签名配置与权限说明见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

### 开源协议

基于 MIT 协议开源，详见 [LICENSE](LICENSE) 与 [LICENSES.md](LICENSES.md)。
