# 小小课堂 · LittleClassTV

面向横屏 Android TV 的互动课件播放器。主界面、选课、进度和下载由 Kotlin 与 Jetpack Compose 管理。播放页使用 Android WebView 运行现有的独立 HTML 课件。使用 Compose for TV 的 Material 组件，构建版本与同目录的 AceShareTV 对齐。

## 本机订阅

应用显示名为“小小课堂”。项目目录和 Gradle 工程均为 LittleClassTV。Debug 和 Release 沿用同一个应用 ID `net.littleclass.tv` 和紫色图标。《使用指南》随应用安装，始终排在所有订阅课程之后。没有订阅时，首页只显示《使用指南》。

应用 ID 已变更。Android 会将新旧版本作为两个独立应用安装，旧版的本地订阅、下载和进度不会自动转移。请在需要保留这些数据时保留旧版。

在首页上下切换课程行，左右切换课件，OK 打开。返回进入顶部菜单，再按返回退出。首行按 ↑ 可选「课程市场」「课程源」和「遥控说明」。在市场按 ↑ 进入学科筛选，按 OK 查看目录、订阅或取消。取消需再确认，仅移除首页课程行。进度和已下载文件仍保留在设备上。

## 内置课件

从顶部菜单选择「遥控说明」，会回到「我的课程」并选中《使用指南》的第一课。左右切换课件，按 OK 打开。三个课件随应用安装，均可离线使用。

1. 《遥控器使用》用 3 张实际界面截图演示如何打开示例课、翻页、重听和点读。
2. 《课程订阅》用 3 张实际界面截图演示如何进入课程市场、选课和确认订阅。
3. 《示例课 · 小小英语探险家》是完整的 44 页互动课件，包含原有插画和英语朗读。请妥善保管含该课件的安装包和源码。

图解中按 OK 或 → 前进，← 后退，返回键回到选课页。按 ↑ 可以打开目录或切换课件。升级后旧版 6 页图解从第一页重新开始，示例课和订阅课件各自保留进度。

## 示例课与订阅课件的遥控操作

| 按键 | 正常授课 | 互动及菜单 |
| --- | --- | --- |
| ← → | 上一步、下一步 | 移动选框，调节课件音量 |
| OK | 封面开始，普通页重听，结束页重新开始 | 点读或确认 |
| ↑ | 展开授课工具 | 向上选择 |
| ↓ | 进入互动 | 向下选择 |
| 返回 | 回到选课页 | 退出当前层 |
| 音量键 | 调节系统音量 | 调节系统音量 |

只需反复按 → 即可讲完整节课。长按翻页键时只前进一步。听音题按 ↓ 可选择答案，按 → 可直接揭晓。按 ↑ 可以打开目录，跳过剩余题目，选择发音、音量、转场、练习题数，或切换已下载的相邻课件。

同一台电视按课件记住页码，结束页下次从封面开始。电视端保留了原课件音量映射，支持增强时 50% 对应原声，100% 对应两倍增益。不同网站课件单独保存设置。断网时，可从内置课程和已缓存的站点列表进入课件。

## 管理课程源

默认课程源为 `https://47.100.194.111`。升级时保留之前配置的地址。课程源列表、订阅和学习记录仅保存在本机，无需账号。

1. 首页首行按 ↑，选择「课程源」→「添加课程源」。填写可信的 HTTPS 根地址，可带端口，省略协议时使用 HTTPS。只有成功读取课程目录后才会加入列表。证书必须受电视信任。
2. 「课程市场」合并展示所有来源。卡片右上角、详情和首页课程行标注「内置」或来源主机名及非默认端口。不同源的同名课程可分别订阅和播放。
3. 在详情里选择「订阅课程」，课件会自动下载供离线播放。应用启动时分别刷新各源，也可在「课程源」中单独刷新或全部刷新。刷新失败时继续使用该源的本机目录。其他源仍可正常更新。
4. 在「课程源」中按 ↓ 选择地址，按 → 选择「移除」并确认。该源的课程会隐藏，重新添加同一地址可恢复以前的订阅和进度。移除全部课程源后仍可浏览内置课程。
5. 新增和修订的课件会自动下载。对没有版本号的课件，可在课程详情选择「更新课件」。已下载的订阅课程从远端下架后会标为「仅本机」，取消订阅后不再展示。

