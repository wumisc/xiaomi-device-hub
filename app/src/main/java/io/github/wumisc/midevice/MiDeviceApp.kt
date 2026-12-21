package io.github.wumisc.midevice

import android.app.Application
import io.github.wumisc.midevice.data.DemoDevices
import io.github.wumisc.midevice.data.DevicePrefs
import io.github.wumisc.midevice.data.DeviceRepository
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.transport.demo.DemoTransport
import io.github.wumisc.midevice.transport.miio.MiioUdpTransport
import io.github.wumisc.midevice.widget.DeviceHubWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MiDeviceApp : Application() {
    lateinit var repository: DeviceRepository
        private set
    lateinit var prefs: DevicePrefs
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val demoTransport = DemoTransport()
    private val miioTransport = MiioUdpTransport()

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = DevicePrefs(this)
        repository = DeviceRepository(transportFor = { device ->
            if (device.demo) demoTransport else miioTransport
        })
        repository.setDevices(DemoDevices.seed() + prefs.loadRealDevices())
    }

    /** 供通知栏磁贴/小部件/系统设备控制面板等非 Compose 入口异步下发指令。 */
    fun dispatch(deviceId: String, command: DeviceCommand) {
        appScope.launch {
            repository.execute(deviceId, command)
            DeviceHubWidgetProvider.refresh(this@MiDeviceApp)
        }
    }

    companion object {
        lateinit var instance: MiDeviceApp
            private set
    }
}