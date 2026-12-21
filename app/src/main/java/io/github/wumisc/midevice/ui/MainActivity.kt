package io.github.wumisc.midevice.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.wumisc.midevice.MiDeviceApp
import io.github.wumisc.midevice.ui.theme.MiDeviceTheme
import io.github.wumisc.midevice.widget.DeviceHubWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    /** 来自小部件/系统设备控制面板的「打开某设备控制面板」请求，由界面消费后清空。 */
    private val openRequest = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        consumeLaunchIntent(intent)
        val app = application as MiDeviceApp
        setContent {
            MiDeviceTheme {
                DeviceHubScreen(
                    app = app,
                    openRequest = openRequest,
                    onOpenRequestConsumed = { openRequest.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeLaunchIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        DeviceHubWidgetProvider.refresh(this)
    }

    private fun consumeLaunchIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_OPEN_DEVICE)?.let { openRequest.value = it }
    }

    companion object {
        const val EXTRA_OPEN_DEVICE = "open_device_id"
    }
}