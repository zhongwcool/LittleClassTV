# 课件源部署手册（交给 Agent）

把本文完整交给执行部署的 Agent。Agent 按本文操作，即可帮助用户把课件源部署到可被「小小课堂」添加的状态。

用户只需提供课件文件和访问方式。证书、目录、启动、校验由 Agent 完成。电视上的添加和订阅需要用户拿遥控器确认；如果 Agent 能操作模拟器或已连接的电视，也可以代为完成。

## Agent 的成功标准

同时满足下面各项，才算部署完成：

1. `node tools/course-source/cli.mjs check --root <站点目录>` 退出码为 0，且 JSON 里 `ok` 为 `true`。
2. `node tools/course-source/cli.mjs verify --origin <HTTPS根地址>` 退出码为 0，且 JSON 里 `ok` 为 `true`。本机自签证书加 `--insecure`。
3. 电视或调试包能用该 HTTPS 根地址添加课程源，课程市场出现已发布课程。
4. 向用户报告：根地址、站点目录、启动命令、已发布课程、电视添加步骤。

未通过 `check` 或 `verify` 时，先修复再继续，不要让用户去电视上试一个尚未验收的地址。

## 先向用户确认的信息

缺一项就问一项。用户已经给出的不要重复问。

| 信息 | 缺省 |
| --- | --- |
| 部署目标 | 先做本机调试，确认接口后再做公网 |
| 站点目录 | 仓库根目录下的 `course-site` |
| 课件 HTML | 若用户还没准备好，先发布内置连通测试课 `demo` |
| 课程名、学科 | 课程名用课件标题，学科用「综合」 |
| 公网域名或证书 | 没有域名时不要对实体电视承诺正式包可添加 |

三种目标：

| 目标 | 谁能添加 | 证书 |
| --- | --- | --- |
| 本机调试 | 调试包 + 模拟器或 USB 设备 | 自签证书，调试包需信任该证书 |
| 公网域名 | 正式包和调试包 | Caddy 或同类服务自动申请的系统信任证书 |
| 只有公网 IP、没有域名 | 通常只有已导入证书的调试环境 | 正式电视包要求系统信任证书，自签证书不能直接给实体电视用 |

实体电视上的正式包只接受系统信任的 HTTPS 证书。本机调试走调试包，不要把自签证书方案用到客厅电视的正式安装包上。

## 工具

在 LittleClassTV 仓库根目录执行。需要 Node.js 18 及以上。生成自签证书还需要 OpenSSL；Windows 上安装 Git for Windows 即可，工具会查找 `C:\Program Files\Git\usr\bin\openssl.exe`。

```powershell
node tools/course-source/cli.mjs help
```

| 命令 | 作用 |
| --- | --- |
| `init --out course-site` | 创建站点目录，并放入连通测试课 |
| `add --root course-site --html 课件.html` | 复制课件、写入目录；同一编号再次添加会递增 `revision` |
| `check --root course-site` | 按电视规则检查目录、HTML 和图片 |
| `cert --root course-site --san 127.0.0.1 --san localhost` | 生成自签证书 |
| `serve --root course-site --https --host 127.0.0.1 --port 18443` | 启动 HTTPS 课件源。默认只监听本机 |
| `serve --root course-site --http --host 127.0.0.1 --port 18080` | 启动仅本机可访问的 HTTP 后端，前面再挂反向代理 |
| `verify --origin https://...` | 按电视的请求方式探测目录、课件和图片 |

`add` 的常用参数：`--title`、`--code`、`--course`、`--course-title`、`--subject`、`--cover`、`--hero`、`--course-cover`、`--pages`。封面文件名只能包含字母、数字、`_`、`-`。

站点目录结构：

```text
course-site/
  catalog.json
  lessons/*.html
  images/*
  certs/server.crt
  certs/server.key
```

`catalog.json` 里的 `file` 只给本工具查找 HTML，公开接口不会返回该字段。`certs/server.key` 是私钥，不要发给用户以外的地方，也不要提交到 git。

## 路径 A：本机调试

用于模拟器或 USB 调试，确认课件源可用。

1. 初始化并检查：

```powershell
node tools/course-source/cli.mjs init --out course-site
node tools/course-source/cli.mjs check --root course-site
```

