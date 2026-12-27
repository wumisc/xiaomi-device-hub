# 设备互联（xiaomi-device-hub）

类原生 Android 上的小米设备互联实验工程 —— **澎湃 OS 4 风格 4×2 桌面小部件 + 二级控制面板 + 通知栏磁贴 + 系统设备控制面板 + 局域网 miIO 直连**。

- 包名：`io.github.wumisc.midevice`
- 版本：`v0.2.0`（versionCode 2，实验性）
- 平台：Android 13+（minSdk 33，compileSdk / targetSdk 37），Kotlin + Jetpack Compose（Material 3）
- 仓库策略：**只提交源码，不提交 APK / 带 APK 的包**；调试包见下方单独说明

> 非官方个人项目，与小米公司无关；仅用于类原生系统上的设备互联体验研究与学习。

---

## 现在能做什么

| 能力 | 状态 | 说明 |
| --- | --- | --- |
| 4×2 桌面小部件（澎湃 OS 4 风格） | ✅ 已实现，待真机验证 | 纯 `RemoteViews` 布局，`targetCellWidth=4` / `targetCellHeight=2`，展示 3 个快捷设备槽位 + 在线数；点槽位直接开关电源，点卡片主体打开二级面板 |
| 二级控制面板（App 内底部弹层） | ✅ 已实现，待真机验证 | 点按小部件/列表设备弹出：电源、音量（滑块 ±5）、静音、频道 ±、播放/暂停、亮度；指令失败自动回滚并 Snackbar 提示 |
| 快捷场景（v0.2） | ✅ 单测通过，待真机验证 | 动态生成「回家 / 离家 / 影院」：同设备动作串行、跨设备默认并发；失败自动回滚并汇总到 Snackbar；执行中防止重复点按 |
| 离线巡检 / 在线状态（v0.2） | ✅ 单测通过，待真机验证 | `DeviceHealthMonitor` 启动 5s 后首次巡检、之后每 30s 对所有真实设备并发 `miIO.info`；只更新在线状态，不覆盖业务字段；失败自动标记离线，恢复后自动置在线 |
| 重复指令抑制（v0.2） | ✅ 单测通过 | 同一设备已有相同指令在排队/执行时，立即返回「重复操作已忽略」，避免小部件/磁贴/面板连点重复下发 |
| Token 加密存储（v0.2） | ✅ 编解码单测通过，待真机验证 Keystore | Token 使用 Android Keystore AES-256-GCM 加密后保存（`enc:v1:` 前缀）；v0.1 明文 Token 启动时自动迁移；解密失败条目跳过且不覆盖旧配置 |
| 局域网 miIO 广播发现（v0.2） | ✅ 回环测试通过，待真机局域网验证 | 向 `255.255.255.255:54321` 与各网卡广播地址发 hello，持 `MulticastLock` 收回复，展示 IP/deviceId 并点选填入；发现不返回 Token，仍需手填 |
| 按型号 miIO 映射框架（v0.2） | ✅ 单测通过，默认表为空 | `MiioDeviceProfile` 可按 `model` 子串（忽略大小写）覆盖方法与开关值；未验证型号不猜测，全部回退通用方法表；真机确认 `miIO.info` 的 model 后填入 `DEFAULT_PROFILES` |
| 快捷设置磁贴（QS Tile） | ✅ 已实现，待真机验证 | 显示在线数与激活态；点按切换首台在线设备的电源；无设备时打开 App |
| 系统「设备控制」面板（Android 11+ 电源菜单） | ✅ 已实现，待真机验证 | 通过 `ControlsProviderService` 发布每台设备：灯具为亮度滑块，其余为开关；状态随仓库实时刷新 |
| 局域网 miIO 直连（UDP 54321） | ✅ 协议/传输/回环集成测试通过，待真机设备联调 | 纯 Kotlin：hello 握手、AES-128-CBC、MD5 校验、重试、超时、句柄缓存 |
| 演示设备（无需真实设备即可体验 UI/交互） | ✅ | 首次启动内置 6 台演示设备，模拟 40–160ms 延迟；可直接体验完整交互链路 |
| 添加真实局域网设备 + 持久化 | ✅ | 填写名称/房间/类型/IP/32 位 Token，或点「搜索局域网设备」自动填入 IP；`SharedPreferences` 保存，已排除系统备份与换机迁移 |
| MIoT 云端协议层（OAuth + 云端控制） | 🧩 仅报文构造器 | `MiotPayloads` / `MiotSpecs` 已按 miot-spec 格式写好 `get_properties` / `set_properties` 构造，尚未接入小米账号 OAuth 与云端长连接 |

