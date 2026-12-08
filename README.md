# 音掘 YinJue

一个偏「下载 + 本地管理」的 Android 音乐 App，原生 Kotlin 实现。

- **最小系统**：Android 8.1（API 27）
- **体积**：Release APK 约 3.5 MB
- **核心功能**：搜索歌曲 → 在线播放 → 下载音频与 LRC 歌词 → 本地曲库管理与批量删除
- **不需要存储权限**（文件存放在 App 专属目录）

## 快速开始

```bash
# 用 Android Studio 打开根目录直接 Run，或命令行：
./gradlew :app:assembleDebug
```

## 文档

- 📍 **[工程地图指引](docs/地图指引.md)** —— 改代码前请先看这个
- 🔁 CI/CD：`.github/workflows/android.yml`（测试 → lint → 签名构建 → 打标签自动发版）

## 技术栈

Kotlin · XML ViewBinding · MVVM · OkHttp + Gson · Coil · Media3 (ExoPlayer) · Coroutines + StateFlow

## 声明

音乐解析接口来自第三方公开服务，仅用于学习与技术验证。请勿用于任何商业用途，并遵守相关平台的服务条款与著作权规定。
