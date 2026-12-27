# 后续适配路线（设备互联 / 健康 / 穿戴 / 通知 / 自由窗口 / 分屏）

本文件记录 2026-12-21 阶段的技术选型与可行性结论。除特别标注「已验证」外，其余均为待真机验证的方案假设，实施时需要用设备实测修正。

## 0. 目标与优先级

用户明确的最高优先级：

> 在系统界面（桌面小组件 / 磁贴区域）做一个**澎湃 OS 4 风格 4×2 小部件**，点击后打开**二级菜单**，快速控制电视、小爱同学等设备。

当前仓库 `xiaomi-device-hub` 已完成 `v0.1.0` 基础盘与 `v0.2.0` 离线增强盘（场景、在线巡检、重复抑制、Keystore 加密、miIO 广播发现、按型号映射框架），仍未真机验证。后续按以下顺序推进：

1. 设备互联真机联调与云端能力（本仓库）
2. 米家设备通知转发
3. 穿戴/耳机联动（手环、手表、耳机）
4. 自由窗口 / 应用分屏
5. 小米健康
6. 设备互联增强（妙享/投屏等，视开源情报再评估）

---

## 1. 设备互联（xiaomi-device-hub）

### 1.1 真机联调（v0.2 后置项）

- 在 xaga（Project Infinity-X 4.3 / KernelSU）安装 `v0.2.0` 调试包，逐项验证 `docs/testing.md` 第 5 节清单。
- 准备一台真实小米电视/小爱音箱/米家灯具（或同一局域网内的 miIO 设备），读取 `miIO.info` 的 `model`、`fw_ver`、`ap` 字段，将实测型号填入 `MiioCommandMapper.DEFAULT_PROFILES` 的 `MiioDeviceProfile`：
  - 重点核对 `set_channel`、`set_mute`、`set_playing` 的实际方法名与参数；
  - 部分电视通过 `set_volume` 控制音量，播放控制可能由 `set_playing` 或 HDMI-CEC 相关属性承担；
  - 框架已支持按 model 子串（忽略大小写）覆盖方法与开关值，未知型号自动回退通用表，真机只补数据不改调用方。
- 真机确认 hello 广播/单播回复、stamp 刷新策略、设备重启后的句柄失效恢复，以及 `MiioDiscovery` 在目标路由器下的发现率。
- 真机确认 Android Keystore 加解密、v0.1 明文 Token 自动迁移、离线重装清理行为。
- 真机检查 30s 巡检的后台耗电与灭屏行为，必要时增加“仅 App 可见时巡检/退避”策略。
- 小部件：在原生 Launcher 上检查 4×2 实际占用格数、文字截断、点击热区；如 Launcher 支持，可增加 `previewLayout` / Android 12+ 小部件描述；考虑增加 2×2 紧凑形态与「更多设备」入口。
- QS 磁贴与系统设备控制面板：记录 Infinity-X 对 `ControlsProviderService` 面板的定制（是否展示、是否需要用户手动添加）；如控制面板不显示，检查 `cmd controls` 相关系统设置。
- 场景：真机确认「影院」只控客厅的策略、失败汇总 Snackbar 可读性，后续再考虑用户自定义场景/房间选择。

### 1.2 局域网自动发现（v0.2 已落地，待真机验证）

- 已实现 `MiioDiscovery`：向 `255.255.255.255:54321` 与各非回环网卡广播地址发送 32 字节 hello（`bytes[4..31]=0xFF`），收集回复头中的 `deviceId` 与 stamp；`MiDeviceApp.discoverMiioDevices()` 持 `WifiManager.MulticastLock`（权限 `CHANGE_WIFI_MULTICAST_STATE` 已声明）。
- 添加设备弹窗已接入「搜索局域网设备（miIO 广播）」，回环 UDP 发现与静默超时已有单测；真机需确认路由器是否拦截广播、Android 13+ 权限行为。
- 发现只得到 deviceId 与 IP，**得不到 token**；token 仍需用户从米家/工具获取，或走 MIoT 云端设备列表补齐。

### 1.3 MIoT 云端接入（v0.4）

> 许可证提示：`XiaoMi/ha_xiaomi_home` 是“仅限非商业 Home Assistant 使用”的自定义许可，明确禁止用于开发 App；只能读其协议流程后独立重写，不得拷代码。详见 `docs/open-source-references.md`。