### 调试包（仅用于体验测试，不在 GitHub 发布）

- 链接（v0.2.0）：https://aka.doubaocdn.com/s/UtdWqMwfQr
- 文件：`app-debug.apk`（23,334,076 字节，约 23 MB，debug 签名，v0.2.0）
- SHA-256：`5631498d28e0f56724c68260ab43eebfca6046781a6c8549f0a78a350acfc713`
- 历史版本 v0.1.0：https://aka.doubaocdn.com/s/FWZQ2s0FJ7（SHA-256 `8c7545696b185c3c12507f016b6863f5e1b9f3b97c65c18e4455f14003c66d11`）

> 调试包仅用于真机安装体验；GitHub 仓库不包含任何 APK 产物。后续真机联调后如发版，完整包也只走外部链路并在 README 记录校验值。

---

## 使用方法

1. 安装调试包并打开「设备互联」，默认有 6 台演示设备，点卡片/列表里的设备即可体验二级控制面板。
2. **桌面小部件**：长按桌面空白处 → 小组件 → 找到「设备互联 4×2」拖到桌面。
   - 点设备槽位：直接下发电源切换指令（离线/不支持时打开控制面板）；
   - 点卡片其他区域：打开 App 并自动弹出首选设备的二级控制面板。
3. **通知栏磁贴**：下拉通知栏 → 编辑快捷设置 → 把「设备互联」拖进磁贴区。
4. **系统设备控制面板**：Android 11+ 的电源菜单「设备控制」区域（部分 ROM 需在设置里开启设备控制）。
5. **快捷场景**：主界面「快捷场景」点「回家 / 离家 / 影院」执行；影院场景优先控制「客厅」的电视与灯（没有客厅设备时回退全部电视/灯），结果会在底部汇总提示。
6. **添加真实设备**：App 右上角「＋ 设备」→ 填写名称、房间、类型、IP（可带 `:端口`）、32 位 Token。
   - 可点「搜索局域网设备（miIO 广播）」发现同网段设备，点选自动填入 IP（Token 仍需手动填写）；
   - Token 可在米家 App 设备详情查看局域网协议信息，或参考 `python-miio` 的 `miiocli device --ip <ip> --token <token> info` 验证连通性；
   - Token 属于设备控制凭据，请勿外泄；v0.2 起使用 Android Keystore AES-256-GCM 加密保存，并已从云备份/换机迁移中排除。卸载重装或清除应用数据会清除 Keystore 密钥，需重新添加设备。
7. **在线状态**：真实设备会每 30 秒自动探测一次，离线设备在列表中置灰并禁止控制；设备恢复供电/网络后会自动重新标为在线。

---

## 工程结构

