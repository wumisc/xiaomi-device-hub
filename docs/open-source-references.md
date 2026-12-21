# 小米相关开源代码与可复用参考（核查记录）

核查时间：2026-12-22。本文记录公开可查的官方/社区源码、许可证和实际可搬用的程度，避免后续把“可参考协议”误当成“可直接移植代码”。

## 结论先说

- **HyperOS 上层闭源**：SystemUI、Launcher、妙享/互联服务、小米运动健康、米家 App、手环/手表同步服务、小米耳机 MMA SDK 均没有官方公开源码。
- **官方有部分相关开源**：`XiaoMi/ha_xiaomi_home` 开源了米家云端/局域网控制协议；`open-vela` 开源的是 IoT 设备侧 OS（NuttX），不是手机 HyperOS 的 SystemUI/互联服务。`ha_xiaomi_home` 的许可证**只允许非商业 Home Assistant 用途，明确禁止拿来开发 App**，只能作为协议研究资料，不能把代码拷进本项目。
- **社区“作业”确实存在**：`YuanHuakk/athens_manifest` 及配套的两个仓库是 Apache-2.0 开源，里面已有可直接学习的 MiPush 通知桥、原生自由窗口/小窗、耳机控制、NFC/账号兼容补丁与实现；`MiPushFramework`（GPL-3.0）也有独立实现的系统级推送服务。
- **最值得先搬的是 Athens 路线**：MiPush 通知桥和自由窗口补丁都是 ROM 侧改动，正好对应之前要做的米家通知、小窗/分屏；耳机部分则是系统级服务 + 厂商闭源 SDK（需用户自有设备 dump），不能直接装进独立 App。

---

## 1. 小米官方开源/开放内容

| 项目 | 链接 | 实际内容 | 许可证/可用性 |
| --- | --- | --- | --- |
| Home Assistant 米家集成 | https://github.com/XiaoMi/ha_xiaomi_home | OAuth 2.0 登录、小米云 HTTP/MQTT、MIoT-Spec-V2 解析、miot_lan 局域网协议（AES-128-CBC + token、组播发现、订阅）、中枢网关 mDNS/MQTT | **自定义非商业 HA 许可**：仅限在 Home Assistant 中使用，明确不允许用于开发 App/Web 服务。只可读协议思路，不可拷代码、不可照搬实现进本项目 |
| openvela | https://github.com/open-vela | 基于 NuttX 的 IoT 设备操作系统与 apps（覆盖手表、手环、音箱、耳机、家居设备等设备侧） | 开源，但属于设备固件/OS 层，不包含 HyperOS 手机端 SystemUI、Launcher、互联服务源码 |
| 小米妙享开发框架 SDK | https://dev.mi.com/console/doc/detail?pId=2369 | 提供 IDM/IDM Runtime 跨端通信接口，运行时依赖系统组件 `com.xiaomi.mi_connect_service` | 闭源 SDK，无公开源码；需要系统服务配合 |
| `XiaoMi` GitHub 组织 | https://github.com/XiaoMi | 主要是 `ha_xiaomi_home`、`xiaomi-miloco`、MACE、open-falcon 等云/AI/大数据项目 | 未发现 HyperOS SystemUI/Launcher/米家/健康/互联服务官方源码 |

> 本项目的 miIO 实现只按公开协议自写，未包含任何 `ha_xiaomi_home` 代码；后续如要做云端/中枢网关协议，也必须独立实现而不是复制其源码。

---

## 2. Athens 开源“作业”（Apache-2.0）

- 清单/补丁：https://github.com/YuanHuakk/athens_manifest （默认分支 `infinity-x-17`）
- HyperOS 兼容层：https://github.com/YuanHuakk/android_vendor_xiaomi_hyperos_compat
- 设备树：https://github.com/YuanHuakk/android_device_xiaomi_athens
- 以上仓库均标记 `Apache-2.0`，允许修改和再分发，需保留版权/许可声明。

### 2.1 MiPush 通知转发（米家通知可走这条路）

