# HuyaTV · 虎牙 TV

面向 **Android TV / Fire TV** 与 **Windows x64** 的虎牙直播、轮播和回放客户端。围绕大屏浏览、遥控器操作和桌面播放设计，两端同步维护功能与版本。

**当前版本：1.0.5** · [下载正式版](https://github.com/ypower/HuyaTV/releases/latest) · [Windows 使用说明](desktop/README.md)

## 功能

| 功能 | 说明 |
| --- | --- |
| 直播与轮播 | 输入房间号或官方房间链接，按房间实际状态进入直播或轮播；可选择播放线路 |
| 下播与收费识别 | 确认下播后停止自动切线、重连和降档；收费场次显示“付费直播”及观赛卡提示，不会误报下播或持续重试。付费授权、购卡和官方试看请使用虎牙官方客户端 |
| 历史回放 | 分页浏览主播录像，支持官方视频链接、暂停、快进快退和跨重启续播，接近结尾时清除续播点 |
| 后台画质 | 按虎牙返回的名称、顺序和实际档位展示，保留同码率的不同档位；不设 1080p 上限，实际可用画质取决于源、权限和设备解码能力 |
| 自动播放策略 | 提供自动与手动画质，结合播放状态谨慎升降档，支持地址续签、线路切换、有限重试与错误诊断 |
| 扫码登录 | 使用官方虎牙 APP 扫码并在手机确认；首页显示昵称，登录后自动读取关注，保留手动“同步收藏”入口 |
| 收藏与关注 | 支持登录后新增收藏同步为关注、手动双向同步、仅本机收藏、本机删除和确认后取消账号关注；失败操作按账号保存并有限重试 |
| 封面首页 | 横幅封面矩阵展示收藏与房间状态，支持分页、房间输入和卡片管理 |
| 弹幕 | 每次进入播放默认关闭；提供精简 / 丰富两档密度，以及顶部 / 底部 / 全屏位置，记住显示设置 |
| 自动清屏 | 播放界面闲置 5 秒隐藏普通控制层，遥控器、键盘或鼠标可唤出；错误提示和弹窗保持可操作 |
| APK 自动更新 | 开机联网后及打开应用时检查 GitHub 正式版，自动下载并校验包名、版本、SHA-256 与签名；首页提供检查 / 安装入口，由系统确认安装，不打断播放，仅限 Android / Fire TV |
| 大屏与桌面 | Android 支持电视遥控器焦点导航；Windows 支持窗口 / 全屏、快捷键和鼠标操作，便携包自带运行环境与 VLC |

登录后的自动刷新负责读取关注；手动“同步收藏”才会合并既有本地收藏并上传需要同步的条目。“从本机删除”保持本机隐藏，不修改账号关注；“取消虎牙关注并删除”需要明确确认。标记为“仅保存在本机”的条目不会上传。

直播和房间轮播可显示实时弹幕。独立历史视频目前没有可核验的历史弹幕源，会提示不可用；客户端不发送聊天消息。

## 安装与操作

从 [Releases](https://github.com/ypower/HuyaTV/releases/latest) 下载对应平台的文件，可用同页的 `SHA256SUMS.txt` 校验完整性。

| 平台 | 文件与安装方式 |
| --- | --- |
| Android TV / Fire TV | 安装 `HuyaTV-1.0.5.apk`；最低 Android 7.0 / API 24，不依赖 Google Play 服务 |
| Windows x64 | 完整解压 `HuyaTV-Windows-x64-1.0.5.zip`，运行 `HuyaTV.exe`，保留 `app`、`runtime`、`vlc` 与许可证目录，无需另外安装 Java 或 VLC |
| 源码 | 下载 `HuyaTV-1.0.5-source.zip`，或克隆本仓库 |

Android 包名为 `io.github.huyatv.firetv`。发行 APK 保持既有签名身份，内部版本号递增，支持覆盖安装并保留本地数据；自行构建时需要使用相同签名密钥才能覆盖已有安装。

- **电视**：方向键选择，确定键进入；菜单键或长按卡片管理收藏，播放中可打开画质与弹幕设置。返回键先收起控制层，再返回首页。
- **电视回放**：视频区域的左右键或快进 / 快退键点按移动 5 秒，按住后连续移动；按住满 2 / 5 / 10 秒后，每步增加为 10 / 20 / 30 秒，松开停止并重置。显示目标位置、总时长和本次移动量，快进过程临时静音，停止并恢复播放后还原声音。工具栏与弹窗中的方向键继续用于焦点导航。
- **Windows**：Enter 进入房间，右键 / 菜单键 / Shift+F10 管理卡片；F11 或双击视频切换全屏，空格暂停，左右键点按快退 / 快进 5 秒，按住连续移动并显示位置，M 静音，Esc 返回。直播不支持快进。

扫码登录目前同步身份和关注，尚未接入观赛卡播放授权。[官方账号绑定文档](https://dev.huya.com/docs/account-binding/dev/)列出的基本用户信息授权不等同于付费观看许可；本项目未找到可支持该能力的公开官方接口，已购卡账号仍需使用官方客户端观看收费场次。

普通加载、缓冲和线路恢复使用小型状态指示，不弹出大文本框或唤醒闲置控制层。需要操作的错误和播放结束提示保留可滚动详情与重试。两端采用相同的长按加速和快进临时静音规则，保留快进前的音量或静音状态。

## 架构

项目使用 **Kotlin 共享协议与播放策略，原生界面和播放器分别适配平台**。共享源码目前位于 Android 工程的 `core` 与部分 `data` 路径，Windows 通过 Gradle `sourceSets` 直接复用，不依赖 Android 运行环境。

```mermaid
flowchart TB
    Huya[虎牙房间、视频、账号与弹幕服务]
    Shared[共享 Kotlin：解析与签名、画质档位、恢复策略、弹幕协议与布局]
    Android[Android TV / Fire TV：原生界面与遥控器导航]
    Windows[Windows x64：Swing 界面与键盘鼠标操作]
    Media3[Media3 / ExoPlayer]
    VLC[VLCJ / VLC]
    Keystore[Android Keystore 与本地数据]
    DPAPI[Windows DPAPI 与本地数据]
    Huya <--> Shared
    Shared --> Android
    Shared --> Windows
    Android --> Media3
    Android --> Keystore
    Windows --> VLC
    Windows --> DPAPI
```

| 层次 | 主要职责与源码位置 |
| --- | --- |
| 协议与模型 | `app/src/main/java/io/github/huyatv/firetv/core/`：房间 / 视频解析、播放签名、输入识别、画质档位、恢复与自适应策略、弹幕协议和布局 |
| 共享网络访问 | `app/src/main/java/io/github/huyatv/firetv/data/` 中的 `HuyaHttp`、`HuyaRepository`、`HuyaAccountClient`、`HuyaDanmakuClient`：HTTP 会话、节目目录、账号与只读弹幕连接 |
| Android 应用 | `app/`：首页与回放目录、账号 / 收藏界面、Media3 播放器、生命周期、诊断、Keystore 会话和本地存储 |
| APK 更新 | `app/.../updates/`：开机任务、正式版清单、后台下载、包校验与前台安装确认；仅 Android / Fire TV |
| Windows 应用 | `desktop/src/main/kotlin/io/github/huyatv/desktop/`：Swing 首页、VLC 原生播放、全屏与控制层、账号 / 收藏同步、DPAPI 会话和续播记录 |
| 版本与验证 | `version.properties` 统一显示版本和平台内部版本；`scripts/verify-both.ps1` 联合运行双端测试、Android lint 与构建 |
| 发布打包 | Android Gradle 生成 APK；`desktop/build-windows.ps1` 使用 JDK app image 打包 Windows 启动器、精简 JRE、VLC 和许可证 |

两端分别管理原生播放器和界面状态，共用数据语义与策略。播放恢复遵守暂停、拖动和画质选择的用户意图，避免过期请求或旧媒体事件覆盖当前播放；账号同步按账号隔离待执行操作，写入后重新读取关注列表核对结果。

账号会话在本机加密保存：Android 使用 Keystore，Windows 使用当前用户 DPAPI。Windows 数据默认位于 `%LOCALAPPDATA%\HuyaTV`。发行文件不预置账号登录态；退出登录后保留手动本地收藏。

APK 更新优先读取正式版附件 `update.json`，GitHub API 作为备用。发布时用 `scripts/write-update-manifest.ps1 -Apk <已签名的版本 APK> -Output <update.json>` 生成清单，与 APK 一起上传到同一正式版。首次手动安装后打开一次应用；系统强制停止或后台限制可能推迟开机任务，启动应用会补查。应用不静默安装更新。

## 开发与构建

| 组件 | 技术 |
| --- | --- |
| 公共语言与构建 | Kotlin 2.3.0、JDK 17、Gradle 8.13 |
| Android | AGP 8.13.2、SDK Platform 36、Build Tools 36.0.0、target API 34、Media3 1.11.1 |
| Windows | Swing、VLCJ 4.11.0、VLC 3.0.23 x64 |
| 网络与测试 | OkHttp、Gson、JUnit、Android Robolectric |

在 Windows PowerShell 中执行联合验证：

```powershell
.\scripts\verify-both.ps1 -JavaHome 'C:\tools\jdk17' -SdkPath 'C:\Android\Sdk' -UseSystemProxy
```

Android 正式构建：

```powershell
.\gradlew.bat :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

输出为 `app/build/outputs/apk/release/app-release-unsigned.apk`，需要使用自己的发行密钥签名。不要将签名密钥或真实账号凭据提交到仓库。

Windows 构建与打包：

```powershell
.\desktop\build-windows.ps1 -Jdk 'C:\tools\jdk17' -Gradle 'C:\tools\gradle\bin\gradle.bat' -Vlc 'C:\tools\vlc-3.0.23' -OutputZip 'C:\outputs\HuyaTV-Windows-x64-1.0.5.zip'
```

双端新增功能和行为修改须同步适配与验证，具体约定见 [功能清单](docs/feature-parity.md) 与 [项目维护要求](AGENTS.md)。播放策略见 [稳定性与直播延时](docs/playback-stability.md)。自动测试与原生播放、真机解码和真实账号操作的验证范围分别记录在发行附件中。
