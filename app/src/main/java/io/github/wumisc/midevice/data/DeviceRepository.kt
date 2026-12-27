package io.github.wumisc.midevice.data

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.model.DeviceReducer
import io.github.wumisc.midevice.model.DeviceScene
import io.github.wumisc.midevice.model.SceneAction
import io.github.wumisc.midevice.model.SceneFailure
import io.github.wumisc.midevice.model.SceneResult
import io.github.wumisc.midevice.transport.DeviceTransport
import io.github.wumisc.midevice.transport.TransportResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

sealed interface RepoEvent {
    data class CommandFailed(val deviceId: String, val deviceName: String, val command: DeviceCommand, val reason: String) : RepoEvent
    data class CommandSucceeded(val deviceId: String, val command: DeviceCommand, val message: String) : RepoEvent
}

/**
 * 设备状态仓库：
 *  - 对外暴露不可变设备列表 StateFlow；
 *  - 每条指令按设备串行（Mutex），先乐观归约更新 UI，再调用传输层；
 *  - 传输失败时回滚到指令前状态并广播失败事件，保证界面与设备最终一致。
 */
class DeviceRepository(
    private val transportFor: (Device) -> DeviceTransport,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _devices = MutableStateFlow<List<Device>>(emptyList())
    val devices: StateFlow<List<Device>> = _devices.asStateFlow()

    private val _events = MutableSharedFlow<RepoEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<RepoEvent> = _events.asSharedFlow()

    private val locks = ConcurrentHashMap<String, Mutex>()
    /** 每台设备正在排队/执行中的指令集合，用于抑制小部件/磁贴/面板的重复点击。 */
    private val pendingCommands = ConcurrentHashMap<String, MutableSet<DeviceCommand>>()

    fun setDevices(devices: List<Device>) {
        _devices.value = devices
    }

    fun addDevice(device: Device) {
        _devices.update { list ->
            if (list.any { it.id == device.id }) list.map { if (it.id == device.id) device else it }
            else list + device
        }
    }

    fun removeDevice(id: String) {
        _devices.update { list -> list.filterNot { it.id == id } }
    }

    fun updateDevice(id: String, transform: (Device) -> Device) {
        _devices.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    suspend fun execute(deviceId: String, command: DeviceCommand): TransportResult {
        val pending = pendingCommands.computeIfAbsent(deviceId) { ConcurrentHashMap.newKeySet() }
        if (!pending.add(command)) {
            return TransportResult.Ok("重复操作已忽略")
        }
        try {
            val mutex = locks.computeIfAbsent(deviceId) { Mutex() }
            return mutex.withLock {
                val before = _devices.value.firstOrNull { it.id == deviceId }
                    ?: return@withLock TransportResult.Failure("设备不存在", retryable = false)
                val optimistic = DeviceReducer.reduce(before, command, now())
                replace(optimistic)

                val transport = transportFor(before)
                val result = try {
                    transport.send(before, command)
                } catch (e: Exception) {
                    TransportResult.Failure("内部错误: ${e.javaClass.simpleName}")
                }

                when (result) {
                    is TransportResult.Failure -> {
                        // 串行执行，期间不会有本设备的其他指令，直接回滚到 before
                        replace(before)
                        _events.tryEmit(
                            RepoEvent.CommandFailed(before.id, before.name, command, result.reason),
                        )
                    }
                    is TransportResult.Ok -> {
                        val current = _devices.value.firstOrNull { it.id == deviceId }
                        if (current != null) {
                            replace(current.copy(online = true, updatedAt = now()))
                        }
                        _events.tryEmit(RepoEvent.CommandSucceeded(before.id, command, result.message))
                    }
                }
                result
            }
        } finally {
            pending.remove(command)
        }
    }

    /**
     * 在线巡检：只更新 online/updatedAt，不触碰电源、音量等业务状态，也不发 UI 失败事件。
     * 与 execute 共用同一把设备锁，避免和用户指令交错。
     */
    suspend fun probe(deviceId: String): TransportResult {
        val mutex = locks.computeIfAbsent(deviceId) { Mutex() }
        return mutex.withLock {
            val current = _devices.value.firstOrNull { it.id == deviceId }
                ?: return@withLock TransportResult.Failure("设备不存在", retryable = false)
            val transport = transportFor(current)
            val result = try {
                transport.probe(current)
            } catch (e: Exception) {
                TransportResult.Failure("内部错误: ${e.javaClass.simpleName}")
            }
            val online = result is TransportResult.Ok
            replace(current.copy(online = online, updatedAt = now()))
            result
        }
    }

    /**
     * 场景执行：同一设备的多个动作按顺序串行，不同设备默认并发（由各设备锁保证各自串行）。
     * 返回成功动作数和失败明细，调用方据此显示汇总 Snackbar。
     */
    suspend fun executeScene(scene: DeviceScene, parallel: Boolean = true): SceneResult {
        val names = _devices.value.associate { it.id to it.name }
        val grouped = LinkedHashMap<String, MutableList<SceneAction>>()
        for (action in scene.actions) {
            grouped.getOrPut(action.deviceId) { mutableListOf() }.add(action)
        }

        suspend fun runGroup(actions: List<SceneAction>): List<SceneFailure> {
            val failures = mutableListOf<SceneFailure>()
            for (action in actions) {
                val result = execute(action.deviceId, action.command)
                if (result is TransportResult.Failure) {
                    failures += SceneFailure(
                        deviceId = action.deviceId,
                        deviceName = names[action.deviceId] ?: action.deviceId,
                        reason = result.reason,
                    )
                }
            }
            return failures
        }

        val failures = mutableListOf<SceneFailure>()
        if (parallel) {
            coroutineScope {
                grouped.values.map { actions -> async { runGroup(actions) } }
                    .awaitAll()
                    .forEach { failures += it }
            }
        } else {
            grouped.values.forEach { failures += runGroup(it) }
        }
        val succeeded = (scene.actions.size - failures.size).coerceAtLeast(0)
        return SceneResult(scene.id, scene.name, succeeded, failures)
    }

    private fun replace(device: Device) {
        _devices.update { list -> list.map { if (it.id == device.id) device else it } }
    }
}

/** 首次启动/演示用的内置设备。 */
object DemoDevices {
    fun seed(): List<Device> = listOf(
        Device(
            id = "demo-tv-living", name = "客厅电视", room = "客厅", kind = DeviceKind.TV,
            model = "Xiaomi TV S Pro (demo)", power = true, volume = 32, channel = 1,
        ),
        Device(
            id = "demo-speaker-living", name = "小爱音箱", room = "客厅", kind = DeviceKind.SPEAKER,
            model = "XiaoAI Speaker Pro (demo)", power = true, volume = 45, playing = true,
        ),
        Device(
            id = "demo-light-living", name = "客厅灯", room = "客厅", kind = DeviceKind.LIGHT,
            model = "Yeelight (demo)", power = true, brightness = 80,
        ),
        Device(
            id = "demo-tv-bedroom", name = "卧室电视", room = "卧室", kind = DeviceKind.TV,
            model = "Xiaomi TV EA (demo)", power = false, volume = 20, channel = 6,
        ),
        Device(
            id = "demo-ac-bedroom", name = "卧室空调", room = "卧室", kind = DeviceKind.AC,
            model = "Mijia AC (demo)", power = true,
        ),
        Device(
            id = "demo-socket-study", name = "书房插座", room = "书房", kind = DeviceKind.SOCKET,
            model = "Mijia Smart Plug (demo)", power = true,
        ),
    )
}