```text
xiaomi-device-hub/
├── app/src/main/java/io/github/wumisc/midevice/
│   ├── MiDeviceApp.kt                 # Application：仓库单例、演示/真实传输层路由、巡检、小部件刷新、广播发现
│   ├── model/
│   │   ├── Device.kt                  # 设备模型、能力、指令、DeviceReducer 纯函数状态机
│   │   └── Scene.kt                   # 场景模型、结果汇总、回家/离家/影院模板
│   ├── transport/
│   │   ├── DeviceTransport.kt         # 传输层接口 + TransportResult
│   │   ├── demo/DemoTransport.kt      # 演示/压测传输层（延迟 + 可配置失败率）
│   │   └── miio/                      # miIO 局域网协议实现
│   │       ├── MiniJson.kt            # 纯 Kotlin JSON（带深度限制，单测不依赖 org.json）
│   │       ├── MiioProtocol.kt        # 报文头/校验和/AES/hello/请求编码/响应解码
│   │       ├── MiioCommandMapper.kt   # 设备指令 -> miIO 方法 + 按型号映射框架
│   │       ├── MiioDiscovery.kt       # 局域网 miIO 广播发现
│   │       └── MiioUdpTransport.kt    # UDP 54321 传输：握手、重试、超时、句柄缓存
│   ├── data/
│   │   ├── DeviceRepository.kt        # StateFlow 仓库：乐观更新 + 按设备串行 + 失败回滚 + 场景 + 重复抑制
│   │   ├── DeviceHealthMonitor.kt     # 30s 周期在线巡检
│   │   ├── DemoDevices.kt             # 内置演示设备种子（在 DeviceRepository.kt 内）
│   │   ├── DevicePrefs.kt             # 真实设备配置持久化（接入 Keystore 加密）
│   │   ├── DevicePrefsCodec.kt        # Token 加密编解码（enc:v1:）与旧明文迁移
│   │   ├── SecretCipher.kt            # 加解密接口（便于单测注入）
│   │   └── AndroidKeystoreCipher.kt   # Android Keystore AES-256-GCM
│   ├── miot/MiotPayloads.kt           # MIoT 云端报文构造（get/set_properties）与属性表
│   ├── receiver/CommandCodec.kt       # 指令编解码 + DeviceCommandReceiver
│   ├── widget/DeviceHubWidgetProvider.kt  # 4×2 桌面小部件
│   ├── qs/DeviceHubTileService.kt     # 快捷设置磁贴
│   ├── controls/DeviceControlsService.kt  # 系统设备控制面板（ControlsProviderService）
│   └── ui/
│       ├── MainActivity.kt            # 边到边 Activity，处理小部件/控制面板打开请求
│       ├── DeviceHubScreen.kt         # Compose 主界面 + 4×2 卡片 + 快捷场景 + 二级面板 + 添加/发现设备
│       └── theme/Theme.kt             # 深色主题
├── app/src/test/java/...              # 84 个 JVM 单元/集成测试
├── docs/testing.md                    # 测试矩阵与结果记录
├── docs/roadmap.md                    # 后续适配路线（健康/穿戴/米家通知/自由窗口/分屏）
├── gradle/, gradlew, build.gradle, settings.gradle
└── debug.keystore                     # 公共 debug 签名（与其它自用工程共用）
```

数据流：

```text
Widget / Tile / Controls / UI
        │  （PendingIntent / dispatch / Compose 回调）
        ▼
DeviceRepository.execute(id, command)
        │  1. Mutex 按设备串行
        │  2. DeviceReducer 乐观更新 StateFlow -> UI/小部件立即反馈
        │  3. 调 DeviceTransport.send()
        ├── 成功：online=true + 广播 CommandSucceeded
        └── 失败：回滚到指令前快照 + 广播 CommandFailed（UI Snackbar）
                │
                ▼
     ┌──────────┴──────────┐
DemoTransport        MiioUdpTransport ── UDP 54321 ── 小米设备
(延迟/故障注入)       (hello + AES + MD5 + 重试)
```

---

## miIO 局域网协议实现说明

协议细节对照 `python-miio` 与 `node-miio` 源码交叉核对，并用 Python `hashlib` + `openssl aes-128-cbc` 独立生成的黄金向量校验过：

