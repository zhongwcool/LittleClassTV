# 小小课堂 · LittleClassTV

面向横屏 Android TV 的互动课件播放器。主界面、选课、进度和下载由 Kotlin 与 Jetpack Compose 管理。播放页使用 Android WebView 运行现有的独立 HTML 课件。使用 Compose for TV 的 Material 组件，构建版本与同目录的 AceShareTV 对齐。

## 2.0.0 本机订阅

应用显示名为“小小课堂”。项目目录和 Gradle 工程均为 LittleClassTV。常规版应用 ID、命名空间和 Kotlin 包名均为 `net.littleclass.tv`。本地预览版的应用 ID 为 `net.littleclass.tv.localpreview`。内置三课归入默认订阅《童话英语启蒙》。

应用 ID 已变更。Android 会将新旧版本作为两个独立应用安装，旧版的本地订阅、下载和进度不会自动转移。请在需要保留这些数据时保留旧版。

在首页上下切换课程行，左右切换课件，OK 打开。返回进入顶部菜单，再按返回退出。首行按 ↑ 可选「课程市场」「服务器」和「遥控说明」。在市场按 ↑ 进入学科筛选，按 OK 查看目录、订阅或取消。取消需再确认，仅移除首页课程行。进度和已下载文件仍保留在设备上。

## 内置课件

《小兔皮普的四季野餐》30 页均使用 16∶9 画布。封面与结束页共用补绘后的全幅插画，四季点读卡片保持原有比例。

只维护三期童话课件。

遥控器焦点使用描边。图片整块可点读时，选中状态会高亮图内的喇叭。单词气泡与星星共用中心坐标，点读时通过亮度变化提示播放。电视适配层也对旧模板中的位置动画做了兼容。

童话版第一课采用 16∶9 全幅插画，重设了六处地点的星星、点读区和环境动画。另外两期保留原画幅。详见 [课件制作说明](tools/制作说明.md)。

## 直接上课

安装后选择屏幕下方的课件卡片，按 OK 打开。内置三期，共 122 页，插画与四套英语朗读都在安装包内。请将 APK 和源码作为含私人课件的文件保管。

| 按键 | 正常授课 | 互动及菜单 |
| --- | --- | --- |
| ← → | 上一步、下一步 | 移动选框，调节课件音量 |
| OK | 封面开始，普通页重听，结束页重新开始 | 点读或确认 |
| ↑ | 展开授课工具 | 向上选择 |
| ↓ | 进入互动 | 向下选择 |
| 返回 | 回到选课页 | 退出当前层 |
| 音量键 | 调节系统音量 | 调节系统音量 |

只需反复按 → 即可讲完整节课。长按翻页键时只前进一步。听音题按 ↓ 可选择答案，按 → 可直接揭晓。按 ↑ 可以打开目录，跳过剩余题目，选择发音、音量、转场、练习题数，或切换已下载的相邻课件。

同一台电视按课件记住页码，结束页下次从封面开始。内置课程共用音量和发音。电视端保留了原课件音量映射，支持增强时 50% 对应原声，100% 对应两倍增益。不同网站课件单独保存设置。断网时，可从内置课程和已缓存的站点列表进入课件。

## 连接自己的服务器

1. 首页首行按 ↑，选择「服务器」→「设置地址」，输入发布课程的 HTTPS 站点根地址，可含端口。证书需受电视信任。应用没有预设外部站点。
2. 在「课程市场」打开课程详情，选择「订阅课程」。目录和订阅记录仅保存在这台电视，不需要账号。课件按顺序自动下载，下载完成后可离线使用，封面存入本机图片缓存。请留意可用存储空间。
3. 应用启动和「服务器」→「同步列表」都会刷新站点课程。新增课件和版本变化的文件会自动下载。旧站点无版本号时，可在已订阅课程详情选择「更新课件」。下载失败保留可用副本。服务器列表中消失的已下载课程标为「仅本机」，取消订阅后不再展示。

使用 dummy 的公开只读接口 `GET /api/courses` 和 `GET /api/courses/{课程编号}/lessons/{课件编号}`。站点需允许匿名读取。市场目录上限 8 MiB，图床单图 1 MiB，单课上传 20 MiB，电视允许额外的播放控件注入空间。支持现有同框架独立 HTML，课程主题可自定义。合集和通用网页不在支持范围内。

课件下载后在隔离的本地来源打开，禁止页面联网和读取本机文件，没有开放 Android JavaScript 接口。可使用课件内嵌的播放器和服务器随页面注入的可验证更新。切换服务器后只展示最近一次成功同步的站点。缓存保存在应用内部，卸载或清除应用数据会清除进度和已下载的副本。

## 开发与验证

- 在 Android Studio 打开项目根目录，使用自带的 JBR，安装 SDK 37 后运行 app。最低 Android API 为 25，建议配合近期版本的系统 WebView。旧电视是否支持课件使用的 CSS 容器单位和 Web Audio，需要实机测试。
- 应用有 `github` 和 `play` 两个发行变体。GitHub 版会在启动时读取本仓库最新 Release，按 `versionName` 比较版本；发现更新后提示下载 `LittleClassTV-` 开头的 APK 并安装。Play 版不含自更新，也不申请安装未知应用权限。
- Windows 构建命令为 `.\gradlew.bat :app:assembleGithubDebug`。安装文件位于 `app/build/outputs/apk/github/debug/app-github-debug.apk`。调试版供内部体验。正式分发可在仓库 Secrets 中配置 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`；未配置时 Release 包会使用调试签名，便于安装验证。
- 推送 `v*` tag 后，GitHub Actions 会按 tag 写入 `versionName` 和 `versionCode`（例如 `v2.0.1` 对应 `2.0.1` / `20001`），编译 GitHub Release APK 与 Play AAB，并发布到本仓库 Release：`LittleClassTV-vX.Y.Z.apk`、`LittleClassTV-vX.Y.Z.aab`。本地也可运行 `.\gradlew.bat :app:assembleGithubRelease :app:bundlePlayRelease -PVERSION_NAME=2.0.0 -PVERSION_CODE=20000`。
- 单元测试运行 `.\gradlew.bat :app:testGithubDebugUnitTest`。在专用模拟器上运行 `.\gradlew.bat -PisolatedTvTests :app:connectedGithubDebugAndroidTest` 验证三期课件与遥控器操作。该参数为测试包使用独立应用 ID，保留课堂进度，并跳过启动时的版本检查。也可用相同参数运行 `:app:assembleGithubDebug :app:assembleGithubDebugAndroidTest`，在独立测试设备安装两份测试 APK 后执行 `adb shell am instrument -w net.littleclass.tv.verification.test/androidx.test.runner.AndroidJUnitRunner`。
- `app/src/main/assets/lessons` 仅存放 `story0.html`、`story1.html` 和 `story2.html`。单元测试会核对目录内文件与课程列表完全一致。图片资源在 `res/drawable-nodpi`。原有网页工程、播放器目录及 AceShareTV 均无需修改。
- `LessonView.kt` 在加载时适配当前模板，`assets/tv/remote.js` 与 `remote.css` 处理电视操作。若未来更换课件生成器，请保留播放器接口和关键控件，并运行仪器测试验证目录、重听、互动、恢复页码及 CSS 布局。
