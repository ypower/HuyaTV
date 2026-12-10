# 图标与电视横幅

1.0.0-test2 使用原创虎头与播放三角标识，深蓝 `#101B30`、琥珀色 `#FFB454`、浅金色 `#FFD58B`。方形图标以图形为主；16:9 横幅将标识与“虎牙 TV”字标并排排版。

- Android API 26 以上：`mipmap-anydpi-v26/ic_launcher.xml` 使用独立的 108dp 前景、背景矢量层。标识位于中央直径 66dp 安全区，可由启动器裁切为圆形或圆角方形。
- 旧版及其他启动器：`mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png` 提供 80、120、160、240、320px 的方形图标。
- 电视横幅：`drawable-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/tv_banner.png` 提供 160×90 至 640×360px 的不透明 16:9 资源，xhdpi 为 320×180px。Manifest 同时声明 `android:icon` 与 `android:banner`。
- 编辑源图：`branding/mark.svg`、`branding/icon.svg`、`branding/adaptive-icon.svg`、`branding/tv-banner.svg`。横幅文字已转为轮廓，运行时无需字体文件。

设计按 [Android TV 图标指南](https://developer.android.com/design/ui/tv/guides/system/tv-app-icon-guidelines) 与 [自适应图标指南](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive) 配置。具体启动器决定使用图标还是横幅；尚未在用户的 Fire TV 上检查桌面效果。

本版保持包名与上一测试版的签名，versionCode 升至 2，可覆盖安装。播放逻辑与 test1 一致。
