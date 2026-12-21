package io.github.wumisc.midevice.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import io.github.wumisc.midevice.MiDeviceApp
import io.github.wumisc.midevice.R
import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.receiver.DeviceCommandReceiver
import io.github.wumisc.midevice.ui.MainActivity

/**
 * 澎湃 OS 4 风格 4×2 桌面小部件：展示 3 个快捷设备槽位 + 状态栏。
 *  - 点按槽位：直接下发电源开关指令（离线/不支持时打开控制面板）；
 *  - 点按卡片主体：打开 App 并自动弹出该设备的二级控制面板。
 * 纯 RemoteViews 实现，兼容原生 Launcher 与第三方启动器。
 */
class DeviceHubWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val devices = currentDevices(context)
        appWidgetIds.forEach { id ->
            appWidgetManager.updateAppWidget(id, buildViews(context, devices))
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_WIDGET) refresh(context)
    }

    companion object {
        const val ACTION_REFRESH_WIDGET = "io.github.wumisc.midevice.action.REFRESH_WIDGET"
        private const val SLOT_COUNT = 3

        private fun currentDevices(context: Context): List<Device> {
            val app = context.applicationContext as? MiDeviceApp ?: return emptyList()
            return app.repository.devices.value
        }

        /** 可在任意线程调用。 */
        fun refresh(context: Context) {
            val appContext = context.applicationContext
            Handler(Looper.getMainLooper()).post {
                val manager = AppWidgetManager.getInstance(appContext) ?: return@post
                val ids = manager.getAppWidgetIds(ComponentName(appContext, DeviceHubWidgetProvider::class.java))
                if (ids.isEmpty()) return@post
                val views = buildViews(appContext, currentDevices(appContext))
                ids.forEach { manager.updateAppWidget(it, views) }
            }
        }

        private fun stateShort(device: Device): String {
            if (!device.online) return "离线"
            if (!device.power) return "已关闭"
            return when (device.kind) {
                DeviceKind.TV -> if (device.muted) "已静音" else "音量 ${device.volume}"
                DeviceKind.SPEAKER -> if (device.playing) "播放中 · 音量 ${device.volume}" else "音量 ${device.volume}"
                DeviceKind.LIGHT -> "亮度 ${device.brightness}%"
                DeviceKind.SOCKET -> "通电中"
                DeviceKind.AC -> "运行中"
                DeviceKind.OTHER -> "开启"
            }
        }

        fun buildViews(context: Context, devices: List<Device>): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_device_hub)
            val online = devices.count { it.online }
            views.setTextViewText(
                R.id.widget_status,
                if (devices.isEmpty()) "暂无设备 · 点按添加" else "$online/${devices.size} 在线 · 点按进入控制面板",
            )

            val featured = devices.sortedWith(
                compareByDescending<Device> { it.power && it.online }.thenBy { it.demo },
            ).take(SLOT_COUNT)

            val slots = intArrayOf(R.id.slot1, R.id.slot2, R.id.slot3)
            val glyphs = intArrayOf(R.id.slot1_glyph, R.id.slot2_glyph, R.id.slot3_glyph)
            val names = intArrayOf(R.id.slot1_name, R.id.slot2_name, R.id.slot3_name)
            val states = intArrayOf(R.id.slot1_state, R.id.slot2_state, R.id.slot3_state)

            for (i in 0 until SLOT_COUNT) {
                val device = featured.getOrNull(i)
                if (device == null) {
                    views.setTextViewText(glyphs[i], "＋")
                    views.setTextViewText(names[i], "添加设备")
                    views.setTextViewText(states[i], "局域网 / MIoT")
                    views.setOnClickPendingIntent(slots[i], openAppIntent(context, null, 40 + i))
                    continue
                }
                views.setTextViewText(glyphs[i], device.kind.glyph)
                views.setTextViewText(names[i], device.name)
                views.setTextViewText(states[i], stateShort(device))
                val slotIntent = if (io.github.wumisc.midevice.model.Capability.POWER in device.capabilities) {
                    val next = DeviceCommand.SetPower(!device.power)
                    broadcastPendingIntent(context, device.id, next, 10 + i)
                } else {
                    openAppIntent(context, device.id, 40 + i)
                }
                views.setOnClickPendingIntent(slots[i], slotIntent)
            }

            // 卡片主体：打开二级控制面板（默认首个设备）
            views.setOnClickPendingIntent(R.id.widget_root, openAppIntent(context, featured.firstOrNull()?.id, 99))
            return views
        }

        private fun broadcastPendingIntent(context: Context, deviceId: String, command: DeviceCommand, requestCode: Int): PendingIntent {
            val intent = DeviceCommandReceiver.executeIntent(context, deviceId, command)
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun openAppIntent(context: Context, deviceId: String?, requestCode: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (deviceId != null) intent.putExtra(MainActivity.EXTRA_OPEN_DEVICE, deviceId)
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}