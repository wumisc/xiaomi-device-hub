package io.github.wumisc.midevice.transport

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand

/** 设备控制传输层抽象：演示、局域网 miio、后续的 MIoT 云端都实现它。 */
interface DeviceTransport {
    suspend fun send(device: Device, command: DeviceCommand): TransportResult
    suspend fun probe(device: Device): TransportResult
}

sealed interface TransportResult {
    data class Ok(val message: String = "ok") : TransportResult
    data class Failure(val reason: String, val retryable: Boolean = true) : TransportResult
}