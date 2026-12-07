# PhotoSweep · 相册整理

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

**滑一滑，把几千张照片整理干净。**

PhotoSweep 是一款完全离线的 Android 相册整理工具。它把「整理相册」这件事变成一张待办清单：每个整理任务对应一个相册，你有空就刷几张，右滑保留、左滑删除，进度自动记住，随时接着来。

> 本项目基于 [loopotto/CleanSweep](https://github.com/loopotto/CleanSweep)（GPL-3.0）二次开发，详见文末[开源协议与上游归属](#开源协议与上游归属)。

---

## 核心特性

### 待办清单式的多任务整理

不再是一次性刷完几千张的疲惫长跑。每个相册建一个任务，列表里清楚显示「已处理 x / n」和上次整理时间，进度自动持久化，杀进程、重启手机都不会丢。想整理哪个相册就点哪个。

### 8 种排序方式

按拍摄时间、修改时间、文件名、文件大小，各支持正反两个方向，共 8 种排序。整理旅行照片按时间、清理截图按文件名、找出占空间的大文件按大小，都能对应上。

### 滑动与底部快捷相册一键移入

- **右滑保留，左滑删除**，手滑了随时撤销上一步。
- 底部快捷栏放着你常用的目标相册，点一下图标就能把当前这张直接移进去，不用退出再找路径。
- 还可随时「跳过此项」，把犹豫的照片留到以后再决定。

### 外部增删动态同步 + `新` 角标

你在系统图库或其他 App 里新增、删除、重命名了照片，回到 PhotoSweep 会自动感知并同步队列，不需要手动刷新。新出现的媒体会打上 `新` 角标，一眼就能看出哪些是刚进来的。

### 队列搜索与进度直跳

整理到一半突然想找某个文件名、某个相册或某一天拍的照片？打开「搜索与跳转」，输入关键词即时过滤，也可以直接输入序号跳到第 N 张。不会再为了找一张照片从头翻。

### 双模式安全回收站

删除不等于永久消失。你可以选择照片的去向：

| 模式 | 说明 |
|:--|:--|
| **应用内回收站（推荐）** | 照片移入 App 自己的回收站，保留 30 天后自动清理，期间可随时还原。 |
| **Android 系统回收站** | 走系统 MediaStore 的 trash 机制，由系统负责保留与清理。 |
| **直接彻底删除** | 跳过回收站立即删除，适合清理确认无误的废片。 |

### 全量中文 UI

所有界面文案、设置项、提示语、错误信息均为简体中文，设置页内还支持关键词搜索，不必翻半天菜单。

### 完全离线

没有任何网络请求，不收集任何数据，不上传任何照片。所有处理都在你的设备上完成。

---

## 安装与权限

### 环境要求

- Android 10（API 29）或更高
- 推荐 Android 11+，以使用「所有文件访问权限」带来的零弹窗整理体验

### 安装

从 [Releases](https://github.com/AsCrovo/PhotoSweep/releases) 页面下载最新的 `photosweep-vX.Y.Z-release.apk`，直接在设备上安装即可。

### 必须授予「所有文件访问权限」

这是本应用**唯一必需**的核心权限：

> 设置 → 应用 → PhotoSweep → 权限 → 所有文件访问权限 → 允许

**为什么需要它？** Android 的 MediaStore 接口无法可靠地完成跨目录的移动、重命名和删除；如果只申请媒体读取权限，每次整理都要被系统授权弹窗打断一次，几千张照片就是几千次弹窗。授予所有文件访问权限后，整理过程完全无弹窗，移动和删除都是一步到位。

如果不授予该权限，应用会在引导页明确提示并停留在该步骤，不会带着残缺的功能继续运行。

---

## 从源码构建

### 依赖

- JDK 17（构建脚本固定使用 `jvmToolchain(17)`）
- Android SDK，`compileSdk = 36`
- 首次构建需联网下载 Gradle 与依赖

### 配置 SDK 路径

在项目根目录创建 `local.properties`（该文件**不会被提交**）：

```properties
sdk.dir=D\:\\path\\to\\your\\android-sdk
```

### 构建 Debug 包

```bash
./gradlew.bat assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

### 配置 Release 签名

Release 签名信息**全部来自本地未跟踪文件**，仓库内不存在任何密钥。请在 `local.properties` 中追加以下四项（与 `sdk.dir` 并列，不要覆盖它）：

```properties
PHOTOSWEEP_RELEASE_STORE_FILE=photosweep-release.jks
PHOTOSWEEP_RELEASE_STORE_PASSWORD=你的密钥库密码
PHOTOSWEEP_RELEASE_KEY_ALIAS=photosweep
PHOTOSWEEP_RELEASE_KEY_PASSWORD=你的密钥密码
```

其中 `PHOTOSWEEP_RELEASE_STORE_FILE` 为相对于项目根目录的 keystore 路径。四个字段也可以改用 Gradle 属性（`-PPHOTOSWEEP_RELEASE_...`）或同名环境变量提供。

生成一份自签名密钥库：

```bash
keytool -genkeypair -v \
  -keystore photosweep-release.jks \
  -alias photosweep \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=PhotoSweep, OU=Personal, O=AsCrovo, L=Beijing, S=Beijing, C=CN"
```

> **四个字段只要缺任意一个，`release` 签名配置就不会被创建**，构建会产出一个未签名的 Release APK，而 Debug 构建完全不受影响。这是刻意设计：CI 或没有密钥的同学也能正常编译。

### 构建 Release 包

```bash
./gradlew.bat assembleRelease
```

产物：`app/build/outputs/apk/release/photosweep-v1.0.0-release.apk`

Release 构建默认开启 **R8 代码混淆 + 资源压缩**（`isMinifyEnabled = true`、`isShrinkResources = true`）。

### 提交前请确认

```bash
git ls-files | findstr /i "jks keystore"     # 应为空
```

`local.properties`、`*.jks`、`*.keystore`、`keystore.properties` 均已在 `.gitignore` 中排除。

---

## 技术栈

- **语言**：Kotlin
- **UI**：Jetpack Compose + Material 3
- **依赖注入**：Hilt（含 `HiltWorkerFactory` 接入 WorkManager）
- **数据库**：Room
- **图片加载**：Coil（含视频帧解码）
- **媒体播放**：Media3 / ExoPlayer
- **偏好存储**：DataStore Preferences
- **后台任务**：WorkManager

### 关于 R8 混淆

Release 包经过完整混淆与压缩（APK 体积约 11.5 MB，Debug 包约 79.6 MB）。混淆规则中特别保留了 WorkManager 反射实例化所需的构造器与 Hilt 生成的工厂类，否则会出现 `NoSuchMethodException` 导致后台索引任务静默失败。

---

## 开源协议与上游归属

本项目基于 **[loopotto/CleanSweep](https://github.com/loopotto/CleanSweep)** 二次开发，上游项目同样以 **GNU General Public License v3.0** 授权。

PhotoSweep 在原项目基础上做了以下方向的重构：

- 移除了重复照片扫描相关功能
- 将「一次刷完」的单次会话改为**可持久化的多任务待办清单**
- 新增 8 种排序、队列搜索与进度直跳、外部增删动态同步与 `新` 角标、双模式回收站
- 完成全量简体中文本地化

依据 GPL-3.0 的要求，本项目同样以 **GPL-3.0** 发布，完整许可证文本见 [LICENSE](LICENSE)。原始版权声明（Copyright © 2025 LoopOtto）已在源文件头部保留。任何基于本项目的衍生作品也必须以 GPL-3.0 开源。

---

## 许可证

```
Copyright (C) 2025 LoopOtto
Copyright (C) 2026 AsCrovo (modifications)

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.
```

完整文本参见 [LICENSE](LICENSE)。