2. 若用户提供了课件，逐个加入。HTML 必须是电视可播放的独立课件，规则见下文「课件要求」。

```powershell
node tools/course-source/cli.mjs add --root course-site --html "D:\lessons\picnic.html" --course english --course-title "童话英语启蒙" --subject 英语 --code picnic --title "小兔皮普的四季野餐" --cover "D:\lessons\picnic-card.webp"
node tools/course-source/cli.mjs check --root course-site
```

3. 生成证书并启动。调试包添加本地源时固定访问 `https://127.0.0.1:18443`。启动前确认该端口空闲。若 `serve` 提示端口已被占用，先 `verify --origin https://127.0.0.1:18443 --insecure`：已经能返回合法目录时，沿用现有服务；否则向用户说明占用情况，得到同意后再处理冲突进程。

```powershell
node tools/course-source/cli.mjs cert --root course-site --san 127.0.0.1 --san localhost
node tools/course-source/cli.mjs serve --root course-site --https --host 127.0.0.1 --port 18443
```

`serve` 会持续运行。Agent 把它放到后台，再用 `verify` 验收：

```powershell
node tools/course-source/cli.mjs verify --origin https://127.0.0.1:18443 --insecure
```

4. 让调试包信任这份证书。把 `course-site/certs/server.crt` 复制为 `app/src/debug/res/raw/docker_server.crt`，然后重建并安装调试包：

```powershell
Copy-Item course-site\certs\server.crt app\src\debug\res\raw\docker_server.crt -Force
.\gradlew.bat :app:assembleGithubDebug
adb install -r app\build\outputs\apk\github\debug\app-github-debug.apk
```

更换证书后必须重建 Debug 包。私钥留在 `course-site/certs/server.key`。

5. 做端口转发。设备序列号用 `adb devices` 查看后替换：

```powershell
adb -s emulator-5554 reverse tcp:18443 tcp:18443
```

模拟器重启或重新连接后要再执行一次。

6. 在电视或模拟器上：打开「小小课堂」调试包 → 首页首行按 ↑ →「课程源」→「添加本地源」。成功后到「课程市场」订阅「课件源连通测试」或用户的课程，打开一课，确认能翻页。

Release 包没有「添加本地源」，也不信任这份调试证书。

## 路径 B：公网域名

用于客厅电视上的正式包。需要：

- 一个已解析到该服务器的域名
- 服务器放行 TCP 80 和 443
- 本机已安装 Caddy，或用户同意由 Agent 安装

1. 按路径 A 的第 1、2 步准备 `course-site` 并通过 `check`。公网不必生成自签证书。

2. 在服务器上启动仅本机可访问的 HTTP 后端：

```powershell
node tools/course-source/cli.mjs serve --root course-site --http --host 127.0.0.1 --port 18080
```

3. 复制 `tools/course-source/Caddyfile.example`，把 `classroom.example` 换成用户域名，然后启动 Caddy。Caddy 会申请并续期系统信任证书，并把 HTTPS 反代到 `127.0.0.1:18080`。

4. 在一台能访问公网的电脑上验收。这里使用系统信任证书，不要加 `--insecure`：

```powershell
node tools/course-source/cli.mjs verify --origin https://classroom.example
```

若 `verify` 失败，先查：域名是否解析到这台机器、80/443 是否放行、Caddy 是否在运行、后端 `18080` 是否在运行、响应是否被重定向到带路径的地址。电视要求根地址，例如 `https://classroom.example` 或 `https://classroom.example:8443`。

5. 用户在电视「课程源」→「添加课程源」填写该 HTTPS 根地址。可省略 `https://`，可带端口。添加成功后再到课程市场订阅。

没有 Caddy 时，可用 Nginx 或其它反向代理实现同样三件事：对外提供系统信任的 HTTPS；把 `/api/courses`、`/api/courses/.../lessons/...`、`/images/...` 转到本工具的 HTTP 后端；不要把 HTTP 或跳转地址交给电视。

## 路径 C：用户已有 HTTPS 站点

若用户已经有 Nginx、Caddy 或其它静态服务，Agent 仍先用本工具生成并 `check` 通过的 `course-site`，再把站点交给现有服务，或把现有服务反代到 `cli.mjs serve --http`。对外必须满足下一节的接口约定。完成后对公网根地址运行 `verify`。