- **报文头（32 字节，大端）**：`magic(2)=0x2131`、`length(2, 含头)`、`unknown(4)`、`deviceId(4)`、`stamp(4)`、`checksum(16)`
- **hello 发现包**：`length=32`，`bytes[4..31]` 全 `0xFF`；回复包头部带 `deviceId` 与 `stamp`
- **加密**：`AES-128-CBC/PKCS7`；`key = MD5(token)`，`iv = MD5(key + token)`
- **校验和**：`MD5(header[0..16] + token + encryptedPayload)`
- **请求 stamp**：握手 `stamp` + 经过秒数；响应/超时后刷新句柄与时间基准
- **重试策略**：网络异常/超时/畸形响应/校验失败 → 最多重试 `maxRetries` 次并失效句柄重新握手；设备业务错误（`error` 对象）不重试
- **容错**：所有畸形/截断/超长/解密失败/JSON 解析失败一律返回 `MiioDecodeResult.Invalid`，不抛异常；单测覆盖 6000 次随机字节与变异包 fuzz

指令映射（`MiioCommandMapper`）：

| 指令 | miIO 方法 | 备注 |
| --- | --- | --- |
| 电源开关 | `set_power ["on"/"off"]` | 通用 |
| 音量设置/加减 | `set_volume [n]` | 通用；步进 5，0–100 |
| 亮度 | `set_bright [n]` | 灯具通用；0–100 |
| 刷新/探测 | `miIO.info []` | 通用 |
| 静音切换 | `set_mute [bool]` | 不同电视/音箱固件命名不一；可通过 `MiioDeviceProfile` 按型号覆盖 |
| 频道设置/加减 | `set_channel [n]` | 同上 |
| 播放/暂停 | `set_playing [bool]` | 同上 |

> 说明：不同型号的小米电视/小爱音箱支持的方法名与参数存在差异。v0.2 已提供 `MiioDeviceProfile(modelPatterns, powerMethod/on/off, volumeMethod...)` 按型号覆盖框架；未验证型号不硬编码猜测，全部回退通用表。真机 `miIO.info` 确认 `model` 后，把 Profile 填入 `MiioCommandMapper.DEFAULT_PROFILES` 即可，不需改调用方。

---

## 构建与测试

环境要求：

- JDK 21（`JAVA_HOME`）
- Android SDK：platform `android-37.0`、build-tools `37.0.0`（`ANDROID_HOME` 指向 SDK 根目录）
- Gradle Wrapper 9.6.0（已随仓库提供，AGP 9.4.1 + Kotlin Compose 插件 2.4.21）

```bash
export JAVA_HOME=/path/to/jdk21
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleDebug testDebugUnitTest lintDebug
```

- 调试 APK 输出：`app/build/outputs/apk/debug/app-debug.apk`
- 若构建机有自定义 CA（如代理/云环境），可在命令行附加：
  `-Dorg.gradle.jvmargs="-Xmx3584m -Dfile.encoding=UTF-8 -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Djavax.net.ssl.trustStorePassword=changeit"`

### 本轮验证结果（2026-12-27，云主机 Linux，无真机/无 adb）

| 项目 | 结果 |
| --- | --- |
| `:app:assembleDebug` | ✅ BUILD SUCCESSFUL，`app-debug.apk` 23,334,076 字节 |
| `:app:testDebugUnitTest` | ✅ **84 tests, 0 failures, 0 errors, 0 skipped**（见下表） |
| `:app:lintDebug` | ✅ 0 errors，24 warnings（依赖新版本提示、`SmallSp`、`NestedWeights` 等样式类提示） |
| APK 校验 | ✅ 包名 `io.github.wumisc.midevice`、versionCode 2 / versionName 0.2.0、minSdk 33 / target 37；SHA-256 已记录在上方调试包信息 |
| Android Keystore | ⚠️ 云主机无 Android 运行时，`AndroidKeystoreCipher` 仅完成编译与接口/编解码单测，真机加解密与旧 Token 迁移待验 |

单测明细：

