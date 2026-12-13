<p align="center"><img src="art/icon.svg" width="128" alt="XiaoWallpaper 小壁纸"></p>

<h1 align="center">XiaoWallpaper 小壁纸</h1>

<p align="center">An Android live wallpaper app that collects pictures and videos from Bing, Wallhaven, Bilibili uploaders and your own gallery into a library, and rotates them on your home screen.</p>

<p align="center">一个 Android 动态壁纸应用：把必应、Wallhaven、哔哩哔哩 UP 主和本地相册里的图片与视频收进资料库，在桌面上自动轮播。</p>

## Features 功能

- **Wallpaper sources**
  - Bing daily wallpapers (China, US and other markets)
  - Wallhaven keyword search or this month's top list
  - Videos from Bilibili uploaders, filterable by tag, with higher quality after QR-code login
  - The device gallery and folders you pick
- **Auto-update**: checks enabled sources on a schedule and adds new items that match your filter.
- **Still and video wallpapers**: videos can loop, hold the last frame, crossfade, or play back and forth.
- **Rotation**
  - Switches on an interval or every time the screen turns off, in random, added or published order.
  - Follows the screen orientation, switching between landscape and portrait wallpapers as you rotate.
  - Double-tap the home screen or use the quick settings tile to skip to the next one.
- **Library**: filter by orientation, duration, source and tag; exclude, include or delete in bulk; save to the system gallery.
- **Quick settings tiles**: "Next wallpaper" and "Keep screen on".

<!-- 中文 -->

- **多种壁纸源**
  - 必应每日壁纸（中国、美国等区域）
  - Wallhaven 关键词搜索或本月热门
  - 哔哩哔哩 UP 主的视频投稿，可按标签筛选，扫码登录后可下载更高画质
  - 设备相册与指定文件夹
- **自动更新**：定时检查已启用的壁纸源，符合筛选条件的新内容自动加入资料库。
- **静态与视频壁纸**：视频可选直接循环、播完定格、淡入淡出或倒放衔接。
- **轮播**
  - 按间隔或每次熄屏切换，顺序可选随机、添加时间或发布时间。
  - 横竖屏自适应：转屏时自动在横屏与竖屏壁纸之间切换。
  - 双击桌面或快捷设置磁贴「更换壁纸」切到下一张。
- **资料库管理**：按方向、时长、来源、标签筛选，多选批量排除出轮播、加入轮播或删除，保存到系统相册。
- **快捷设置磁贴**：「更换壁纸」与「保持亮屏」。

## Install 安装

Download the latest APK from [Releases](https://github.com/yakamoz423/XiaoWallpaper/releases); Android 10 or later is required. After installing, tap "设为壁纸" (Set as wallpaper) in the app.

在 [Releases](https://github.com/yakamoz423/XiaoWallpaper/releases) 下载最新的 APK 安装，需要 Android 10 及以上。安装后在应用里点「设为壁纸」。

## Build 构建

Requires JDK 17.

需要 JDK 17。

```bash
./gradlew :app:assembleDebug
```

### Signing 签名

Put a `keystore.properties` (ignored by git) in the project root to sign with your own key; both debug and release builds use it. Without it, debug builds use the default debug key and release builds are unsigned.

在项目根目录放一个 `keystore.properties`（已被 git 忽略）即可用自己的密钥签名，debug 与 release 构建都会使用它；没有这个文件时 debug 使用默认调试密钥，release 产出未签名 APK。

```properties
storeFile=/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

### Release 发布

GitHub Actions builds a release APK on every push to `main` and uploads it as a build artifact. To publish a new version:

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts` and commit.
2. Push a tag matching `versionName`, e.g. `git tag v1.0.1 && git push origin v1.0.1`.

The pipeline creates a GitHub Release with the APK attached. The signing key comes from the repository secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD`.

GitHub Actions 会在每次推送到 `main` 时构建 release APK 并上传为构建产物。发布新版本时：

1. 修改 `app/build.gradle.kts` 中的 `versionCode` 和 `versionName`，提交。
2. 推送与 `versionName` 一致的标签，例如 `git tag v1.0.1 && git push origin v1.0.1`。

流水线会自动创建 GitHub Release 并附上 APK。签名密钥来自仓库的 `KEYSTORE_BASE64` 与 `KEYSTORE_PASSWORD` 两个 Secrets。

## Disclaimer 声明

This app only browses and rotates wallpapers. The pictures and videos from each source belong to their creators and platforms; please use them for personal purposes only.

本应用只是壁纸内容的浏览与轮播工具，各壁纸源中图片与视频的版权归原作者及平台所有，请仅用于个人用途。

## License 许可证

[MIT](LICENSE.txt)
