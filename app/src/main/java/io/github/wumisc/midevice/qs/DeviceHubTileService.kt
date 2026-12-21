package io.github.wumisc.midevice.qs

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.wumisc.midevice.MiDeviceApp
import io.github.wumisc.midevice.R
import io.github.wumisc.midevice.model.Capability
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 通知栏/QS 磁贴：显示在线设备数，点按切换首台可控设备的电源，长按入口由系统打开 App。 */
class DeviceHubTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        render()
        val app = application as? MiDeviceApp ?: return
        observeJob?.cancel()
        observeJob = scope.launch {
            app.repository.devices.collect { render() }
        }
    }

    override fun onStopListening() {
        observeJob?.cancel()
        observeJob = null
        super.onStopListening()
    }

    override fun onClick() {
        val app = application as? MiDeviceApp ?: return
        unlockAndRun {
            val target = app.repository.devices.value.firstOrNull {
                it.online && Capability.POWER in it.capabilities
            }
            if (target == null) {
                openHub()
                return@unlockAndRun
            }
            app.dispatch(target.id, DeviceCommand.SetPower(!target.power))
            scope.launch {
                delay(300)
                render()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun openHub() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                android.app.PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        } else {
            collapseLegacy(intent)
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun collapseLegacy(intent: Intent) {
        // API 33 仅提供 Intent 重载；API 34+ 走上面的 PendingIntent 重载
        startActivityAndCollapse(intent)
    }

    private fun render() {
        val tile = qsTile ?: return
        val devices = (application as? MiDeviceApp)?.repository?.devices?.value.orEmpty()
        val online = devices.count { it.online }
        val active = devices.any { it.online && it.power }
        tile.label = getString(R.string.tile_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        tile.subtitle = if (devices.isEmpty()) "暂无设备" else "$online 台在线"
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}