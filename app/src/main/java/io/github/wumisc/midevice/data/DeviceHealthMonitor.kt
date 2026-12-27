package io.github.wumisc.midevice.data

import io.github.wumisc.midevice.model.Device
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 真实设备在线状态巡检：周期性 probe 局域网设备，成功标记在线，失败标记离线。
 * 只巡检填写了 IP + Token 的真实设备；演示设备默认跳过。
 */
class DeviceHealthMonitor(
    private val repository: DeviceRepository,
    private val scope: CoroutineScope,
    private val intervalMs: Long = 30_000L,
    private val initialDelayMs: Long = 5_000L,
    private val includeDemo: Boolean = false,
) {
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            delay(initialDelayMs)
            while (isActive) {
                probeAll()
                delay(intervalMs)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun probeNow() {
        scope.launch { probeAll() }
    }

    suspend fun probeAll() {
        val ids = repository.devices.value.asSequence()
            .filter { includeDemo || isProbeable(it) }
            .map { it.id }
            .toList()
        if (ids.isEmpty()) return
        coroutineScope {
            ids.map { id -> async { repository.probe(id) } }.awaitAll()
        }
    }

    private fun isProbeable(device: Device): Boolean =
        !device.demo && !device.host.isNullOrBlank() && !device.token.isNullOrBlank()
}