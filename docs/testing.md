# 测试与验证记录（v0.1.0）

日期：2026-12-21  
环境：云主机 Linux（JDK 21，Android SDK platform 37，build-tools 37.0.0，Gradle 9.6.0，AGP 9.4.1，Kotlin Compose 插件 2.4.21）；**无真机、无 adb、无模拟器**。  
因此本记录分为「JVM 自动化测试」「APK 静态校验」「待真机验证」三部分。

## 1. 复现命令

```bash
export JAVA_HOME=/path/to/jdk21
export ANDROID_HOME=/path/to/android-sdk
./gradlew --no-daemon clean assembleDebug testDebugUnitTest lintDebug
```

测试报告：`app/build/reports/tests/testDebugUnitTest/index.html`  
Lint 报告：`app/build/reports/lint-results-debug.html`  
APK：`app/build/outputs/apk/debug/app-debug.apk`

> 云主机因代理 CA 注入，JDK 默认 cacerts 不信任代理根证书；构建时通过命令行传入系统 trustStore：
> `-Dorg.gradle.jvmargs="-Xmx3584m -Dfile.encoding=UTF-8 -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Djavax.net.ssl.trustStorePassword=changeit"`。  
> 该配置不写入仓库 `gradle.properties`，避免影响其它构建环境。

## 2. 自动化测试结果

**总计 67 个测试，0 失败，0 错误，0 跳过，总耗时约 3.0s。**

| 测试类 | 数量 | 关注点 | 结果 |
| --- | ---: | --- | --- |
| `MiioProtocolTest` | 14 | 黄金向量逐字节、编解码、边界、fuzz | ✅ |
| `MiniJsonTest` | 7 | JSON 解析/序列化、畸形输入、深度限制 | ✅ |
| `MiioCommandMapperTest` | 3 | miIO 方法映射与边界 | ✅ |
| `MiotPayloadsTest` | 5 | MIoT 云端报文构造 | ✅ |
| `DeviceReducerTest` | 10 | 状态机与随机序列不变量 | ✅ |
| `CommandCodecTest` | 3 | 指令字符串编解码 | ✅ |
| `DeviceRepositoryTest` | 10 | 乐观更新、串行、回滚、并发、soak | ✅ |
| `MiioUdpTransportTest` | 12 | 回环 UDP 协议端到端与异常路径 | ✅ |
| `EndToEndMiioTest` | 3 | 仓库→传输→真实 UDP→假设备全链路 | ✅ |

### 2.1 协议正确性

1. **独立黄金向量**：用 Python `hashlib.md5` + `openssl enc -aes-128-cbc` 独立实现 miIO 报文加密与校验和，针对固定 token/deviceId/stamp/JSON 生成 80 字节报文：
   - `key = 6e8311168ee16d6aa1aa48c64145003c`
   - `iv  = 6f434fa9acd75da73e5fb999f641cda2`
   - 报文 hex 起始 `2131005000000000010203041122334452aca171bdb481f871a61ad32ebc35bd...`
   - Kotlin 实现 `MiioProtocol.encodeRequest` 输出与黄金向量**逐字节一致**，`decodeResponse` 可正确解回 JSON。
2. **畸形包容错**：错误 magic、错误校验和、密文篡改、截断、错误 token、超长/过短 length、全零/全 FF deviceId 的 hello 均返回 `Invalid`/`null`，不抛出异常。
3. **Fuzz**：3000 个随机字节包 + 3000 个对有效包的随机变异包，`decodeResponse`/`parseHeader`/`parseHello` 全部无异常。
4. **JSON 安全**：嵌套 200 层输入抛出 `MiniJsonException("nesting too deep")`，不会栈溢出；非法 JSON 及不支持类型（NaN/Infinity/非字符串 key）均被拒绝。

### 2.2 传输层与回环集成

本地 `DatagramSocket(127.0.0.1:0)` 假 miIO 设备完整实现「收 hello → 回 deviceId/stamp → 收请求 → 用 MiioProtocol 反向验签解密 → 回加密响应」，覆盖：

- 正常 `set_power ["on"/"off"]`、`set_volume`、`set_mute`、`miIO.info`；
- 首次握手后复用句柄不再发 hello；stamp 随注入时钟推进（0s → 1000，3.5s → 1003）；
- 丢弃 1 次 hello + 1 次请求后重试成功；
- 设备业务错误（`error` 对象）**不重试**（只发 1 次请求，返回 `设备错误: boom`，`retryable=false`）；
- 错误 token：3 次尝试均无有效请求，耗时受超时上限约束（<3s）；
- 响应 payload 为垃圾文本 → 判定 `json parse failed` → 失效句柄重新握手 → 重试成功；
- 静默 UDP 端口：`timeoutMs=80, maxRetries=1` 两次握手超时后失败，耗时远小于 3s；
- 12 路并发 `send` 全部成功，12 条请求参数全部到达；
- 缺失 IP / 非法 Token / 非法主机名快速失败，不发起网络请求。

### 2.3 仓库并发与稳定性

- **乐观更新**：传输层 `send()` 被调用时仓库已是新状态（volume 75）；成功事件与失败事件均能送达订阅者。
- **失败回滚**：传输返回失败或抛异常时，设备状态与指令前快照完全相等（`data class` 全字段比较）。
- **串行化**：同一设备 12 个并发指令，传输层统计最大并发 `maxActive == 1`，无交错；不同设备可并行。
- **确定性对拍**：每 4 次请求失败 1 次的传输层，连续 400 步随机指令；每一步成功用 `DeviceReducer` 镜像推进，失败保持原状态，400 步逐字段比对全部一致，失败事件 100 次。
- **Soak**：`DemoTransport(failureRate=0.35)` 1500 步随机指令跨 6 台设备；失败步骤 100% 回滚，所有状态字段保持合法范围（音量/亮度 0–100，频道 1–9999），`成功+失败=1500`，失败事件数与失败结果数相等。
- **端到端**：`DeviceRepository + MiioUdpTransport + 真实回环 UDP + FakeMiioDevice` 100 条指令连续往返，每一步状态与预期完全一致；业务错误回滚、静默端口超时回滚均通过。

