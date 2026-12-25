## 1.0.0

> SonyEar 首个正式版本：面向 AOSP 的 Sony 蓝牙耳机助手，基于 Material 3 Expressive 构建，支持免 Root 独立运行与可选 LSPosed 系统集成。

### 新增
- **Sony Tandem v1/v2 引擎（免 Root 独立运行）**：支持 SPP 与 BLE GATT 自动路由、设备能力探测及 SQLite 能力缓存，直接运行于应用进程。
- **自适应电量与降噪控制**：支持 TWS（左/右/充电盒）与头戴式单电量显示；接入降噪/关闭/环境声、环境声等级滑条、专注人声、风噪抑制、智能免摘与自适应降噪（按能力动态展示）。
- **音效、连接与手势**：内置 Material 3 均衡器编辑器（官方预设、Clear Bass、5/10 段曲线）、DSEE / HX / Extreme / Ultimate、连接质量、LE Audio（LC3）、双设备多点连接、配对模式、手势预设与 Quick Access。
- **Material 3 Expressive 界面**：采用 2025 色彩体系、动态毛玻璃卡片、分段圆角分组列表（28dp / 4dp）、自定义应用背景/壁纸同步与高斯模糊，支持简体中文、繁体中文与英文三语切换。
- **常驻通知、快捷开关与诊断**：提供三态降噪通知与 QS 磁贴、概览卡片管理、权限检测、日志导出、手动连接与 Tandem 原始 HEX 调试页。
- **可选 AOSP LSPosed 集成**：支持 `com.google.android.gms`（Fast Pair 半屏弹窗与原生去重、Hearable Controls 桥接）、`com.android.settings`（蓝牙详情页 Sony 专属控制面板与 Hearable Slice 回退），以及可选的 `com.sony.songpal.mdr`（Sound Connect 启动时自动让位）。

### 修复
- **AOSP GATT / SPP 连接稳定性**：修复 AOSP 下 GATT MTU 协商与释放顺序、API 32 回调兼容、SPP SDP 回退以及开机/服务/接收器/弹窗门控的生命周期竞态问题。

### 开源致谢（GNU GPLv3）
- **Mercury000 / SonyPods**：提供解耦的 Sony Tandem v1/v2 协议引擎、能力探测、蓝牙传输层与协议测试。
- **bqj6666 / FxxkMoondrop**：提供 Material 3 Expressive 界面、App 进程架构、IPC 安全模型与 AOSP Hook 基础。

### Summary (EN)
- Initial SonyEar v1.0.0 release with a no-root AOSP Sony Tandem v1/v2 engine (SPP/BLE GATT auto-routing, capability probe & cache), adaptive battery, ANC/ambient controls, EQ/DSEE/LC3, multipoint, gestures, ongoing notification, and QS tile.
- Material 3 Expressive UI with frosted glass cards, segmented groups, custom background/wallpaper blur, and zh-CN / zh-TW / EN localization.
- Optional LSPosed hooks for `com.google.android.gms` (Fast Pair popup & Hearable Controls bridge), `com.android.settings` (Bluetooth Details panel & Slice fallback), and `com.sony.songpal.mdr` (Sound Connect automatic handover).
- Fixed AOSP GATT MTU/close lifecycle, API 32 callbacks, SPP SDP fallback, and connection/popup race conditions.
- Licensed under GNU GPLv3, building upon `Mercury000/SonyPods` and `bqj6666/FxxkMoondrop`.