使用 dummy 的公开只读接口 `GET /api/courses` 和 `GET /api/courses/{课程编号}/lessons/{课件编号}`。站点需允许匿名读取。市场目录上限 8 MiB，图床单图 1 MiB，单课上传 20 MiB，电视允许额外的播放控件注入空间。支持现有同框架独立 HTML，课程主题可自定义。合集和通用网页不在支持范围内。

课件下载后在隔离的本地来源打开，禁止页面联网和读取本机文件，没有开放 Android JavaScript 接口。可使用课件内嵌的播放器和服务器随页面注入的可验证更新。缓存保存在应用内部，卸载或清除应用数据会清除进度和已下载的副本。

## 在同一个应用内调试 Docker

1. 运行本机的 dummy Docker 服务，确认 HTTPS 端口为 18443。调试包通过 `app/src/debug/res/raw/docker_server.crt` 信任该服务的公开证书，证书须包含 IP 地址 127.0.0.1。更换证书后同步此文件并重建 Debug 包。私钥只保留在服务器端。
2. 在电脑上运行 `adb -s emulator-5554 reverse tcp:18443 tcp:18443`。设备序列号按实际情况替换。模拟器重启或重新连接后需要重建转发。
3. 打开紫色「小小课堂」调试包，选择「课程源」→「添加本地源」。成功后 `https://127.0.0.1:18443` 与公网源并存，可独立刷新、订阅和移除。已添加时隐藏快捷按钮，移除后不会自动加回。
4. Release 包不包含调试快捷入口的地址和证书。调试证书的信任范围只限回环地址，其他站点仍使用系统证书。调试包与正式包如使用不同签名，Android 不允许直接覆盖安装。

## 开发与验证

- 在 Android Studio 打开项目根目录，使用自带的 JBR，安装 SDK 37.2 后运行 app。最低 Android API 为 25，建议配合近期版本的系统 WebView。旧电视是否支持课件使用的 CSS 容器单位和 Web Audio，需要实机测试。
- 应用有 `github` 和 `play` 两个发行变体。GitHub 版会在启动时读取本仓库最新 Release，按 `versionName` 比较版本；发现更新后提示下载 `LittleClassTV-` 开头的 APK 并安装。Play 版不含自更新，也不申请安装未知应用权限。
- Windows 构建命令为 `.\gradlew.bat :app:assembleGithubDebug`。安装文件位于 `app/build/outputs/apk/github/debug/app-github-debug.apk`。调试版供内部体验。正式分发可在仓库 Secrets 中配置 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`；未配置时 Release 包会使用调试签名，便于安装验证。
- 推送 `v*` tag 后，GitHub Actions 会按 tag 写入 `versionName` 和 `versionCode`（例如 `v2.0.1` 对应 `2.0.1` / `20001`），编译 GitHub Release APK 与 Play AAB，并发布到本仓库 Release：`LittleClassTV-vX.Y.Z.apk`、`LittleClassTV-vX.Y.Z.aab`。本地也可运行 `.\gradlew.bat :app:assembleGithubRelease :app:bundlePlayRelease -PVERSION_NAME=2.0.0 -PVERSION_CODE=20000`。
- 单元测试运行 `.\gradlew.bat :app:testGithubDebugUnitTest`。在专用模拟器上运行 `.\gradlew.bat -PisolatedTvTests :app:connectedGithubDebugAndroidTest` 验证截图指南、示例课、订阅排序与遥控器操作。该参数为测试包使用独立应用 ID，保留课堂进度，并跳过启动时的版本检查。也可用相同参数运行 `:app:assembleGithubDebug :app:assembleGithubDebugAndroidTest`，在独立测试设备安装两份测试 APK 后执行 `adb shell am instrument -w net.littleclass.tv.verification.test/androidx.test.runner.AndroidJUnitRunner`。
- `app/src/main/assets/lessons` 包含两份图解 `remote.html`、`subscription.html` 和独立示例课 `story0.html`。图解加载时使用 `assets/tv/guide.html` 模板并嵌入 `assets/guide` 中的 WebP 截图。截图取自 Android TV 模拟器实际运行界面，箭头和局部放大由 CSS 控制。更换截图后请核对箭头指向。
- `LessonView.kt` 在加载时适配当前模板，`assets/tv/remote.js` 与 `remote.css` 处理电视操作。若未来更换课件生成器，请保留播放器接口和关键控件，并运行仪器测试验证目录、重听、互动、恢复页码及 CSS 布局。