### 2.4 状态机与边界

- 关机自动将 `playing=false`，重新开机保持停止；关机后 `TogglePlay`/`ToggleMute` 的约定（播放需开机、静音不依赖开机）有测试固化。
- 音量/亮度/频道越界输入全部钳制；冗余指令（重复开机、已在 0 调低音量、已在 100 调高）返回原对象不触发无意义更新。
- 离线设备除 `Refresh` 外忽略所有指令；不支持的指令按能力表忽略。
- 200 轮 × 40 步随机设备/指令序列不变量检查通过。

## 3. APK 静态校验（`aapt2` / `apksigner` / `dexdump`）

- 包信息：`package name='io.github.wumisc.midevice' versionCode='1' versionName='0.1.0'`，`minSdkVersion 33`，`targetSdkVersion 37`，`compileSdk 37`，应用名「设备互联」。
- 权限：INTERNET、ACCESS_NETWORK_STATE、ACCESS_WIFI_STATE、CHANGE_WIFI_MULTICAST_STATE、NEARBY_WIFI_DEVICES(`neverForLocation`)；无危险权限。
- 组件与声明（从 APK `AndroidManifest.xml` 反编译核对）：
  - `io.github.wumisc.midevice.ui.MainActivity`：exported=true，MAIN/LAUNCHER；
  - `io.github.wumisc.midevice.receiver.DeviceCommandReceiver`：exported=false；
  - `io.github.wumisc.midevice.widget.DeviceHubWidgetProvider`：exported=true，APPWIDGET_UPDATE + `REFRESH_WIDGET`，`android.appwidget.provider=@xml/device_hub_widget_info`；
  - `io.github.wumisc.midevice.qs.DeviceHubTileService`：exported=true，`BIND_QUICK_SETTINGS_TILE`，ACTIVE_TILE=true / TOGGLEABLE_TILE=false；
  - `io.github.wumisc.midevice.controls.DeviceControlsService`：exported=true，`BIND_CONTROLS`，`META_DATA_PANEL_ACTIVITY=.ui.MainActivity`。
- Widget 元数据（从 APK 资源表反编译核对）：`minWidth=250dp`、`minHeight=110dp`、`targetCellWidth=4`、`targetCellHeight=2`、`resizeMode=0x3`、`initialLayout`/`previewLayout=widget_device_hub`、`updatePeriodMillis=0`。
- 资源：`res/layout/widget_device_hub.xml`、`res/xml/device_hub_widget_info.xml`、`res/xml/data_extraction_rules.xml` 及所有 widget 控件 ID（`widget_root`、`widget_status`、`slot1..3` 与 glyph/name/state）均存在。
- DEX：`dexdump` 确认 `MiDeviceApp`、`DeviceHubWidgetProvider`、`DeviceHubTileService`、`DeviceControlsService`、`DeviceCommandReceiver`、`MiioProtocol`、`MiioUdpTransport`、`DeviceRepository` 等类均已打包。
- 签名：`apksigner verify --verbose` 通过，APK Signature Scheme v2=true，1 个签名者（共用 debug.keystore）。
- 备份安全：`allowBackup=false` 且 `dataExtractionRules` 排除所有 `sharedpref`（设备 Token 不进云备份/换机迁移）。

## 4. Lint

- `:app:lintDebug`：**0 errors，24 warnings**。
- 已消除的错误：`TileService.startActivityAndCollapse` API 34 重载检查（按 `Build.VERSION_CODES.UPSIDE_DOWN_CAKE` 分支，API 33 走旧重载并局部 `@SuppressLint`）。
- 剩余警告均为非阻断类：依赖有新版本提示（Compose BOM、activity-compose、core-ktx、coroutines、Gradle）、widget 布局 `SmallSp(10sp)`、`NestedWeights`、`UseKtx` 等样式建议。

## 5. 待真机验证清单（云主机无法完成）

| 项 | 验证方法 | 预期 |
| --- | --- | --- |
| 安装与启动 | `adb install -r app-debug.apk`，打开「设备互联」 | 不闪退，6 台演示设备显示正常 |
| 二级面板 | 点卡片槽位/列表设备 | 底部弹层显示，电源/音量/静音/频道/播放/亮度可操作，状态即时变化 |
| 失败回滚提示 | 演示传输层延迟 40–160ms，可观察乐观更新；断网/错误设备触发 Snackbar | 失败后状态回滚并提示原因 |
| 4×2 小部件 | 长按桌面 → 小组件 → 设备互联 4×2 | 显示 3 槽位与在线数，点槽位切换电源，点卡片打开对应面板 |
| QS 磁贴 | 编辑快捷设置添加「设备互联」 | 显示在线数，点按切换首台在线设备电源 |
| 系统设备控制面板 | 电源菜单设备控制区域 | 灯具亮度滑块、其它设备开关，操作后状态同步 |
| 真实 miIO 设备 | 添加小米电视/小爱音箱 IP + Token | 握手成功、`set_power`/`set_volume` 生效；按型号修正特殊方法名 |
| 持久化 | 添加真实设备后杀进程重启 | 设备仍在；Token 不出现在系统备份中 |

后续真机阶段若发现问题，优先在 `MiioCommandMapper`（型号差异）、`DeviceHubWidgetProvider`（Launcher 尺寸/点击）与 `DeviceControlsService`（ROM 对电源菜单设备控制的定制）三处定位。