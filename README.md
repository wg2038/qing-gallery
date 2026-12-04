# Qing Gallery (晴相册)

A modern, privacy-first local Android gallery designed in the visual spirit of **Google Photos** and **Material 3 Expressive (M3E)**, engineered from scratch in Jetpack Compose for Android 13+ (`minSdk = 33`, `compileSdk = 36`, `targetSdk = 36`).

---

## Core Architecture & Design Principles

- **Clean MVI + Modular Layers**: Unidirectional `UiState / UiIntent / UiEffect` flows across focused packages (`core/`, `domain/`, `data/`, `ui/`).
- **Zero `MANAGE_EXTERNAL_STORAGE`**:
  - Read-only indexing over `MediaStore.Images` & `MediaStore.Video` (`READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED`, optional `ACCESS_MEDIA_LOCATION`).
  - Deletions, Trash, Favorites, and Locked Vault moves always go through Android 13+ system confirmations (`createTrashRequest`, `createDeleteRequest`, `createFavoriteRequest`).
  - All exports write via `MediaStore` (`IS_PENDING`) to `Pictures/QingGallery` and `Movies/QingGallery`.
- **100% On-Device AI & Spatial Indexing**: Photos and face vectors never leave the device; Locked Folder contents remain physically encrypted in `filesDir/locked_vault/` and completely invisible to timelines, searches, maps, OCR, and face indexing.

---

## Implemented Feature Matrix

### 1. Media Kernel & Gallery Experience
- **Expressive Timeline & Gestures**: Sticky date grouping, 3/4/5-column pinch-to-zoom grid transitions, drag-to-select, fast scroller, and local **Memories** stories.
- **Custom Virtual Albums**: Room-backed `AlbumEntity` + `AlbumMediaCrossRef` with M3E `RoundedPolygonShape` custom covers (Rounded Rect, Soft Circle, Clover, Diamond, Star), pinning, and sorting.
- **Trash Retention**: `TrashCleanupWorker` automatically flags and empties expired items past user-configured retention windows (default 30 days).
- **Motion Photos, RAW & Deep Zoom**: JPEG-tail MP4 container sniffer & long-press micro-video playback/export, RAW preview decoding, and `BitmapRegionDecoder` viewport tiling for ultra-high-res images.
- **Photo Stacks**: Perceptual dHash + timestamp similarity collapsing with filmstrip keeper picker.
- **Viewer Utilities**: EXIF inspection & GPS lookup, toggleable EXIF stripping before sharing, clipboard copy, Android `PrintHelper`, Wallpaper setter, and M3E `CrashRecoveryActivity` fallback process (`:crash`).

### 2. Privacy Lock & Encrypted Locked Folder
- **App Lock**: Decoupled authentication via `androidx.biometric` and salted PBKDF2-HMAC-SHA256 4–6 digit PINs, configurable background timeout (`Immediately`, `20s`, `1m`, `5m`), and automatic `FLAG_SECURE` screenshot/recents protection.
- **AES-256-GCM Chunked Locked Folder**: Android Keystore–backed AES-256-GCM 64 KiB streaming chunk cipher storing media + encrypted thumbnails in `filesDir/locked_vault/`, including seekable encrypted Media3 playback via custom `VaultVideoDataSource`, restore to MediaStore, or permanent destruction.

### 3. Photo Places Footprint & Offline City Clustering
- **Background Reverse Geocoding (`ReverseGeocodeWorker`)**: Extracts EXIF GPS and MP4 ISO-6709 coordinates (`Iso6709LocationParser`), caches `0.01°` coordinate buckets, and queries Android 13+ async `Geocoder.getFromLocation` while updating SQLite FTS triggers for instant city search.
- **Interactive Footprint Map (`ui/map/`)**: `osmdroid` map with tile caching in `cacheDir/osmdroid/tiles`, switchable Standard / Terrain / Dark-contrast tile styles, zoom-adaptive spatial cluster bubbles, offline tile switch, and local City Places grid fallback.

### 4. Creative & Cleanup Toolbox
- **Photo Editor (`ui/editor/`)**: Free / preset aspect cropping, 90° rotation, horizontal flip, straightening with corner-safe zoom compensation, 7 tonal adjustments + 8 `ColorMatrix` presets, hold-to-compare original, brush/highlighter/rectangle/arrow markup, and privacy mosaic pixelation brush.
- **Video Studio (`ui/video/`)**: Double-handle `RangeSlider` clipping, mute audio track toggle, hardware-accelerated `Media3 Transformer` MP4 export, and precise single-frame JPEG extraction.
- **Collage Maker (`ui/collage/`)**: Multi-layout templates for 2–9 photos, aspect ratios, spacing, corner radius, background swatches, and tap-to-swap slots.
- **Long Stitch (`ui/stitch/`)**: Seamless vertical & horizontal stitching with dynamic max-dimension OOM guard, reordering, gap spacing, and divider color controls.
- **Duplicate & Similar Cleaner (`ui/cleaner/`)**: dHash similarity grouping combined with discrete Laplacian focus sharpness & resolution ranking, showing live reclaimable storage and one-tap system Trash cleanup.

### 5. 100% Local Chinese-First AI Engine
- **Chinese OCR + Document Archiving**: `com.google.mlkit:text-recognition-chinese` background indexing (`AiIndexingWorker`), substring-friendly Chinese text search, in-viewer copyable OCR card, and rule-based sorting (`Bills & Receipts`, `Invoices`, `Couriers`, `IDs`, `Chat Screenshots`, `Notes/PPT`).
- **Face Detection & Clustering (`ui/people/`)**: `com.google.mlkit:face-detection` 5-point landmarks (`Viewer` vs `Subject` perspective mapped cleanly to ArcFace canonical `112×112` via analytical Umeyama similarity transform), `onnxruntime-android` running `w600k_mbf.onnx` (MobileFaceNet) embeddings, Chinese Whispers clustering with locked manual labels/merges/renames, multi-mirror SHA-256 verified downloader + offline `.onnx` import.
- **Vault Privacy Isolation**: Moving photos into Locked Folder purges all OCR texts, face vectors, and cropped face thumbnails; background indexing respects battery/charging constraints and hidden folders.

### 6. Backup & Polish
- Pure-Kotlin JSON configuration export & import (strictly excluding PINs, salts, biometrics, and Vault keys), bilingual English / Simplified Chinese (`values-zh-rCN`), predictive back, Dark / Dynamic / AMOLED themes, and ProGuard/R8 release shrink rules.

---

## Build & Verification

```bash
./gradlew lintDebug testDebugUnitTest compileDebugKotlin assembleDebug
./gradlew assembleRelease
```

Tested under JDK 17 with JUnit 4 + Robolectric (Room schema migration tests `1 -> 2 -> 3 -> 4`, domain math, OCR classifier, clustering, and JSON config codec suites).
