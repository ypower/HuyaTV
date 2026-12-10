# 收藏矩阵、播放清屏与桌面版实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans for the Android changes; independent account and desktop work follows superpowers:dispatching-parallel-agents.

**Goal:** 改善电视界面、修复控制层常驻、验证虎牙扫码与关注同步，并交付本机 Windows x64 客户端。

**Architecture:** 继续使用已在用户 Fire TV 上正常播放的 Kotlin/Media3。Android 使用原生封面矩阵；桌面客户端共享 core 与 HuyaRepository，接入桌面原生解码器。账号协议先验证，再接界面。

**Tech Stack:** Kotlin 2.3 / Android Views / Media3；Windows JVM 17 / Swing / VLC。

**Spec:** 用户本轮四项反馈；先前已将实现细节委托给助手，继续直接实施。

## Global Constraints

- 保留现有包名、签名、本地收藏、续播和稳定的媒体取流逻辑。
- 主视觉深蓝与琥珀色；16:9 封面矩阵，遥控器聚焦状态明显，桌面支持鼠标键盘。
- 无操作 5 秒隐藏全部普通控制层，方向/确认键唤出；弹窗和致命错误除外。
- 登录凭据仅本机保存、不写日志；未完成真实扫码时如实标记验收限制。
- 不将二维码占位、未验证接口或静态演示作为可用登录交付。

## Review Focus

- 顶栏获得焦点时，超时仍能清屏，遥控器操作能重置计时。
- 清屏后的首个唤醒按键不会误触按钮，返回先关控制层再退出。
- 离线房间、失败封面、空收藏仍可操作，不影响进入回放。
- 账号切换或同步失败不丢失本地收藏，退出清理登录态。
- Windows 包含运行时和媒体依赖；电脑播放成功不等于 Fire TV 硬件验证。

### Task 1: Android controls

- [ ] 给 ActivityTest 加入超时清屏、按键唤醒、交互续时和错误常显的回归测试；先确认旧行为失败。
- [ ] PlayerActivity 统一管理顶栏、Media3 控制层和诊断叠层，拦截 dispatchKeyEvent 记录已被子控件消费的操作，按生命周期取消计时。
- [ ] 运行回归与原有测试。

### Task 2: TV home and replay cards

- [ ] 新增房间展示数据解析，包含离线状态、封面与主播昵称；添加异常及离线数据测试。
- [ ] 新增有界封面下载与缓存，主线程外解码，失败采用矢量标识占位。
- [ ] MainActivity 首页与回放页改为三列封面矩阵，长按/菜单管理本地收藏，保留原输入与进入行为。
- [ ] 运行界面测试和渲染检查。

### Task 3: Account protocol

- [ ] 独立追踪官方 SDK 的扫码创建、轮询、登录回调与关注分页，记录实际响应。
- [ ] 可靠后接入登录、登出与同步，包含失效及分页测试；如服务阻止则交付真实可用的网页登录路径并明确限制。

### Task 4: Windows x64

- [ ] 独立 desktop Gradle 模块复用现有取流逻辑，实现收藏矩阵、直播和回放、原生播放与键盘控制。
- [ ] 构建便携版、检查依赖和运行时、验证实际界面并记录验证范围。

### Task 5: Delivery

- [ ] 完整测试、lint、APK 签名和资源检查；审阅跨任务集成。
- [ ] 提升版本并打包 APK、源码、Windows 便携包和说明，所有最终链接位于 outputs。