- `patches/topics/09-frameworks_base/0005-notification-bridge-MiPush-notifications-and-channel.patch`：在 `NotificationManagerService` 接入 `MiPushNotificationBridge`，处理受信任小米推送通知、force-stopped 应用、自动分组摘要图标、频道偏好。
- `patches/topics/09-frameworks_base/0067-notification-reconcile-MiPush-groups-cancels-and-channels.patch`：分组/取消/频道对齐。
- 核心类：`android_vendor_xiaomi_hyperos_compat/services/java/com/android/server/notification/MiPushNotificationBridge.java`，带测试 `tests/java/com/android/server/notification/MiPushNotificationBridgeTest.java`。
- 设备配置：`android_device_xiaomi_athens/mipush/athens-mipush.xml`（给 `com.xiaomi.xmsf` 省电/冻结白名单）、`overlay-mipush/frameworks/base/core/res/res/values/config.xml` 中 `config_enableMiPushNotificationForwarding=true`。
- 独立实现参考：`MiPushFramework/MiPushFramework`（已归档，GPL-3.0）及活跃 fork `NihilityT/MiPushFramework`（GPL-3.0，最后推送 2025-10）。GPL-3.0 有传染性，若参考其代码需评估许可证兼容。
- 结论：要做米家通知，优先在 xaga 的 Infinity-X ROM 里移植 Athens 的 NMS 桥 + RRO/白名单配置；纯独立 App 只能走 `NotificationListenerService` 兜底，无法恢复被系统拦截的 MiPush 通道。

### 2.2 原生自由窗口 / 小窗（已有完整补丁链）

`patches/topics/09-frameworks_base` 中：

- `0063-wm-reinstate-Athens-native-scaled-and-pinned-tasks.patch`
- `0064-wm-toggle-native-mini-windows-and-reuse-tasks.patch`：把调用方从 `com.miui.securitycenter` 换成开源 `com.libremobileos.freeform`，并处理任务复用与 mini window 切换。
- `0065-systemui-open-heads-up-in-native-Athens-freeform.patch`
- `0066-wm-finish-native-freeform-state-and-restore.patch`
- `0068-wm-keep-Athens-freeform-usable-with-rotation-and-IME.patch`
- `0074-wm-restore-phone-freeform-window-controls.patch`
- `0075-wm-enable-rounded-movable-phone-freeform.patch`：新增 `constrainAthensFreeformMove`，按稳定区限制拖动并处理圆角半径。
- `0078-wm-keep-phone-freeform-visible-during-drag.patch`
- `0079-wm-use-a-touch-oriented-Athens-window-caption.patch`
- `0080-wm-route-phone-freeform-transitions-to-HFCL.patch`

入口侧补丁：

- `patches/topics/24-packages_apps_GameSpace/0006-allow-the-game-sidebar-to-open-Athens-native-freeform.patch`
- `patches/topics/25-packages_apps_Launcher3/0004-allow-recents-to-open-Athens-native-freeform.patch`
- `patches/topics/28-packages_apps_LMOFreeform/0004-launch-Athens-sidebar-apps-in-native-freeform.patch`：给 `StartFreeformReceiver` 加 `com.libremobileos.permission.START_FREEFORM` 权限并用 `ActivityOptions` / `WINDOWING_MODE_FREEFORM` 启动。

结论：之前判断“小米式小窗只能从头写 LSPosed”已经过时；Athens 在 `frameworks/base` 与 SystemUI 有现成实现可学习。注意这些补丁是 Android 17 / `infinity-x-17` 代码基线，移植到 xaga 的 Infinity-X 4.3 需按版本改写。

### 2.3 耳机联动（手环/手表没有同等现成代码）

- 实现：`android_vendor_xiaomi_hyperos_compat/device/earbuds/src/com/xiaomi/bluetooth/earbuds/`，含 `EarbudsBackend.java`、`EarbudsService.java`、`MmaBackend.java`、`AirPodsBackend.java`。
- 协议文档：`android_device_xiaomi_athens/earbuds/README.md`；模块定义 `earbuds/Android.bp`（platform 签名、privileged、system_ext、JNI `libathens_earbuds_auth`）。
- Settings 侧 UI：`patches/topics/21-packages_apps_Settings/0006`～`0028`（噪声模式、自适应模式、电量、查找设备、Buds 6 功能）；蓝牙模块 `patches/topics/26-packages_modules_Bluetooth/0003-build-allow-the-Athens-earbuds-API-client.patch`。
- 已核对的协议要点（来自 README）：
  - 小米/红米 MMA：RFCOMM UUID `0000fd2d-0000-1000-8000-00805f9b34fb`，BLE 回退需已配对设备地址；认证状态 4 后才收发。
  - 降噪：`CMD_GET_DEVICE_CONFIG (243)` / `CMD_SET_DEVICE_CONFIG (242)` type 11，`[mode, level]`；模式 0 关、1 ANC、2 通透。
  - 电量：MMA `GetTargetInfo (2)` 初始快照 + `ReportDeviceStatus (14)` 更新，左/右/充电仓三路电量与充电位。
  - 也支持 / 兼容 AirPods 后端（`AirPodsBackend.java`）、1MORE/ZMI/Jieli 定义的第三方设备。
