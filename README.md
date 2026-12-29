# 小小课堂 · LittleClassTV

面向横屏 Android TV 的互动课件播放器。首页、选课、订阅和下载由 Kotlin 与 Jetpack Compose 管理，播放页用 WebView 运行独立 HTML 课件。

应用 ID 为 `net.littleclass.tv`。没有订阅时，首页只显示《使用指南》。遥控、选课和订阅见应用内图解。

《使用指南》含两节示例课程。第 3 课《小小探险家》可以点读、答题。第 4 课[《新课件技术预览》](app/src/main/assets/lessons/butterfly.html)是无声的蝴蝶动画，按 ← → 切换镜头，按 ↓ 进入互动，用方向键和 OK 开关景深、视差和文字特效。

## 使用

- 上下切换课程，左右切换课件，OK 打开。返回进入顶部菜单，再按返回退出。
- 每门课程最近打开的课件默认靠左显示。到最后两课时，前面的课件会补齐这一行，按 ← 可继续回看。
- 在首页选中课件，长按 OK 标记学习完成，再次长按可取消。翻到末页仍会自动完成。
- 首页首行按 ↑ 可进入「课程市场」「课程源」和「遥控说明」。
- 默认课程源为 `https://47.100.194.111`。可添加其他 HTTPS 课程源；订阅、进度和下载只保存在本机。

## 文档

- 部署自己的课件源：把 [课件源部署手册](docs/course-source.md) 交给 Agent，即可协助完成部署。
- 制作独立 HTML 课件：[课件制作说明](tools/制作说明.md)。

## 开发

- APK 内置课件随应用源码提交。新建的服务器课件请将源码、素材和成品放在 `tools/published/<课件编号>/`，部署目录使用 `course-site/`。这两个目录都由 Git 忽略。
- 用 Android Studio 打开本仓库，安装 SDK 37.2 后运行 `app`。最低 API 为 25。
- Windows 调试构建：`.\gradlew.bat :app:assembleGithubDebug`，产物在 `app/build/outputs/apk/github/debug/`。
- 单元测试：`.\gradlew.bat :app:testGithubDebugUnitTest`。仪器测试加上 `-PisolatedTvTests`，以免覆盖日常安装包。
- 发行变体有 `github` 和 `play`。GitHub 版会检查本仓库 Release 并提示更新；Play 版不含自更新。
- 推送 `v*` tag 后，GitHub Actions 会发布 `LittleClassTV-vX.Y.Z.apk` 与对应 AAB。签名可在仓库 Secrets 中配置 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`。