| 测试类 | 数量 | 覆盖内容 |
| --- | ---: | --- |
| `MiioProtocolTest` | 14 | Token 清洗/校验、hello 布局、key/iv 黄金向量、编码报文与黄金向量逐字节一致、响应解析/去尾零、错误对象、损坏包拒绝、长度边界、hello 校验、3000 随机字节 + 3000 变异包 fuzz 不抛异常 |
| `MiniJsonTest` | 7 | 基础类型/转义/Unicode/嵌套往返、非法 JSON 拒绝、深度限制防栈溢出、不支持类型拒绝 |
| `MiioCommandMapperTest` | 4 | 全指令到 miIO 方法的映射与边界钳制；按型号 Profile 覆盖方法/开关值、大小写不敏感匹配、未知型号/空 model 回退通用表 |
| `MiotPayloadsTest` | 5 | MIoT `get_properties`/`set_properties` 报文结构、指令编码、未支持指令返回 null |
| `DeviceReducerTest` | 10 | 电源/静音/音量/亮度/频道/播放状态归约、能力与离线约束、冗余指令返回原实例、200×40 随机序列不变量 |
| `CommandCodecTest` | 3 | 17 种指令编码往返、越界值钳制、非法串拒绝 |
| `DeviceRepositoryTest` | 12 | 乐观更新、传输层看到已更新状态、失败/异常回滚与事件、未知设备、离线设备成功置在线、同设备 Mutex 串行（maxActive=1）、不同设备并发、400 步一致性对拍、1500 步 35% 失败率 soak；v0.2 新增：在途重复指令抑制且完成后可再次执行、`probe` 只更新在线状态不碰业务字段 |
| `DeviceHealthMonitorTest` | 2 | 虚拟时钟推进：仅探测真实设备、跳过演示设备；首次探测失败置离线、恢复后置在线；停止后不再探测 |
| `DevicePrefsCodecTest` | 5 | Token 加密往返且序列化不含明文；旧版明文（含大小写/冒号分隔）读取并标记迁移且规范化；损坏密文/坏 JSON/非法 Token 跳过不崩溃；演示设备与缺字段条目不落盘 |
| `SceneTest` | 5 | 回家/离家/影院动态模板（影院只取客厅电视/灯）；并发场景失败汇总与回滚；串行场景 maxActive=1；同设备多动作保持顺序；缺失设备报失败 |
| `MiioDiscoveryTest` | 2 | 回环 UDP 假设备发现（deviceId/stamp/IP/端口）；静默端口在超时内返回空列表不抛异常 |
| `MiioUdpTransportTest` | 12 | 回环 UDP 假设备端到端：握手/加密请求字段、复用句柄不再握手、stamp 随时钟推进、丢 hello/丢请求重试、设备业务错误不重试、错误 Token 重试耗尽、`probe` 走 `miIO.info`、非法输入快速失败、静默端口超时、12 路并发全部成功、垃圾响应重握手机制、不同 host 独立句柄 |
| `EndToEndMiioTest` | 3 | `DeviceRepository -> MiioUdpTransport -> 真实回环 UDP -> FakeMiioDevice` 端到端：成功更新/业务错误回滚/恢复、静默端口超时回滚、100 条指令连续往返与状态对拍 |
| **合计** | **84** | **全部通过** |

### 当前无法在云主机完成、留待真机阶段的验证

- 真机安装、启动、Compose 界面渲染与交互手感（云主机无 Android 设备/adb）；
- Android Keystore 真机加密/解密、v0.1 明文 Token 自动迁移、卸载重装后的预期失效行为；
- 局域网 miIO 广播发现的真机有效性（`MulticastLock`、路由器是否拦截广播、Android 13+ 权限行为）；
- 快捷场景按钮、失败汇总 Snackbar、离线置灰与 30s 巡检的实际观感/耗电；
- 原生 Launcher 上 4×2 小部件的实际尺寸、圆角裁切、点按区域与刷新；
- 通知栏 QS 磁贴添加、状态切换；
- 电源菜单「设备控制」面板的卡片展示、滑块/开关回调；
- 真实小米电视/小爱音箱/灯具的 miIO 握手、方法名与参数适配（用于填充 `DEFAULT_PROFILES`）；
- SystemUI 级深度联动（见 `docs/roadmap.md`）。

