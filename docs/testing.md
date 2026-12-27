# 测试与验证记录（v0.2.0）

日期：2026-12-27

环境：云主机 Linux（JDK 21，Android SDK platform 37，build-tools 37.0.0，Gradle 9.6.0，AGP 9.4.1，Kotlin Compose 插件 2.4.21）；**无真机、无 adb、无模拟器**。

本记录分为「JVM 自动化测试」「APK 校验」「待真机验证」三部分；v0.1.0 的完整记录保留在 git 历史与本文件后续小节。

## 1. 复现命令

```bash
export JAVA_HOME=/path/to/jdk21
export ANDROID_HOME=/path/to/android-sdk
./gradlew --no-daemon clean :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

测试报告：`app/build/reports/tests/testDebugUnitTest/index.html`  
Lint 报告：`app/build/reports/lint-results-debug.html`  
APK：`app/build/outputs/apk/debug/app-debug.apk`

> 云主机因代理 CA 注入，JDK 默认 cacerts 不信任代理根证书；构建时通过命令行传入系统 trustStore：
> `-Dorg.gradle.jvmargs="-Xmx3584m -Dfile.encoding=UTF-8 -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Djavax.net.ssl.trustStorePassword=changeit"`。  
> 该配置不写入仓库 `gradle.properties`，避免影响其它构建环境。

## 2. v0.2.0 自动化测试结果

**总计 84 个测试，0 失败，0 错误，0 跳过。**

| 测试类 | 数量 | 关注点 | 结果 |
| --- | ---: | --- | --- |
| `MiioProtocolTest` | 14 | 黄金向量逐字节、编解码、边界、fuzz | ✅ |
| `MiniJsonTest` | 7 | JSON 解析/序列化、畸形输入、深度限制 | ✅ |
| `MiioCommandMapperTest` | 4 | miIO 方法映射与边界；Profile 覆盖与回退 | ✅ |
| `MiotPayloadsTest` | 5 | MIoT 云端报文构造 | ✅ |
| `DeviceReducerTest` | 10 | 状态机与随机序列不变量 | ✅ |
| `CommandCodecTest` | 3 | 指令字符串编解码 | ✅ |
| `DeviceRepositoryTest` | 12 | 乐观更新、串行、回滚、并发、soak、重复抑制、probe | ✅ |
| `DeviceHealthMonitorTest` | 2 | 周期巡检、离线/恢复、跳过演示设备、停止后不探测 | ✅ |
| `DevicePrefsCodecTest` | 5 | Token 加密往返、明文迁移、损坏容错、字段过滤 | ✅ |
| `SceneTest` | 5 | 场景模板、并发/串行、失败汇总、同设备动作顺序、缺失设备 | ✅ |
| `MiioDiscoveryTest` | 2 | 回环 UDP 广播发现、静默端口超时 | ✅ |
| `MiioUdpTransportTest` | 12 | 回环 UDP 协议端到端与异常路径 | ✅ |
| `EndToEndMiioTest` | 3 | 仓库→传输→真实 UDP→假设备全链路 | ✅ |
| **合计** | **84** | **全部通过** | ✅ |

### 2.1 v0.2 新增测试覆盖细节

**场景（`SceneTest`，5 个）**

- 模板动态生成：`回家` 对灯/空调/插座下发 `SetPower(true)`（3 项）；`离家` 对全部支持电源的 6 台演示设备下发 `SetPower(false)`；`影院` 只取「客厅」的电视与灯（无客厅设备时回退全部电视/灯），对电视下发开机 + 音量 25、对灯下发开机 + 亮度 20，卧室电视与空调不参与。
- 并行场景：3 台设备、1 台失败（模拟超时），传输层 `maxActive >= 2`；结果 `succeeded=2`、`failed=1` 且包含设备名称与原因；`summary()` 含「完成 2/3」；失败设备状态自动回滚，成功设备生效。
- 串行场景：`parallel=false` 时传输层 `maxActive == 1`，3 项全部成功。
- 同设备多动作：`SetPower(true)` + `SetVolume(25)` 严格按顺序下发并最终生效。
- 缺失设备：不调用传输层，直接汇总为「设备不存在」失败。

**在线巡检（`DeviceHealthMonitorTest`，2 个）**

- 使用 `kotlinx.coroutines.test` 虚拟时钟：初始延迟 200ms 触发首次巡检，只探测真实设备（跳过演示设备），设备离线后 `online=false` 且业务字段（电源/音量/频道）保持不变；下一周期设备恢复后 `online=true`；`stop()` 后再推进 3 秒不再产生探测。
- 仅演示设备时 `probeAll()` 不调用任何传输层 `probe`。

**Token 加密编解码（`DevicePrefsCodecTest`，5 个）**

- 注入可逆假加密器：`encode` 后原始 JSON 不含明文 Token，包含 `enc:v1:` 前缀；`decode` 还原设备字段一致且不标记迁移。
- 模拟 v0.1 旧数据（大写、冒号分隔的 Token 明文）：能够读出并标记 `needsMigration=true`，同时规范化为 32 位小写十六进制。
- 破坏密文前缀 / 非 JSON / 非法 Token：跳过对应条目，不崩溃。
- 演示设备、缺 host、缺 token：不写入持久化结果，仅保留有效真实设备。

**重复指令与 probe（`DeviceRepositoryTest`，新增 2 个，共 12 个）**

- 在途重复：用 `CompletableDeferred` 卡住第一次 `SetPower(false)`，此时再次下发同等指令立即返回 `TransportResult.Ok("重复操作已忽略")`，传输层调用次数仍为 1；放行后设备状态生效，再次下发可正常执行（调用次数变为 2）。
- `probe`：失败时只把 `online` 置 `false`，不清空电源/音量/频道；恢复时只更新 `online`/`updatedAt`。

**按型号映射（`MiioCommandMapperTest`，新增 1 个，共 4 个）**

- 自定义 `MiioDeviceProfile`（`modelPatterns=["MiTV-Master"]`）匹配 `xiaomi mitv-master 2026`（忽略大小写），电源开关值覆盖为 `start/stop`，静音/播放方法覆盖生效。
- 未知 model、空 model 不匹配任何 Profile，回退 `set_power` / `on` 等通用表。

**miIO 广播发现（`MiioDiscoveryTest`，2 个）**

- 复用 `FakeMiioDevice` 在 `127.0.0.1` 回环端口接收 hello 并回复 `deviceId=0x12345678`、`stamp=777`；`MiioDiscovery` 在 350ms 超时内发现 1 台设备，返回带端口的地址 `127.0.0.1:<port>`。
- 绑定一个不响应的回环 UDP 端口：250ms 超时后返回空列表、无异常，总耗时小于 2s。

### 2.2 v0.1 既有覆盖（全部继续通过）

- **协议正确性**：Python `hashlib.md5` + `openssl aes-128-cbc` 独立生成 80 字节黄金向量，Kotlin 编码逐字节一致；3000 随机字节 + 3000 变异包 fuzz 不抛异常；嵌套 200 层 JSON 被拒绝。
- **传输层**：回环假 miIO 设备覆盖握手、请求加密、句柄复用、stamp 推进、丢包重试、业务错误不重试、错误 Token 重试耗尽、静默端口超时、12 路并发、垃圾响应重握手。
- **仓库稳定性**：400 步确定性对拍（每 4 次失败 1 次）逐字段一致；1500 步 35% 失败率 soak，失败 100% 回滚且音量/亮度/频道保持合法范围；端到端 100 条指令连续往返状态一致。
- **状态机**：电源/静音/音量/亮度/频道/播放归约、能力与离线约束、冗余指令返回原实例、200×40 随机序列不变量。

## 3. APK 校验

- 文件：`app/build/outputs/apk/debug/app-debug.apk`，**23,334,076 字节**（约 23 MB）。
- SHA-256：`5631498d28e0f56724c68260ab43eebfca6046781a6c8549f0a78a350acfc713`。
- 构建：`:app:assembleDebug` 成功；versionCode 2 / versionName 0.2.0；包名 `io.github.wumisc.midevice`；minSdk 33 / targetSdk 37 / compileSdk 37。
- 外部调试包链接（不进入 GitHub 仓库）：https://aka.doubaocdn.com/s/UtdWqMwfQr
- 权限与 v0.1 相同：INTERNET、ACCESS_NETWORK_STATE、ACCESS_WIFI_STATE、CHANGE_WIFI_MULTICAST_STATE、NEARBY_WIFI_DEVICES(`neverForLocation`)。
- v0.1 已完成 `aapt2` / `apksigner` / `dexdump` 静态校验（组件、Widget 4×2 元数据、资源 ID、签名 v2）；v0.2 未改动 Manifest、权限、Widget 元数据与签名配置，沿用同一 debug 签名。

## 4. Lint

- `:app:lintDebug`：**0 errors，24 warnings**。
- 剩余警告均为非阻断类：依赖有新版本提示（Compose BOM、activity-compose、core-ktx、coroutines、Gradle）、widget 布局 `SmallSp(10sp)`、`NestedWeights`、`UseKtx` 等样式建议；v0.2 未新增 error。
- 新增代码已消除测试侧 `ExperimentalCoroutinesApi` 编译警告（`DeviceHealthMonitorTest` 添加 `@OptIn`）。

## 5. 待真机验证清单（云主机无法完成）

| 项 | 验证方法 | 预期 |
| --- | --- | --- |
| 安装与启动 | `adb install -r app-debug.apk`，打开「设备互联」 | 不闪退，6 台演示设备显示正常 |
| v0.1 既有交互 | 二级面板、小部件 4×2、QS 磁贴、系统设备控制面板 | 与 v0.1 清单一致，无回归 |
| Keystore Token 加密 | 添加真实设备 → 查看 `shared_prefs/midevice_devices.xml` → 杀进程重启 | 文件中 Token 为 `enc:v1:` 密文；重启后设备仍在且可控制；若从 v0.1 升级，旧明文自动迁移为密文 |
| 卸载/清数据预期 | 卸载重装后查看设备列表 | 旧设备配置清空（密钥随应用删除），需重新添加 |
| 快捷场景 | 主界面点「回家 / 离家 / 影院」 | 按钮短暂显示「执行中…」；关联设备按模板动作生效；失败设备回滚并在底部汇总失败项；执行中连点不重入 |
| 离线巡检 | 添加真实设备后断开设备电源/网络，等待 ≤35s，再恢复 | 断网后设备置灰离线、开关禁用；恢复后自动置为在线并可控制；观察后台耗电是否可接受 |
| 重复指令抑制 | 快速连点同一设备电源开关/小部件槽位 | 同一指令在途时只下发一次，后续请求被忽略，不出现状态抖动 |
| 局域网广播发现 | 同一 Wi‑Fi 下点「搜索局域网设备（miIO 广播）」 | 能列出设备 IP/deviceId，点选可填入 IP；若路由器拦截广播则提示未发现，仍可手动填 IP |
| 真实 miIO 设备 | 添加小米电视/小爱音箱 IP + Token | 握手成功、`miIO.info` 返回 model；`set_power`/`set_volume` 生效；把实测 model 与方法名填入 `DEFAULT_PROFILES` 后验证覆盖映射 |
| 持久化与安全 | 添加真实设备后杀进程重启；检查备份规则 | 设备仍在；Token 不进系统备份/换机迁移 |

后续真机阶段若发现问题，优先在 `MiioCommandMapper`（型号差异）、`MiioDiscovery`（广播/权限）、`DevicePrefs`/`AndroidKeystoreCipher`（密钥与解密）、`DeviceHubWidgetProvider` 与 `DeviceControlsService` 定位。