- 参考官方开源仓库 `XiaoMi/ha_xiaomi_home` 的登录与 API 流程：
  - 账号登录（小米账号 OAuth，WebView 内完成；注意验证码/二次验证/地区 `cn`）；
  - 获取 `serviceToken` + `ssecurity`，按小米云签名规则（nonce + sha1 + HMAC 等）调用 `https://api.io.mi.com/app/...`；
  - 设备列表 `/home/homeList` → 设备 `did`/`model`/`name`/`room` → 按 `model` 拉取 miot-spec 属性表；
  - 控制：`/miotspec/prop/set`、`/miotspec/prop/get`（报文构造器已在 `miot/MiotPayloads.kt` 预留）；
  - 状态订阅：云端长连接（mipush long polling）或低频轮询 + 本地 miIO 局域网优先（快、无需云）。
- 风险：登录风控/验证码变化、接口签名细节随官方更新、token 过期需刷新；云端适配层应抽象为 `CloudTransport : DeviceTransport`，失败时回退局域网或演示层。
- 此部分让「不在同一局域网/没有 token」的设备也能被小部件控制，是小部件走向实用的关键。

### 1.4 小部件体验升级（v0.5）

- 澎湃 OS 4 风格强化：保留 RemoteViews 兼容性的同时，增加分层高光、状态光晕、开关胶囊、在线/离线角标；Android 12+ 可用 `RemoteViews` 的 `setColorInt` / `setViewLayoutMargin` 等动态属性。
- 注意 `RemoteViews` 不支持实时模糊/着色器；真正的液态玻璃/毛玻璃只能在 Compose 主界面内实现，桌面小部件用渐变 + 半透明 + 圆角模拟。
- 二级菜单：当前为 App 内 `ModalBottomSheet`（点小部件自动弹出）。后续可选：
  - 方案 A（推荐）：保持独立 App 面板，启动快、适配所有 Launcher；
  - 方案 B：LSPosed + SystemUI 插件，在 QS/通知栏直接弹出原生二级面板（需要单独模块工程，与 `redmi-mipay-aosp` 的 LSPosed 经验一致）。
- 磁贴增强：多个可配置磁贴（指定设备/场景），QS `TileService` 长按入口由系统提供；Android 13+ 支持 `TileService.requestListeningState`。

### 1.5 设备场景与通知（场景 v0.2 已完成）

- 场景：`SceneTemplates` 动态生成回家/离家/影院，`DeviceRepository.executeScene` 支持同设备串行、跨设备并发、失败回滚与 `SceneResult.summary()` 汇总；UI 已接入场景卡片。后续可做用户自定义场景与按房间选择。
- 米家设备通知：见第 2 节。

---

## 2. 米家设备通知（MiPush 转发）

已核实（2026-12-22）：Athens 是 Apache-2.0 开源作业，已有完整现成实现，可直接按版本移植：

- `patches/topics/09-frameworks_base/0005-notification-bridge-MiPush-notifications-and-channel.patch` 与 `0067-notification-reconcile-MiPush-groups-cancels-and-channels.patch`：NMS 接入 `MiPushNotificationBridge`，处理分组/取消/频道/force-stopped 应用。
- `android_vendor_xiaomi_hyperos_compat/services/java/com/android/server/notification/MiPushNotificationBridge.java`（附单测）。
- `android_device_xiaomi_athens/mipush/athens-mipush.xml`（`com.xiaomi.xmsf` 省电/冻结白名单）与 `overlay-mipush/frameworks/base/core/res/res/values/config.xml` 的 `config_enableMiPushNotificationForwarding=true`。
- 独立实现参考 `MiPushFramework`（GPL-3.0，已归档）及 fork `NihilityT/MiPushFramework`；许可证有传染性，勿直接并入非 GPL 工程。

以上仍**未在真机验证**；xaga 的 Infinity-X 版本基线不同，需按实际 NMS 代码改写。

两条路线：

1. **RRO + 系统设置（优先调研）**
   - 解包 Athens 的 `overlay-mipush`，确认其覆盖的目标包、资源名与配置值；
   - 在类原生上安装 RRO（需要 target package 存在，或配合移植的小米推送服务），开启通知转发后由 MiPush 客户端把米家通知投递到系统通知栏；
   - 风险：依赖小米推送服务/米家 App 的推送通道，国内版米家必须能正常注册 MiPush；RRO 可被系统签名/策略限制。
