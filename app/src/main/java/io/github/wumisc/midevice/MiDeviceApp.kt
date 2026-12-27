package io.github.wumisc.midevice

import android.app.Application
import android.net.wifi.WifiManager
import io.github.wumisc.midevice.data.DemoDevices
import io.github.wumisc.midevice.data.DeviceHealthMonitor
import io.github.wumisc.midevice.data.DevicePrefs
import io.github.wumisc.midevice.data.DeviceRepository
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.transport.demo.DemoTransport
import io.github.wumisc.midevice.transport.miio.MiioDiscovery
import io.github.wumisc.midevice.transport.miio.MiioDiscoveryResult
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
    lateinit var healthMonitor: DeviceHealthMonitor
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

        healthMonitor = DeviceHealthMonitor(repository, appScope).also { it.start() }
        appScope.launch {
            repository.devices.collect {
                DeviceHubWidgetProvider.refresh(this@MiDeviceApp)
            }
        }
    }

    /** 供通知栏磁贴/小部件/系统设备控制面板等非 Compose 入口异步下发指令。 */
    fun dispatch(deviceId: String, command: DeviceCommand) {
        appScope.launch {
            repository.execute(deviceId, command)
        }
    }

    /**
     * 局域网 miIO 广播发现：持 MulticastLock 保证能收到广播回复，返回发现的设备 IP（不含 Token）。
     */
    suspend fun discoverMiioDevices(): MiioDiscoveryResult {
        val wifi = getSystemService(WifiManager::class.java)
        val lock = try {
            wifi?.createMulticastLock("midevice-discovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            null
        }
        return try {
            MiioDiscovery(timeoutMs = 2500L).discover()
        } finally {
            try {
                lock?.release()
            } catch (_: Exception) {
                // 忽略释放失败
            }
        }
    }

    companion object {
        lateinit var instance: MiDeviceApp
            private set
    }
}