不要把仓库里的示例课 `app/src/main/assets/lessons/story0.html` 发布到用户的公开站点，除非用户明确要求并且确认有权分发。

## 电视接口约定

电视把用户输入规范成 HTTPS 根地址，然后只访问同源地址：

| 请求 | 作用 |
| --- | --- |
| `GET /api/courses` | 读取课程目录 |
| `GET /api/courses/{课程编号}/lessons/{课件编号}` | 下载独立 HTML 课件 |
| `GET /images/{文件名}` | 读取封面图 |

必须同时满足：

- 使用 HTTPS。地址只能是根地址，可带端口。
- 允许匿名 GET。电视不发送 Cookie 或 `Authorization`。
- 直接返回 `200` 和正文。客户端不跟随重定向。
- 连接超时 8 秒，整次请求超时 40 秒。
- 目录上限 8 MiB，单张图片上限 1 MiB，单课建议不超过 20 MiB，电视下载上限 21 MiB。

`GET /api/courses` 返回 UTF-8 JSON，根对象包含 `courses` 数组。课程和课件编号使用 `code` 或 `id`，只能包含字母、数字、`_`、`-`，长度 1 到 100，发布后保持不变。课程必须有 `title` 和至少一课。`published: false` 的课程不会出现在市场。任一课程字段不合法时，整次目录读取失败。

图片路径必须是 `/images/文件名.扩展名`，扩展名支持 `png`、`jpg`、`jpeg`、`webp`、`gif`。更换图片时换新文件名，因为电视按 URL 缓存图片。

替换课件 HTML 后必须递增该课的 `revision`。`cli.mjs add` 在同一编号上会自动递增。只改标题或图片时保持 `revision` 不变。

## 课件要求

下载到的 HTML 必须同时包含：

- `<html`
- `id="stage"`
- `id="toolbar"`
- `LessonPlayer.mount(`
- `</html>`

属性使用双引号。播放后页面上还要有 `#stage`、`#next`、`#count`，其中 `#count` 文本为 `当前页 / 总页数`。同框架课件会在 `LessonPlayer.mount(...)` 之后生成这些控件。

课件在电视上不能联网。图片、字体、音频和脚本都要写进这一份 HTML。制作细节见 [课件制作说明](../tools/制作说明.md)。内置 `demo.html` 只用于连通测试，正式上课应换成用户的课件。

## 更新与排错

用户改课件后：

```powershell
node tools/course-source/cli.mjs add --root course-site --html "D:\lessons\picnic.html" --course english --code picnic
node tools/course-source/cli.mjs check --root course-site
node tools/course-source/cli.mjs verify --origin <当前HTTPS根地址>
```

服务每次请求都重新读取 `catalog.json`，一般不必为了更新目录而重启。改了监听端口或证书后需要重启 `serve`。

| 现象 | 处理 |
| --- | --- |
| `check` 提示不是兼容课件 | 对照「课件要求」检查 HTML，或改用同框架导出文件 |
| `verify` 证书不受信任 | 本机调试加 `--insecure`；正式电视改用系统信任证书 |
| `serve` 提示端口被占用 | 先 verify 现有 `18443` 服务；确认不是用户正在使用的课件源之前，不要结束该进程 |
| 调试包添加本地源失败 | 确认本工具或现有服务正在 `127.0.0.1:18443` 监听、`adb reverse` 仍有效、Debug 包已用对应证书重建 |
| 电视提示服务器未授权 | 站点对匿名 GET 返回了 401 或 403 |
| 电视提示获取课程失败 | 查看 `verify` 的状态码，并确认没有重定向 |
| 课程市场是空的 | 目录里课程被设为 `published: false`，或 `lessons` 为空 |
| 更新了 HTML 但电视仍播旧课 | 递增 `revision`，或在课程详情选择「更新课件」 |

## 完成后向用户报告

用简短条目说明：

- 课件源根地址
- 站点目录和启动命令
- 已发布的课程和课件
- `check` 与 `verify` 的结果
- 用户在电视上要做的下一步
- 私钥和调试证书的位置
- 以后更新课件时要重新执行的 `add`、`check`、`verify`
