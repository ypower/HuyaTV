# 虎牙 TV Windows x64 预览版

解压整个压缩包后双击 `HuyaTV.exe`，无需安装 Java 或 VLC。请保留 `app`、`runtime` 和 `vlc` 文件夹。首次打开需要联网取得真实房间资料。

- 输入房间号或虎牙官方链接，Enter 进入。
- 收藏以 16:9 封面卡片显示；右键卡片查看回放或移除。
- 支持直播、轮播、历史回放、分页回放列表和直接视频链接。
- 播放器提供自动/手动清晰度、同清晰度线路切换、音量、静音和重连；自动模式在连接或缓冲失败时尝试其他线路及更低码率。
- F11 或双击画面全屏，空格播放/暂停，左右键回放快退/快进 10 秒，Esc 退出全屏或返回。全屏播放 5 秒无操作后隐藏控制条，移动鼠标唤醒。

收藏保存在 `%LOCALAPPDATA%\HuyaTV\rooms.json`。无需虎牙账号也可播放公开内容；本桌面预览版没有账号登录。直播源来自虎牙公开网页与接口，服务端变化、地区网络及主播状态可能影响可用性。

## 源码与构建

这是独立 Gradle JVM 工程，直接编译 Android 工程中的 `core/*.kt` 与 `data/HuyaRepository.kt`、`HuyaHttp.kt`（账号解析依赖也纳入编译），不修改或替换 Android Media3。

需要 Windows x64、JDK 17、Gradle 8.13。依赖：Kotlin 2.3.0、VLCJ 4.11.0、VLC 3.0.23 x64、OkHttp 4.12.0、Gson 2.13.2、Guava 33.3.1。可用 `JAVA_HOME`、`GRADLE_USER_HOME` 指向本地目录。

```powershell
gradle -p desktop test installDist
gradle -p desktop networkProbe -PprobeRoom=29385237
gradle -p desktop renderPreview -PpreviewFile=build/preview.png
desktop\build-windows.ps1 -Jdk C:\tools\jdk17 -Gradle C:\tools\gradle\bin\gradle.bat -Vlc C:\tools\vlc-3.0.23 -OutputZip C:\outputs\HuyaTV-Windows-x64-preview1.zip
```

开发运行可用 `gradle -p desktop run`，同时设置环境变量 `HUYATV_VLC_PATH` 为 VLC x64 目录。原生解码探针：打包后的 `HuyaTV.exe --native-probe 29385237`，或使用运行时 Java 与 `app\*` classpath 调用 `io.github.huyatv.desktop.MainKt --native-probe 29385237`。探针检查至少 20 帧真实视频被解码且播放时钟推进，不输出带签名播放地址。

`--render` 在无窗口模式绘制实际 Swing 首页，封面来自同一真实虎牙资料接口；它只验证 UI 布局，不代表画面播放测试。

## 限制

这是桌面调试预览，不含弹幕、付费内容、直播搜索推荐或账号同步。自动清晰度采用共享的保守初始选择与失败恢复；尚未接入 VLC 实时吞吐量的升码率决策。
