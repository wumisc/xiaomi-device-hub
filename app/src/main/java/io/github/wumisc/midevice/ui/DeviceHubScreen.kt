package io.github.wumisc.midevice.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wumisc.midevice.MiDeviceApp
import io.github.wumisc.midevice.data.RepoEvent
import io.github.wumisc.midevice.model.Capability
import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.model.DeviceScene
import io.github.wumisc.midevice.model.SceneTemplates
import io.github.wumisc.midevice.transport.miio.DiscoveredMiioDevice
import io.github.wumisc.midevice.transport.miio.MiioDiscoveryResult
import io.github.wumisc.midevice.transport.miio.MiioProtocol
import io.github.wumisc.midevice.ui.theme.AccentBlue
import io.github.wumisc.midevice.ui.theme.AccentCyan
import io.github.wumisc.midevice.ui.theme.CardBg
import io.github.wumisc.midevice.ui.theme.CardBgElevated
import io.github.wumisc.midevice.ui.theme.DangerRed
import io.github.wumisc.midevice.ui.theme.TextPrimary
import io.github.wumisc.midevice.ui.theme.TextSecondary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

private fun shortState(device: Device): String {
    if (!device.online) return "离线"
    if (!device.power) return "已关闭"
    return when (device.kind) {
        DeviceKind.TV -> if (device.muted) "已静音" else "音量 ${device.volume}"
        DeviceKind.SPEAKER -> if (device.playing) "播放中" else "音量 ${device.volume}"
        DeviceKind.LIGHT -> "亮度 ${device.brightness}%"
        DeviceKind.SOCKET -> "通电中"
        DeviceKind.AC -> "运行中"
        DeviceKind.OTHER -> "开启"
    }
}

@Composable
fun DeviceHubScreen(
    app: MiDeviceApp,
    openRequest: MutableStateFlow<String?>,
    onOpenRequestConsumed: () -> Unit,
) {
    val devices by app.repository.devices.collectAsState()
    val request by openRequest.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var runningSceneId by remember { mutableStateOf<String?>(null) }

    val selectedDevice = devices.firstOrNull { it.id == selectedId }
    val scenes = remember(devices) {
        SceneTemplates.build(devices).filter { it.actions.isNotEmpty() }
    }

    // 外部入口（小部件 / 系统设备控制面板）请求打开某个设备的控制面板
    LaunchedEffect(request, devices) {
        val id = request
        if (id != null && devices.any { it.id == id }) {
            selectedId = id
            onOpenRequestConsumed()
        }
    }

    // 指令失败等事件用 Snackbar 提示
    LaunchedEffect(Unit) {
        app.repository.events.collect { event ->
            if (event is RepoEvent.CommandFailed) {
                snackbarHostState.showSnackbar("${event.deviceName}：${event.reason}")
            }
        }
    }

    val dispatch: (Device, DeviceCommand) -> Unit = { device, command ->
        scope.launch { app.repository.execute(device.id, command) }
    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF0B1020), Color(0xFF101A38), Color(0xFF0A0F1E))))
                .padding(innerPadding),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("设备互联", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text("局域网 miIO 直连 · 澎湃 OS 4 风格控制卡片", fontSize = 13.sp, color = TextSecondary)
                    }
                    Surface(
                        onClick = { showAddDialog = true },
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xFF1F2C4F),
                        contentColor = TextPrimary,
                    ) {
                        Text(
                            "＋ 设备",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                HubHeroCard(
                    devices = devices,
                    onDeviceClick = { selectedId = it.id },
                    onManageClick = { devices.firstOrNull()?.let { selectedId = it.id } ?: run { showAddDialog = true } },
                )

                if (scenes.isNotEmpty()) {
                    SceneSection(
                        scenes = scenes,
                        runningSceneId = runningSceneId,
                        onRun = { scene ->
                            if (runningSceneId == null) {
                                runningSceneId = scene.id
                                scope.launch {
                                    try {
                                        val result = app.repository.executeScene(scene)
                                        runningSceneId = null
                                        snackbarHostState.showSnackbar(result.summary())
                                    } catch (e: Exception) {
                                        runningSceneId = null
                                        snackbarHostState.showSnackbar("场景执行出错：${e.javaClass.simpleName}")
                                    }
                                }
                            }
                        },
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("全部设备", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("${devices.count { it.online }}/${devices.size} 在线", color = TextSecondary, fontSize = 12.sp)
                }

                if (devices.isEmpty()) {
                    EmptyStateCard { showAddDialog = true }
                } else {
                    devices.forEach { device ->
                        DeviceRow(
                            device = device,
                            onClick = { selectedId = device.id },
                            onTogglePower = { on -> dispatch(device, DeviceCommand.SetPower(on)) },
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }

                Text(
                    "小部件：长按桌面空白处 → 小组件 → 设备互联 4×2\n磁贴：编辑快捷设置，把「设备互联」拖进通知栏\n系统控制面板：电源菜单中的「设备控制」",
                    color = Color(0xFF6F7FA3),
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 12.dp, bottom = 26.dp),
                )
            }
        }
    }

    if (showAddDialog) {
        AddDeviceDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { device ->
                app.repository.addDevice(device)
                app.prefs.saveRealDevices(app.repository.devices.value)
                showAddDialog = false
            },
            onDiscover = { app.discoverMiioDevices() },
        )
    }

    if (selectedDevice != null) {
        DeviceControlSheet(
            device = selectedDevice,
            onDismiss = { selectedId = null },
            onCommand = { command -> dispatch(selectedDevice, command) },
        )
    }
}