---

## 后续路线

见 [`docs/roadmap.md`](docs/roadmap.md)，开源来源核查见 [`docs/open-source-references.md`](docs/open-source-references.md)，概要：

1. **设备互联增强**：MIoT 云端/中枢网关协议独立重写（`ha_xiaomi_home` 仅限 HA 非商业用途，只能读协议不能搬代码）、按型号 miIO 映射真机数据填充、小部件 4×2 尺寸自适应/多页、场景自定义。
2. **米家通知转发**：Athens 已有 Apache-2.0 的 `MiPushNotificationBridge` + NMS 补丁 + `config_enableMiPushNotificationForwarding` 配置，可优先移植到 ROM 侧。
3. **穿戴/耳机联动**：Athens 有开源 `EarbudsService` / `AirPodsBackend` / `MmaBackend`；AirPods 可迁入独立 App，小米 MMA 依赖原厂 `BluetoothExtension.apk`/`libxm_bluetooth.so`，只适合自有设备 ROM 集成。
4. **自由窗口 / 分屏**：AOSP `enable_freeform_support`、`--windowingMode 5` 已验证可用；Athens 现有 `0063`～`0080` 补丁覆盖原生小窗缩放/拖动/圆角/标题栏，可直接学习移植。
5. **小米健康**：暂无公开源码或数据接口，仅能做系统蓝牙状态、通知摘要、快捷入口或 Health Connect 只读展示。

---

## 参考与致谢

- [XiaoMi/ha_xiaomi_home](https://github.com/XiaoMi/ha_xiaomi_home)：MIoT 协议研究参考（许可证仅限 Home Assistant 非商业用途，不用于复制代码）
- [python-miio](https://github.com/rytilahti/python-miio)、[node-miio](https://github.com/aholstenson/miio)：局域网 miIO 协议实现对照
- [YuanHuakk/athens_manifest](https://github.com/YuanHuakk/athens_manifest)、[android_vendor_xiaomi_hyperos_compat](https://github.com/YuanHuakk/android_vendor_xiaomi_hyperos_compat)、[android_device_xiaomi_athens](https://github.com/YuanHuakk/android_device_xiaomi_athens)（Apache-2.0）：MiPush 桥、自由窗口、耳机后端/协议、账号/NFC 兼容
- [MiPushFramework](https://github.com/MiPushFramework/MiPushFramework) / [NihilityT/MiPushFramework](https://github.com/NihilityT/MiPushFramework)（GPL-3.0）：系统级 MiPush 实现参考
- [XFY9326/MiLinkNFC](https://github.com/XFY9326/MiLinkNFC)（MIT）：妙享 NFC 触发方式参考
- Android 官方 API：`AppWidgetProvider`、`TileService`、`ControlsProviderService`

## 更新记录

- **v0.2.0**（2026-12-27）：设备互联离线增强版。新增快捷场景（回家/离家/影院，同设备串行、跨设备并发、失败汇总）、30s 在线巡检与自动恢复、在途重复指令抑制、Android Keystore AES-256-GCM Token 加密与旧明文自动迁移、miIO 广播发现（MulticastLock）、按型号 miIO 映射框架（默认空表，不猜测未验证型号）；UI 加入场景卡片与局域网搜索；单测从 67 增至 84 个全部通过，Lint 0 error，调试 APK 已构建并记录 SHA-256。
- **v0.1.0**（2026-12-21）：首个可编译/可单测版本。完成 4×2 小部件、二级控制面板、QS 磁贴、系统设备控制面板、局域网 miIO 协议与 UDP 传输、演示传输层、仓库乐观更新/串行/回滚、设备持久化、MIoT 报文构造层；67 个单测/集成测试通过；Lint 0 error；调试 APK 静态校验通过。