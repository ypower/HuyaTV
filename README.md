# 虎牙 TV · Fire TV 测试版

为 Fire TV / Android TV 重建的原生客户端，包名 `io.github.huyatv.firetv`，版本 `1.0.0-test2`。只包含虎牙房间、直播、房间轮播、历史回放与收藏，不包含斗鱼和 B 站功能。

本版加入原创虎头播放图标、Android 自适应图标和 16:9 电视横幅，详见 [图标资源](docs/branding.md)。

## 使用

把交付的 APK 传到 Fire TV 安装，打开“虎牙 TV”。默认房间为 **29385237**；也可输入其他房间号或官方房间链接。

- **进入房间**：根据虎牙返回的状态播放直播或轮播。
- **查看回放**：分页列出主播的历史录像。未开播的房间也可查看回放。
- **视频链接**：可直接输入虎牙视频编号或 `www.huya.com/video/play/编号.html` / `v.huya.com/play/编号.html`。
- **收藏房间**：保存常用房间。历史录像会记录播放位置，接近结尾时清除续播点。
- 播放中按**菜单键**选清晰度；方向键和确定键操作控制条，**播放/暂停键**控制播放，回放支持快进、快退。
- 播放器上方提供“线路”“诊断”“错误信息”。诊断包含实际解码器、分辨率、缓冲、下载估计与丢帧。

## 播放策略

优先稳定。无带宽样本时从不高于约 720P / 2.5 Mbps 的可用档位起步；低缓冲时降档，稳定后保守升档。服务端未提供准确码率的较高档位不凭猜测自动升级，可手动选择。HLS 主清单若提供多码率，由 Media3 自适应选择；不同播放 URL 之间的清晰度切换可能短暂重新缓冲。

系统解码器优先并允许解码器回退；直播、轮播和历史回放分开处理，全程常速播放。缓冲目标为 15–45 秒，起播约 2 秒、再次缓冲后约 5 秒恢复；媒体缓冲字节目标为低内存设备 16 MiB、其他设备 32 MiB。这些是播放器策略，不能消除持续带宽不足。

直播使用匹配网页协议的签名和匿名观看标识，保留服务端签名有效期。到期前后台刷新相同源的鉴权参数，保持当前播放器；流地址/节目本身改变时才重新准备。失败时按冷却时间切换线路、降码率或刷新地址；60 秒内发生三次真实短卡顿也会触发降档或换线，排除起播、主动拖动和暂停造成的缓冲。每条失效线路每轮只强制续签一次，连续恢复尝试有次数上限。

轮播首次从服务器同步位置，直播或轮播断流时有界地刷新节目；质量或线路切换保留当前位置，历史回放支持续播。播放器直接处理的暂停、拖动也会同步到恢复逻辑，避免延迟重试覆盖用户操作。应用退到后台会释放播放器与请求，返回时恢复播放意图；过期的直播地址会重新获取。

## 构建

需要 JDK 17、Android SDK Platform 36 和 Build Tools 36.0.0。工程使用 Gradle 8.13 / AGP 8.13.2 / Kotlin 2.3.0 / Media3 1.11.1，最低 API 24、target API 34；不依赖 Google Play 服务。

用 Android Studio 打开工程，或在 Windows PowerShell 执行：

```powershell
.\scripts\build.ps1 -JavaHome '你的JDK17目录' -SdkPath '你的Android SDK目录'
# 已使用 Windows 系统代理时，可增加 -UseSystemProxy。
```

也可设置 `JAVA_HOME`、`ANDROID_HOME` 后使用标准 Gradle Wrapper：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。自行构建的调试签名可能与交付 APK 不同；请保留自己的签名密钥以便后续覆盖安装。

可选真实网络探测（会读取公开播放地址并下载、丢弃数个媒体分片，不上传 APK）：

```powershell
.\gradlew.bat :app:networkProbe -PprobeRooms=29385237
```

## 验证范围

详见 [验证记录](docs/validation.md)。自动测试、lint、构建及电脑上的取流/连续分片探测已运行。

**尚未在用户的 Fire TV 真机上进行连续播放、解码及网络验收。** 本机 Android 模拟器也因虚拟化环境不可用，界面测试采用 Robolectric，不能代替硬件解码实测。安装后请先对目标房间连续播放至少 15 分钟，再测试清晰度切换、暂停/恢复和历史回放。如仍卡顿，记录“诊断”和“错误信息”中的内容，尤其是清晰度、线路、解码器、缓冲、下载估计与错误码。

ADB 可用时，日志可读取：

```powershell
adb logcat -d -s HuyaTV
adb shell run-as io.github.huyatv.firetv cat files/playback.log
```

公开接口可能变化，未提供可公开播放地址或需要账号权限的内容会显示取流错误。