- **重要限制**：Xiaomi/Redmi 后端依赖从 406 原厂包提取的 `BluetoothExtension.apk` 与 `libxm_bluetooth.so`（`tools/prepare-earbuds.py` 会校验 SHA-256），SDK 本身不是开源；`Android.bp` 通过反射加载该 APK，并用 `libathens_earbuds_auth` 做认证。因此属于“开源适配层 + 原厂私有二进制”，不能打包进独立 App 再分发。
- AirPods 后端是纯开源实现，可作为独立 App 蓝牙耳机卡片先做的方向。
- 手环/手表：Athens 中没有对应开源同步服务；健康数据仍只能走系统蓝牙信息、通知摘要或 Health Connect 等公开能力。

### 2.4 账号 / NFC / 智能卡兼容（与之前的交通卡工作相关）

- `android_vendor_xiaomi_hyperos_compat/device/nfc/`：`account-compat`（`MiuiBuild`、`MiuiIntent`、`MiuiSettings`、`miui.os.Build` 等桩类）、`cta`（`AccountDeclaration`、`TsmConsentActivity`、`VaidProvider`）、`stock` 兼容层。
- `patches/topics/09-frameworks_base/0016-framework-adapt-Xiaomi-account-and-NFC-provider-comp.patch`
- `patches/topics/37-packages_modules_Nfc/0001`～`0003`：NFC APEX、轮询超时/看门狗。
- `patches/topics/22-device_xiaomi_athens/0017-nfc-declare-the-Athens-eSE-service.patch`

这些不是交通卡完整实现，但对在类原生上补齐小米账号/NFC 依赖有直接参考价值。

---

## 3. 社区妙享 / 推送参考（非官方，复用前逐个查许可证）

- `XFY9326/MiLinkNFC`（Gitee 镜像 https://gitee.com/XFY9326/MiLinkNFC，GitHub 同名；MIT）：模拟 NFC 一碰妙享，给出 `com.milink.service` 的屏幕镜像/内容流转 Intent 触发方式（`device` 0 TV / 1 PC / 2 CAR / 3 PAD 等）。
- LSPosed 模块 `com.gswxxn.unlockmilink`（小米不妙·享，https://modules.lsposed.org/module/com.gswxxn.unlockmilink/）：hook `com.milink.service`、`com.xiaomi.mirror`、`com.xiaomi.mi_connect_service`。
- LSPosed 模块 `io.github.qinwuse.milinkbridge`（MiLink Bridge，https://modules.lsposed.org/module/io.github.qinwuse.milinkbridge/）：hook `com.milink.service`，解除通知白名单等限制。
- 这些只能作为“如何触发/打通妙享服务”的行为参考，未见完整官方互联协议源码。

---

## 4. 对本项目的落地排序

1. **MiPush 通知桥**：在 ROM 侧移植 Athens 的 `MiPushNotificationBridge` + NMS 补丁 + `config_enableMiPushNotificationForwarding`，这是米家通知最直接的作业。
2. **自由窗口/小窗**：直接学习/移植 Athens `0063`～`0080` 补丁与 LMOFreeform 入口；不再从零写 LSPosed 悬浮窗。
3. **耳机**：先做可独立分发的 AirPods 后端；小米 MMA 需用户自有设备的原厂 APK/lib，只在个人 ROM 侧集成，不能进 GitHub 源码或调试包。
4. **妙享/互联**：继续以社区 Intent/LSPosed hook 为主，官方 SDK 仍是闭源，暂无完整开源替代。
5. **健康/手环/手表**：没有新发现的开源源码，维持原路线（系统蓝牙状态、通知摘要、快捷入口、Health Connect）。
6. **云端/中枢网关协议**：`ha_xiaomi_home` 只能读协议不能搬代码；如要做需完全重写并承担登录风控风险，优先级放后。