@Composable
private fun SceneSection(
    scenes: List<DeviceScene>,
    runningSceneId: String?,
    onRun: (DeviceScene) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "快捷场景",
                color = TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text("点按执行关联设备", color = TextSecondary, fontSize = 12.sp)
        }
        Spacer(Modifier.height(9.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            scenes.forEach { scene ->
                val running = runningSceneId == scene.id
                Surface(
                    onClick = { onRun(scene) },
                    enabled = runningSceneId == null,
                    shape = RoundedCornerShape(20.dp),
                    color = if (running) Color(0xFF243157) else CardBg,
                    modifier = Modifier.weight(1f),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(scene.glyph, fontSize = 20.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (running) "执行中…" else scene.name,
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "${scene.actions.size} 项动作",
                            color = TextSecondary,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HubHeroCard(
    devices: List<Device>,
    onDeviceClick: (Device) -> Unit,
    onManageClick: () -> Unit,
) {
    val featured = remember(devices) {
        devices.sortedWith(compareByDescending<Device> { it.power && it.online }.thenBy { it.demo }).take(3)
    }
    val online = devices.count { it.online }
    val shape = RoundedCornerShape(30.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(2f)
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF2A3A66), Color(0xFF131B30))))
            .border(1.dp, Brush.linearGradient(listOf(Color(0x55FFFFFF), Color(0x14FFFFFF))), shape)
            .clickable(onClick = onManageClick)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("我的设备", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (devices.isEmpty()) "暂无设备" else "$online/${devices.size} 台在线",
                    color = Color(0xB3FFFFFF),
                    fontSize = 12.sp,
                )
            }
            Surface(shape = RoundedCornerShape(50), color = Color(0x22FFFFFF)) {
                Text(
                    "点按进入控制面板",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    color = Color(0xCCFFFFFF),
                    fontSize = 11.sp,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (i in 0 until 3) {
                val device = featured.getOrNull(i)
                if (device == null) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0x22FFFFFF))
                            .clickable(onClick = onManageClick),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("＋\n添加设备", color = Color(0x99FFFFFF), fontSize = 12.sp, lineHeight = 18.sp)
                    }
                } else {
                    HubSlot(
                        device = device,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        onClick = { onDeviceClick(device) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HubSlot(device: Device, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val active = device.power && device.online
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (active) Color(0x33FFFFFF) else Color(0x18FFFFFF))
            .border(1.dp, if (active) Color(0x55FFFFFF) else Color(0x14FFFFFF), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(if (active) Color(0x40FFFFFF) else Color(0x1FFFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            Text(device.kind.glyph, fontSize = 20.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            device.name,
            color = if (active) Color.White else Color(0x99FFFFFF),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            shortState(device),
            color = Color(0x99FFFFFF),
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DeviceRow(
    device: Device,
    onClick: () -> Unit,
    onTogglePower: (Boolean) -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = if (device.online) CardBg else Color(0xFF101627),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (device.power && device.online) AccentBlue.copy(alpha = 0.22f) else Color(0x14FFFFFF)),
                contentAlignment = Alignment.Center,
            ) {
                Text(device.kind.glyph, fontSize = 21.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        device.name,
                        color = if (device.online) TextPrimary else TextSecondary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (device.demo) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "演示",
                            color = AccentCyan,
                            fontSize = 10.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(AccentCyan.copy(alpha = 0.14f))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(
                    "${device.room} · ${device.model.ifBlank { device.kind.label }} · ${shortState(device)}",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (Capability.POWER in device.capabilities) {
                Switch(
                    checked = device.power,
                    onCheckedChange = onTogglePower,
                    enabled = device.online,
                )
            }
        }
    }
}

@Composable
private fun EmptyStateCard(onAdd: () -> Unit) {
    Surface(
        onClick = onAdd,
        shape = RoundedCornerShape(22.dp),
        color = CardBg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("暂无设备", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text("点按添加局域网 miIO 设备（IP + Token）", color = TextSecondary, fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeviceControlSheet(
    device: Device,
    onDismiss: () -> Unit,
    onCommand: (DeviceCommand) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF121A30),
        contentColor = TextPrimary,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color(0x55FFFFFF)) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(bottom = 26.dp)
                .navigationBarsPadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF3C63B8), Color(0xFF1D2E58)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(device.kind.glyph, fontSize = 26.sp)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(device.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text(
                        "${device.room} · ${device.model.ifBlank { if (device.demo) "演示设备" else "miIO 设备" }}",
                        fontSize = 12.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(shape = RoundedCornerShape(50), color = Color(0x1FFFFFFF)) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (device.online) AccentCyan else DangerRed),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(shortState(device), color = TextPrimary, fontSize = 11.sp)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            if (!device.online) {
                Surface(shape = RoundedCornerShape(16.dp), color = DangerRed.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "设备离线：请检查设备供电与 Wi‑Fi，或重新核对 IP / Token。",
                        color = DangerRed,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            if (Capability.POWER in device.capabilities) {
                PowerButton(device, onCommand)
                Spacer(Modifier.height(14.dp))
            }

            if (Capability.VOLUME in device.capabilities) {
                SectionCard(title = "音量", trailing = "${device.volume}%") {
                    var pending by remember(device.id) { mutableStateOf<Float?>(null) }
                    Slider(
                        value = pending ?: device.volume.toFloat(),
                        onValueChange = { pending = it },
                        onValueChangeFinished = {
                            val value = (pending ?: device.volume.toFloat()).toInt()
                            pending = null
                            onCommand(DeviceCommand.SetVolume(value))
                        },
                        valueRange = 0f..100f,
                        steps = 19,
                        enabled = device.online,
                        colors = SliderDefaults.colors(
                            thumbColor = AccentBlue,
                            activeTrackColor = AccentBlue,
                            inactiveTrackColor = Color(0xFF2A3656),
                        ),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("音量 −", enabled = device.online) { onCommand(DeviceCommand.VolumeDown) }
                        PillButton("音量 ＋", enabled = device.online) { onCommand(DeviceCommand.VolumeUp) }
                        if (Capability.MUTE in device.capabilities) {
                            PillButton(if (device.muted) "取消静音" else "静音", enabled = device.online) {
                                onCommand(DeviceCommand.ToggleMute)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            if (Capability.BRIGHTNESS in device.capabilities) {
                SectionCard(title = "亮度", trailing = "${device.brightness}%") {
                    var pending by remember(device.id) { mutableStateOf<Float?>(null) }
                    Slider(
                        value = pending ?: device.brightness.toFloat(),
                        onValueChange = { pending = it },
                        onValueChangeFinished = {
                            val value = (pending ?: device.brightness.toFloat()).toInt()
                            pending = null
                            onCommand(DeviceCommand.SetBrightness(value))
                        },
                        valueRange = 0f..100f,
                        steps = 9,
                        enabled = device.online && device.power,
                        colors = SliderDefaults.colors(
                            thumbColor = AccentCyan,
                            activeTrackColor = AccentCyan,
                            inactiveTrackColor = Color(0xFF2A3656),
                        ),
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            if (Capability.CHANNEL in device.capabilities || Capability.PLAY_PAUSE in device.capabilities) {
                SectionCard(title = "播放与频道", trailing = if (device.playing) "播放中" else "已暂停") {
                    if (Capability.CHANNEL in device.capabilities) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            PillButton("频道 −", enabled = device.online) { onCommand(DeviceCommand.ChannelDown) }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${device.channel}", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text("当前频道", color = TextSecondary, fontSize = 10.sp)
                            }
                            PillButton("频道 ＋", enabled = device.online) { onCommand(DeviceCommand.ChannelUp) }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    if (Capability.PLAY_PAUSE in device.capabilities) {
                        PillButton(
                            label = if (device.playing) "⏸ 暂停" else "▶ 继续播放",
                            enabled = device.online && device.power,
                        ) { onCommand(DeviceCommand.TogglePlay) }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            Text(
                if (device.demo) {
                    "演示设备：指令走本地模拟传输层（含延迟/失败回滚逻辑），可在「＋ 设备」添加真实局域网 miIO 设备。"
                } else {
                    "局域网 miIO 直连 · ${device.host} · UDP ${MiioProtocol.DEFAULT_PORT}"
                },
                color = Color(0xFF6F7FA3),
                fontSize = 11.sp,
                lineHeight = 16.sp,
            )
        }
    }
}

@Composable
private fun PowerButton(device: Device, onCommand: (DeviceCommand) -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val background = if (device.power) {
        Modifier.background(Color(0xFF243157))
    } else {
        Modifier.background(Brush.linearGradient(listOf(Color(0xFF5B9BFF), Color(0xFF3D7BFF))))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(shape)
            .then(background)
            .clickable(enabled = device.online) { onCommand(DeviceCommand.SetPower(!device.power)) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            if (device.power) "⏻  关闭电源" else "⏻  打开电源",
            color = TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun SectionCard(title: String, trailing: String? = null, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = CardBgElevated,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (trailing != null) {
                    Text(trailing, color = TextSecondary, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun PillButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF26345A),
        contentColor = TextPrimary,
        modifier = Modifier.height(40.dp),
    ) {
        Box(modifier = Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun AddDeviceDialog(
    onDismiss: () -> Unit,
    onConfirm: (Device) -> Unit,
    onDiscover: suspend () -> MiioDiscoveryResult,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var room by remember { mutableStateOf("客厅") }
    var host by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(DeviceKind.TV) }
    var error by remember { mutableStateOf<String?>(null) }
    var discovering by remember { mutableStateOf(false) }
    var discovered by remember { mutableStateOf<List<DiscoveredMiioDevice>>(emptyList()) }
    var discoverMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141C33),
        title = { Text("添加局域网设备", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("设备名称") },
                    placeholder = { Text("客厅电视") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it },
                    label = { Text("房间") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Text("设备类型", color = TextSecondary, fontSize = 12.sp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DeviceKind.entries.forEach { entry ->
                        FilterChip(
                            selected = kind == entry,
                            onClick = { kind = entry },
                            label = { Text("${entry.glyph} ${entry.label}", fontSize = 12.sp) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("设备 IP（可带 :端口）") },
                    placeholder = { Text("192.168.1.50") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Surface(
                    onClick = {
                        if (!discovering) {
                            discovering = true
                            discovered = emptyList()
                            discoverMessage = null
                            scope.launch {
                                val result = onDiscover()
                                discovering = false
                                discovered = result.devices
                                discoverMessage = result.error ?: when {
                                    result.devices.isEmpty() ->
                                        "未发现设备：确认手机与设备在同一 Wi-Fi、路由器未拦截广播"
                                    else ->
                                        "发现 ${result.devices.size} 台，点选填入 IP（Token 仍需手动填写）"
                                }
                            }
                        }
                    },
                    enabled = !discovering,
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF1F2C4F),
                    contentColor = TextPrimary,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (discovering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = AccentCyan,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("正在搜索局域网设备…", fontSize = 12.sp)
                        } else {
                            Text("搜索局域网设备（miIO 广播）", fontSize = 12.sp)
                        }
                    }
                }
                if (discoverMessage != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        discoverMessage!!,
                        color = if (discovered.isEmpty()) TextSecondary else AccentCyan,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                }
                discovered.forEach { item ->
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        onClick = {
                            host = item.host
                            discoverMessage = "已填入 ${item.host}"
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF1A243F),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(item.host, color = TextPrimary, fontSize = 12.sp)
                                Text(
                                    "0x" + item.deviceId.toString(16).padStart(8, '0'),
                                    color = TextSecondary,
                                    fontSize = 10.sp,
                                )
                            }
                            Text("填入", color = AccentCyan, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("32 位 Token") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error!!, color = DangerRed, fontSize = 12.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Token 获取：在米家 App 设备详情中查看局域网协议信息，或使用 python-miio 的 miiocli device --ip <ip> --token <token> info 验证连通性。Token 仅在本机用 Android Keystore 加密保存。",
                    color = Color(0xFF6F7FA3),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val trimmedName = name.trim()
                val trimmedHost = host.trim()
                val normalizedToken = token.trim().lowercase()
                when {
                    trimmedName.isEmpty() -> error = "请填写设备名称"
                    trimmedHost.isEmpty() -> error = "请填写设备 IP"
                    MiioProtocol.parseToken(normalizedToken) == null -> error = "Token 须为 32 位十六进制字符"
                    else -> onConfirm(
                        Device(
                            id = "real-" + UUID.randomUUID().toString().take(8),
                            name = trimmedName,
                            room = room.trim().ifEmpty { "未分组" },
                            kind = kind,
                            host = trimmedHost,
                            token = normalizedToken,
                            demo = false,
                        ),
                    )
                }
            }) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}