2. **NotificationListenerService 兜底**
   - 独立 App 申请通知使用权，监听米家 App 通知并做增强（去重、阈值提醒、设备名高亮、小部件展示）；
   - 优点：AOSP 原生支持、无需系统签名；缺点：米家 App 本身收到通知的量取决于其自身推送能力，无法替代 MiPush 通道。
3. **测试方案**：模拟米家通知（`adb shell cmd notification post`）验证监听与转发；真机安装国内版米家 + 小米推送后验证真实告警（门锁、洗衣机、空气净化器滤芯等）。

---

## 3. 穿戴设备联动（手环 / 手表 / 耳机）

### 3.1 耳机（先做，技术路径最清晰）

- Athens 已有 Apache-2.0 开源适配层（`android_vendor_xiaomi_hyperos_compat/device/earbuds/src/com/xiaomi/bluetooth/earbuds/`）：
  - `EarbudsBackend` / `EarbudsService`：通用服务与 Settings 的 Messenger 会话；
  - `MmaBackend`：小米/红米 MMA，RFCOMM `0000fd2d-0000-1000-8000-00805f9b34fb`，CMD 243/242 type 11 控制降噪（0 关 / 1 ANC / 2 通透），GetTargetInfo(2)+ReportDeviceStatus(14) 报左右/仓电量；兼容 1MORE/ZMI/Jieli 定义；
  - `AirPodsBackend`：纯开源 AirPods 后端，可优先迁进独立 App；
  - 协议记录：`android_device_xiaomi_athens/earbuds/README.md`；UI 在 Settings 补丁 `0006`～`0028`。
- **限制**：小米 MMA 后端依赖系统 406 原厂包中的 `BluetoothExtension.apk` 与 `libxm_bluetooth.so`（`tools/prepare-earbuds.py` 校验哈希后反射加载），且模块需要 platform 签名 / privileged / system_ext；私有二进制不能打包进独立 App 或 GitHub 仓库，只适合用户自有设备 ROM 侧个人使用。
- 独立 App 路线：先做 AirPods 开源后端 + 通用蓝牙状态卡片；小米耳机在无原厂库时只能拿到系统公开的连接/电量/编解码信息。
- 权限：`BLUETOOTH_CONNECT`、`BLUETOOTH_SCAN`（Android 12+）；后台扫描需注意功耗与系统限制。

### 3.2 手环 / 手表

- 基础能力（不依赖私有协议）：蓝牙连接状态、电量、快捷入口（打开小米运动健康/表盘通知等）。
- 深度能力（消息通知转发、来电提醒、健康数据）依赖厂商 App 与动态 token：
  - 通知转发：优先复用系统蓝牙通知转发能力，或解析厂商 App 的通知通道；
  - 健康数据：见第 5 节，短期不做伪造数据。

---

## 4. 自由窗口（小窗）与应用分屏

### 4.1 已验证事实（2026-12-20 真机 xaga）

- 应用分屏：`cmd activity supports-split-screen-multi-window` 返回 `true`，AOSP 原生分屏机制存在；
- 自由窗口：执行
  `settings put global enable_freeform_support 1`、`force_resizable_activities 1`、`enable_non_resizable_multi_window 1` 后，
  `am start --windowingMode 5` 成功创建 `mode=freeform` 任务 —— 说明 AOSP freeform 框架可用。

### 4.2 分屏落地（成本低，先做）

- 在独立 App/Launcher 长按菜单加「分屏打开」入口；
- 通过 Shizuku 或 LSPosed 调用 `ActivityOptions` / `am start --windowingMode <split>`，或直接复用系统最近任务的分屏入口；
- 验证 `Activity` 的 `resizeableActivity`、最小宽高、横竖屏切换与输入法遮挡（已移除主工程的 portrait 锁定）。

### 4.3 小米式小窗（Athens 已有开源作业，可直接移植学习）

2026-12-22 核实：Athens（Apache-2.0）已给类原生补齐 AOSP freeform 缺少的窗口装饰与手势入口，不再是“只能从零写 LSPosed”：

