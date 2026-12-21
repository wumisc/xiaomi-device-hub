package io.github.wumisc.midevice.transport.demo

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.transport.DeviceTransport
import io.github.wumisc.midevice.transport.TransportResult
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * 演示/压测用传输层：模拟真实设备的网络延迟与随机失败（failureRate），
 * 默认 failureRate=0 以便 UI 演示稳定；稳定性测试可注入 0.1~0.5 的失败率验证回滚逻辑。
 */
class DemoTransport(
    private val latencyMs: LongRange = 40L..160L,
    private val failureRate: Double = 0.0,
    seed: Int = 20261221,
) : DeviceTransport {
    private val random = Random(seed)

    override suspend fun send(device: Device, command: DeviceCommand): TransportResult {
        val latency: Long
        val shouldFail: Boolean
        synchronized(random) {
            latency = if (latencyMs.last <= 0L) 0L else random.nextLong(latencyMs.first, latencyMs.last + 1)
            shouldFail = failureRate > 0.0 && random.nextDouble() < failureRate
        }
        if (latency > 0) delay(latency)
        return if (shouldFail) TransportResult.Failure("模拟网络超时")
        else TransportResult.Ok("demo:${command::class.simpleName}")
    }

    override suspend fun probe(device: Device): TransportResult = send(device, DeviceCommand.Refresh)
}