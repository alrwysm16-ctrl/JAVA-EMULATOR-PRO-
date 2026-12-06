package com.example.ui.screens

import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ControllerMode
import com.example.data.EmulatorSettings
import com.example.data.GameEntity
import com.example.data.VirtualButtonId
import com.example.data.VirtualButtonLayout
import com.example.gamepad.GamepadControllerManager
import com.example.gamepad.GamepadLiveState
import com.example.ui.AppStrings
import com.example.ui.MainViewModel
import com.example.ui.components.AssistBadge
import com.example.ui.components.NeonCard
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.RetroGold
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GamepadSettingsScreen(
    strings: AppStrings,
    settings: EmulatorSettings,
    gamepadState: GamepadLiveState,
    gamepadManager: GamepadControllerManager,
    onBack: () -> Unit,
    onRefreshDevices: () -> Unit,
    onUpdateSettings: ((EmulatorSettings) -> EmulatorSettings) -> Unit,
    onSaveMapping: (deviceName: String, androidKey: Int, j2meKey: Int) -> Unit,
    onResetMapping: (deviceName: String) -> Unit
) {
    val activeDevName = gamepadState.activeDeviceName ?: "Default Controller"
    val currentMapping = gamepadManager.getMappingForDevice(activeDevName)
    var mappingTargetKey by remember { mutableStateOf<Pair<Int, String>?>(null) }

    Column(modifier = Modifier.fillMaxSize().testTag("gamepad_settings_screen")) {
        TopAppBar(
            title = { Text(strings.gamepadSettings, fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                IconButton(onClick = onRefreshDevices, modifier = Modifier.testTag("gamepad_refresh_btn")) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onBackground,
                navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                actionIconContentColor = MaterialTheme.colorScheme.onBackground
            )
        )

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Connection status card
            item {
                val connected = gamepadState.connectedDevices.isNotEmpty()
                NeonCard(accentColor = if (connected) CyberCyan else MaterialTheme.colorScheme.primary) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Gamepad,
                            contentDescription = null,
                            tint = if (connected) CyberCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (connected) {
                                    if (strings.isArabic) "يد التحكم متصلة" else "Gamepad Connected"
                                } else {
                                    if (strings.isArabic) "لا توجد يد تحكم متصلة حالياً" else "No Hardware Gamepad Connected"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = if (connected) CyberCyan else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (connected) {
                                    gamepadState.connectedDevices.joinToString { "${it.name} (${it.typeLabel})" }
                                } else {
                                    if (strings.isArabic) "قم بتوصيل يد Bluetooth أو USB أو Xbox أو PlayStation"
                                    else "Connect a Bluetooth, USB, Xbox, or PlayStation controller"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Live Gamepad Tester
            item {
                NeonCard(accentColor = RetroGold, modifier = Modifier.testTag("gamepad_tester_card")) {
                    Text(
                        text = if (strings.isArabic) "اختبار يد التحكم المباشر (Gamepad Tester)" else "Live Gamepad Tester",
                        style = MaterialTheme.typography.titleMedium,
                        color = RetroGold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (strings.isArabic) "اضغط على أي زر أو حرّك العصا التناظرية لرؤية الاستجابة الفورية:"
                        else "Press any button or move analog sticks to inspect live inputs:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))

                    // Analog Stick & Hat Visual Gauges
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        AnalogStickGauge(label = "Left Stick", x = gamepadState.axisX, y = gamepadState.axisY)
                        AnalogStickGauge(label = "Right Stick", x = gamepadState.axisRx, y = gamepadState.axisRy)
                        AnalogStickGauge(label = "D-Pad Hat", x = gamepadState.hatX, y = gamepadState.hatY)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Last Event: ${gamepadState.lastActionDescription.ifBlank { "---" }}  •  LT ${(gamepadState.leftTrigger * 100).toInt()}% / RT ${(gamepadState.rightTrigger * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = CyberCyan
                    )
                    Spacer(Modifier.height(8.dp))

                    // Live Pressed Button Matrix
                    val testButtons = listOf(
                        KeyEvent.KEYCODE_DPAD_UP to "UP",
                        KeyEvent.KEYCODE_DPAD_DOWN to "DN",
                        KeyEvent.KEYCODE_DPAD_LEFT to "LT",
                        KeyEvent.KEYCODE_DPAD_RIGHT to "RT",
                        KeyEvent.KEYCODE_BUTTON_A to "A",
                        KeyEvent.KEYCODE_BUTTON_B to "B",
                        KeyEvent.KEYCODE_BUTTON_X to "X",
                        KeyEvent.KEYCODE_BUTTON_Y to "Y",
                        KeyEvent.KEYCODE_BUTTON_L1 to "L1",
                        KeyEvent.KEYCODE_BUTTON_R1 to "R1",
                        KeyEvent.KEYCODE_BUTTON_L2 to "L2",
                        KeyEvent.KEYCODE_BUTTON_R2 to "R2",
                        KeyEvent.KEYCODE_BUTTON_SELECT to "SEL",
                        KeyEvent.KEYCODE_BUTTON_START to "STA"
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(testButtons) { (code, label) ->
                            val pressed = gamepadState.pressedAndroidKeyCodes.contains(code) ||
                                (code == KeyEvent.KEYCODE_BUTTON_L2 && gamepadState.leftTrigger > 0.45f) ||
                                (code == KeyEvent.KEYCODE_BUTTON_R2 && gamepadState.rightTrigger > 0.45f)
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (pressed) CyberCyan else Color(0xFF1A0F33))
                                    .border(1.dp, if (pressed) Color.White else MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (pressed) Color.Black else Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }

            // General Gamepad Options
            item {
                NeonCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(if (strings.isArabic) "إخفاء الأزرار الافتراضية عند توصيل اليد" else "Hide Virtual Buttons on Gamepad")
                            Text(
                                if (strings.isArabic) "العب بشاشة نظيفة باستخدام اليد فقط" else "Auto-hide touch overlay when controller is connected",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.hideVirtualOnGamepad,
                            onCheckedChange = { checked -> onUpdateSettings { it.copy(hideVirtualOnGamepad = checked) } }
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (strings.isArabic) "تفعيل الاهتزاز" else "Vibration Feedback")
                        Switch(
                            checked = settings.vibrationEnabled,
                            onCheckedChange = { checked -> onUpdateSettings { it.copy(vibrationEnabled = checked) } }
                        )
                    }
                }
            }

            // Button Remapping List
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (strings.isArabic) "تخصيص أزرار اليد ($activeDevName)" else "Button Mapping ($activeDevName)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = { onResetMapping(activeDevName) }) {
                        Text(if (strings.isArabic) "إعادة تعيين" else "Reset")
                    }
                }
            }

            items(GamepadControllerManager.mappableButtons) { (androidCode, name) ->
                val assignedJ2me = currentMapping[androidCode] ?: -5
                val targetName = GamepadControllerManager.j2meTargetOptions.firstOrNull { it.first == assignedJ2me }?.second ?: "KEY $assignedJ2me"
                NeonCard(onClick = { mappingTargetKey = androidCode to name }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(name, fontWeight = FontWeight.SemiBold)
                        AssistBadge(text = "→ $targetName", color = CyberCyan)
                    }
                }
            }
        }
    }

    mappingTargetKey?.let { (androidCode, btnName) ->
        AlertDialog(
            onDismissRequest = { mappingTargetKey = null },
            title = { Text("${if (strings.isArabic) "تعيين زر" else "Map"}: $btnName") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(GamepadControllerManager.j2meTargetOptions) { (j2meCode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSaveMapping(activeDevName, androidCode, j2meCode)
                                    mappingTargetKey = null
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label)
                            if (currentMapping[androidCode] == j2meCode) {
                                Icon(Icons.Filled.Check, contentDescription = null, tint = CyberCyan)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { mappingTargetKey = null }) {
                    Text(if (strings.isArabic) "إغلاق" else "Close")
                }
            }
        )
    }
}

@Composable
private fun AnalogStickGauge(label: String, x: Float, y: Float) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(modifier = Modifier.size(64.dp)) {
            val r = size.minDimension / 2f
            drawCircle(Color(0xFF1F123D), radius = r)
            drawCircle(Color(0xFF9D4EDD), radius = r, style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
            val dx = center.x + x * (r - 8f)
            val dy = center.y + y * (r - 8f)
            drawCircle(CyberCyan, radius = 7f, center = Offset(dx, dy))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomizeControlsScreen(
    initialProfileKey: String,
    strings: AppStrings,
    games: List<GameEntity>,
    settings: EmulatorSettings,
    onBack: () -> Unit,
    onGetLayout: (profileKey: String, mode: ControllerMode, isLandscape: Boolean) -> List<VirtualButtonLayout>,
    onSaveLayout: (profileKey: String, mode: ControllerMode, isLandscape: Boolean, buttons: List<VirtualButtonLayout>) -> Unit,
    onUpdateDefaultMode: (ControllerMode) -> Unit,
    onNotify: (String) -> Unit
) {
    var profileKey by remember(initialProfileKey) { mutableStateOf(initialProfileKey) }
    var selectedMode by remember(settings.controllerMode) { mutableStateOf(settings.controllerMode) }
    var isLandscape by remember { mutableStateOf(false) }

    var editableButtons by remember(profileKey, selectedMode, isLandscape) {
        mutableStateOf(onGetLayout(profileKey, selectedMode, isLandscape))
    }
    var selectedButtonId by remember { mutableStateOf<VirtualButtonId?>(editableButtons.firstOrNull()?.buttonId) }
    val selectedBtn = editableButtons.firstOrNull { it.buttonId == selectedButtonId }

    Column(modifier = Modifier.fillMaxSize().testTag("customize_controls_screen")) {
        TopAppBar(
            title = { Text(strings.customizeControls, fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                TextButton(onClick = {
                    onSaveLayout(profileKey, selectedMode, isLandscape, editableButtons)
                    onUpdateDefaultMode(selectedMode)
                    onNotify(if (strings.isArabic) "تم حفظ تخطيط الأزرار" else "Controller layout saved")
                }) {
                    Text(if (strings.isArabic) "حفظ" else "Save", color = CyberCyan, fontWeight = FontWeight.Bold)
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onBackground,
                navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                actionIconContentColor = MaterialTheme.colorScheme.onBackground
            )
        )

        // Profile + Mode + Orientation Selectors
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = profileKey == "global",
                    onClick = { profileKey = "global" },
                    label = { Text(if (strings.isArabic) "التخطيط العام" else "Global") }
                )
            }
            items(games.take(6)) { g ->
                FilterChip(
                    selected = profileKey == g.id,
                    onClick = { profileKey = g.id },
                    label = { Text(g.title, maxLines = 1) }
                )
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(ControllerMode.entries) { mode ->
                FilterChip(
                    selected = selectedMode == mode,
                    onClick = { selectedMode = mode },
                    label = { Text(mode.label(strings.isArabic)) }
                )
            }
            item {
                FilterChip(
                    selected = isLandscape,
                    onClick = { isLandscape = !isLandscape },
                    label = { Text(if (isLandscape) "Landscape" else "Portrait") }
                )
            }
        }

        // Interactive Drag & Drop Layout Sandbox (strictly LTR coordinates)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF0A0518))
                    .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
            ) {
                val boxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                val boxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)

                Text(
                    text = if (strings.isArabic) "اسحب أي زر لتغيير مكانه • اضغط لاختياره" else "Drag any button to reposition • Tap to customize",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp)
                )

                editableButtons.forEach { btn ->
                    val isSel = btn.buttonId == selectedButtonId
                    val sizeDp = (52f * btn.scale).dp
                    Box(
                        modifier = Modifier
                            .offset {
                                val sPx = sizeDp.toPx()
                                IntOffset(
                                    (btn.xFraction * boxW - sPx / 2f).roundToInt(),
                                    (btn.yFraction * boxH - sPx / 2f).roundToInt()
                                )
                            }
                            .size(sizeDp)
                            .alpha(if (btn.visible) btn.alpha else 0.25f)
                            .clip(CircleShape)
                            .background(Color(btn.colorHex).copy(alpha = 0.35f))
                            .border(
                                width = if (isSel) 2.5.dp else 1.2.dp,
                                color = if (isSel) CyberCyan else Color(btn.colorHex),
                                shape = CircleShape
                            )
                            .clickable { selectedButtonId = btn.buttonId }
                            .pointerInput(btn.buttonId, boxW, boxH) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    selectedButtonId = btn.buttonId
                                    editableButtons = editableButtons.map { item ->
                                        if (item.buttonId == btn.buttonId) {
                                            item.copy(
                                                xFraction = (item.xFraction + dragAmount.x / boxW).coerceIn(0.06f, 0.94f),
                                                yFraction = (item.yFraction + dragAmount.y / boxH).coerceIn(0.08f, 0.92f)
                                            )
                                        } else item
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(btn.buttonId.defaultLabel, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }

        // Selected Button Inspector
        if (selectedBtn != null) {
            NeonCard(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${selectedBtn.buttonId.name} (${selectedBtn.buttonId.defaultLabel})", fontWeight = FontWeight.Bold, color = CyberCyan)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (strings.isArabic) "إظهار" else "Visible", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.width(6.dp))
                        Switch(
                            checked = selectedBtn.visible,
                            onCheckedChange = { vis ->
                                editableButtons = editableButtons.map {
                                    if (it.buttonId == selectedBtn.buttonId) it.copy(visible = vis) else it
                                }
                            }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (strings.isArabic) "الحجم" else "Size", modifier = Modifier.width(64.dp), style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = selectedBtn.scale,
                        onValueChange = { sc ->
                            editableButtons = editableButtons.map {
                                if (it.buttonId == selectedBtn.buttonId) it.copy(scale = sc) else it
                            }
                        },
                        valueRange = 0.6f..1.5f,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (strings.isArabic) "الشفافية" else "Alpha", modifier = Modifier.width(64.dp), style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = selectedBtn.alpha,
                        onValueChange = { al ->
                            editableButtons = editableButtons.map {
                                if (it.buttonId == selectedBtn.buttonId) it.copy(alpha = al) else it
                            }
                        },
                        valueRange = 0.25f..1.0f,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val palette = listOf(0xFF9D4EDD, 0xFF00F5D4, 0xFFFF007F, 0xFFFFD166, 0xFF4EA8DE)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        palette.forEach { c ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(c))
                                    .border(
                                        width = if (selectedBtn.colorHex == c) 2.5.dp else 1.dp,
                                        color = Color.White,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        editableButtons = editableButtons.map {
                                            if (it.buttonId == selectedBtn.buttonId) it.copy(colorHex = c) else it
                                        }
                                    }
                            )
                        }
                    }
                    TextButton(onClick = {
                        editableButtons = MainViewModel.defaultButtonsForMode(selectedMode, isLandscape)
                    }) {
                        Text(if (strings.isArabic) "إعادة ضبط" else "Reset")
                    }
                }
            }
        }
    }
}
