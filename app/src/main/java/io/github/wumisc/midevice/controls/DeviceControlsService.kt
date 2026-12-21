package io.github.wumisc.midevice.controls

import android.app.PendingIntent
import android.content.Intent
import android.service.controls.Control
import android.service.controls.ControlsProviderService
import android.service.controls.DeviceTypes
import android.service.controls.actions.BooleanAction
import android.service.controls.actions.ControlAction
import android.service.controls.actions.FloatAction
import android.service.controls.templates.ControlButton
import android.service.controls.templates.RangeTemplate
import android.service.controls.templates.ToggleTemplate
import io.github.wumisc.midevice.MiDeviceApp
import io.github.wumisc.midevice.model.Capability
import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Flow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.function.Consumer

/**
 * 接入 Android 11+ 系统「设备控制」面板（电源菜单里的智能家居控制区）。
 * 每台设备发布为一个 Control：灯具使用亮度滑块，其余设备使用开关（电视/音箱/插座/空调）。
 */
class DeviceControlsService : ControlsProviderService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun createPublisherForAllAvailable(): Flow.Publisher<Control> {
        val app = application as? MiDeviceApp ?: return EmptyPublisher()
        return DeviceControlPublisher(scope, app.repository.devices, null,
            builder = { device -> buildControl(device) })
    }

    override fun createPublisherFor(controlIds: MutableList<String>): Flow.Publisher<Control> {
        val app = application as? MiDeviceApp ?: return EmptyPublisher()
        val wanted = controlIds.mapNotNull { id -> id.removePrefix(CONTROL_PREFIX).takeIf { id.startsWith(CONTROL_PREFIX) } }.toSet()
        return DeviceControlPublisher(scope, app.repository.devices, wanted,
            builder = { device -> buildControl(device) })
    }

    override fun performControlAction(controlId: String, action: ControlAction, consumer: Consumer<Int>) {
        val app = application as? MiDeviceApp
        if (app == null || !controlId.startsWith(CONTROL_PREFIX)) {
            consumer.accept(ControlAction.RESPONSE_FAIL)
            return
        }
        val deviceId = controlId.removePrefix(CONTROL_PREFIX)
        val device = app.repository.devices.value.firstOrNull { it.id == deviceId }
        if (device == null) {
            consumer.accept(ControlAction.RESPONSE_FAIL)
            return
        }
        val command = toCommand(device, action)
        if (command == null) {
            consumer.accept(ControlAction.RESPONSE_FAIL)
            return
        }
        scope.launch {
            val result = app.repository.execute(deviceId, command)
            consumer.accept(
                if (result is io.github.wumisc.midevice.transport.TransportResult.Ok) ControlAction.RESPONSE_OK
                else ControlAction.RESPONSE_FAIL,
            )
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun toCommand(device: Device, action: ControlAction): DeviceCommand? = when (action) {
        is BooleanAction -> when {
            Capability.POWER in device.capabilities -> DeviceCommand.SetPower(action.newState)
            else -> null
        }
        is FloatAction -> when {
            Capability.BRIGHTNESS in device.capabilities ->
                DeviceCommand.SetBrightness(action.newValue.toInt().coerceIn(0, 100))
            Capability.VOLUME in device.capabilities ->
                DeviceCommand.SetVolume(action.newValue.toInt().coerceIn(0, 100))
            else -> null
        }
        else -> null
    }

    private fun buildControl(device: Device): Control {
        val openIntent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_DEVICE, device.id)
        val pendingIntent = PendingIntent.getActivity(
            this,
            device.id.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Control.StatefulBuilder(CONTROL_PREFIX + device.id, pendingIntent)
            .setTitle(device.name)
            .setSubtitle(stateShort(device))
            .setStructure(device.room)
            .setDeviceType(deviceType(device.kind))
            .setStatus(if (device.online) Control.STATUS_OK else Control.STATUS_ERROR)
            .setStatusText(stateShort(device))
        if (Capability.BRIGHTNESS in device.capabilities) {
            builder.setControlTemplate(
                RangeTemplate(
                    "brightness",
                    0f,
                    100f,
                    device.brightness.toFloat(),
                    1f,
                    "%d%%",
                ),
            )
        } else {
            builder.setControlTemplate(
                ToggleTemplate("power", ControlButton(device.power, if (device.power) "已开启" else "已关闭")),
            )
        }
        return builder.build()
    }

    private fun deviceType(kind: DeviceKind): Int = when (kind) {
        DeviceKind.TV -> DeviceTypes.TYPE_TV
        DeviceKind.LIGHT -> DeviceTypes.TYPE_LIGHT
        DeviceKind.SOCKET -> DeviceTypes.TYPE_OUTLET
        DeviceKind.AC -> DeviceTypes.TYPE_AC_UNIT
        DeviceKind.SPEAKER -> DeviceTypes.TYPE_GENERIC_ON_OFF
        DeviceKind.OTHER -> DeviceTypes.TYPE_UNKNOWN
    }

    private fun stateShort(device: Device): String {
        if (!device.online) return "离线"
        if (!device.power) return "已关闭"
        return when (device.kind) {
            DeviceKind.TV -> "音量 ${device.volume}"
            DeviceKind.SPEAKER -> if (device.playing) "播放中" else "音量 ${device.volume}"
            DeviceKind.LIGHT -> "亮度 ${device.brightness}%"
            else -> "已开启"
        }
    }

    companion object {
        private const val CONTROL_PREFIX = "midevice:"
    }

    private class EmptyPublisher : Flow.Publisher<Control> {
        override fun subscribe(subscriber: Flow.Subscriber<in Control>) {
            subscriber.onSubscribe(object : Flow.Subscription {
                override fun request(n: Long) = Unit
                override fun cancel() = Unit
            })
            subscriber.onComplete()
        }
    }

    /**
     * 把仓库的设备状态流适配成 java.util.concurrent.Flow.Publisher<Control>。
     * 每次状态变化都会推送最新 Control，系统面板随之刷新。
     */
    private class DeviceControlPublisher(
        private val scope: CoroutineScope,
        private val devices: StateFlow<List<Device>>,
        private val filterIds: Set<String>?,
        private val builder: (Device) -> Control,
    ) : Flow.Publisher<Control> {
        override fun subscribe(subscriber: Flow.Subscriber<in Control>) {
            val subscription = DeviceSubscription(subscriber, scope, devices, filterIds, builder)
            subscriber.onSubscribe(subscription)
        }
    }

    private class DeviceSubscription(
        private val subscriber: Flow.Subscriber<in Control>,
        scope: CoroutineScope,
        devices: StateFlow<List<Device>>,
        private val filterIds: Set<String>?,
        builder: (Device) -> Control,
    ) : Flow.Subscription {
        private val lock = Any()
        private val requested = AtomicLong(0)
        private val queue = ConcurrentLinkedQueue<Control>()
        private val cancelled = AtomicBoolean(false)
        private val job: Job = scope.launch {
            devices.collect { list ->
                list.asSequence()
                    .filter { filterIds == null || it.id in filterIds }
                    .map(builder)
                    .forEach { control ->
                        if (cancelled.get()) return@collect
                        queue.offer(control)
                        drain()
                    }
            }
        }

        override fun request(n: Long) {
            if (n <= 0) return
            requested.updateAndGet { current ->
                val sum = current + n
                if (sum < 0) Long.MAX_VALUE else sum
            }
            drain()
        }

        override fun cancel() {
            if (cancelled.compareAndSet(false, true)) {
                job.cancel()
                queue.clear()
            }
        }

        private fun drain() {
            while (!cancelled.get()) {
                val take = synchronized(lock) {
                    if (requested.get() <= 0) return
                    val control = queue.poll() ?: return
                    requested.decrementAndGet()
                    control
                }
                try {
                    subscriber.onNext(take)
                } catch (e: Throwable) {
                    cancel()
                    return
                }
            }
        }
    }
}