- `patches/topics/09-frameworks_base/0063`～`0066`、`0068`、`0074`、`0075`、`0078`～`0080`：原生 scaled/pinned 任务、mini window 切换、任务复用、旋转/输入法适配、拖动限制 `constrainAthensFreeformMove`、圆角、触控标题栏、HFCL 转场。
- `0064` 将 mini window 调用方从 `com.miui.securitycenter` 改为开源 `com.libremobileos.freeform`；入口侧还有 GameSpace `0006`、Launcher3 `0004`、LMOFreeform `0004`（增加 `START_FREEFORM` 权限并走 `ActivityOptions` + `WINDOWING_MODE_FREEFORM`）。
- 移植注意：补丁基于 Android 17 / `infinity-x-17`，xaga 的 Infinity-X 4.3 需要按版本改写；如果用户已另有小窗项目，可只参考不重复造。
- 独立 App / LSPosed 路线仍可作为不改 ROM 的兜底，但能力不如系统侧补丁完整。

---

## 5. 小米健康

- 小米运动健康数据没有公开接口；可行路线按成本排序：
  1. **快捷入口 + 通知摘要**：从通知栏/桌面快捷方式打开健康 App 或运动记录页面；
  2. **系统健康数据**：若设备上有 Health Connect 或小米健康导出功能，读取步数/睡眠/心率只读展示；
  3. **通知/截图解析**：仅在用户授权通知监听时，把运动健康通知摘要展示到卡片（不做持久化健康档案）；
  4. 私有数据库/协议解析风险高且易随版本失效，暂不投入。
- 目标定位：先把「设备互联」主体做扎实，再评估健康数据源的可用性。

---

## 6. 工程策略与里程碑

- **独立 App 优先**：所有新能力先在 `xiaomi-device-hub`（或对应独立工程）里用公开 API 实现、可单测、可降级；需要 SystemUI/Launcher 级改造时再拆 LSPosed 模块。
- **不发布 APK 到 GitHub**：仅源码；调试包单独走外部链接并记录 SHA-256。
- **每个里程碑都有测试**：协议层保持 fuzz + 黄金向量；状态层保持随机序列不变量 + soak；真机阶段补装/开箱/交互/功耗检查。

| 里程碑 | 内容 | 前置条件 |
| --- | --- | --- |
| v0.1.0（已完成） | 4×2 小部件、二级面板、QS 磁贴、系统设备面板、miIO 局域网、演示层、67 单测 | 无 |
| v0.2.0（代码/单测完成，待真机） | 快捷场景、30s 巡检、重复指令抑制、Keystore Token 加密+旧明文迁移、miIO 广播发现、按型号映射框架、84 单测 | 无（真机验证后置） |
| 下一阶段 | 真机联调、按型号 Profile 数据填充、小部件 UI 校正、巡检功耗优化 | 真机 + 真实 miIO 设备 |
| v0.4 | MIoT 云端 OAuth 与云端控制 | 小米账号登录流程调通 |
| v0.5 | SystemUI LSPosed 插件（原生二级面板/小窗手势） | 独立模块工程脚手架 |
| 后续 | 米家通知、耳机/手环卡片、分屏菜单、健康入口 | 逐项验证 |

---

## 参考

完整核查记录（含许可证、具体文件、哪些不能搬）见 `docs/open-source-references.md`。

- `XiaoMi/ha_xiaomi_home`：MIoT 云端 OAuth、miot-spec、局域网/中枢网关协议；**仅限 Home Assistant 非商业用途，不能拷进 App**
- `open-vela`：开源 IoT 设备侧 OS（Not HyperOS 手机端）
- `YuanHuakk/athens_manifest` + `android_vendor_xiaomi_hyperos_compat` + `android_device_xiaomi_athens`（Apache-2.0）：MiPush 桥、自由窗口补丁、耳机后端/协议、账号/NFC 兼容
- `MiPushFramework` / `NihilityT/MiPushFramework`（GPL-3.0）：系统级 MiPush 独立实现参考
- `XFY9326/MiLinkNFC`（MIT）及 LSPosed 模块 `unlockmilink`、`milinkbridge`：妙享触发/行为参考
- `python-miio` / `node-miio`：局域网 miIO（UDP 54321）协议
- Android 官方：`AppWidgetProvider`、`TileService`、`ControlsProviderService`、`ActivityOptions`、freeform/split-screen 多窗口框架