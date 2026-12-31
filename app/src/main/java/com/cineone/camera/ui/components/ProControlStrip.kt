package com.cineone.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cineone.camera.camera.LensInfo
import com.cineone.camera.ui.ProTab
import com.cineone.camera.ui.theme.CineMuted
import com.cineone.camera.ui.theme.CineTranslucentDark
import com.cineone.camera.ui.theme.CineTranslucentPill
import com.cineone.camera.ui.theme.CineWhite
import com.cineone.camera.ui.theme.CineYellow
import java.util.Locale

private val ISO_PRESETS = listOf(100, 200, 400, 800, 1600, 3200)
private val SHUTTER_PRESETS_NS = listOf(
    1_000_000_000L / 1000,
    1_000_000_000L / 500,
    1_000_000_000L / 250,
    1_000_000_000L / 120,
    1_000_000_000L / 60,
    1_000_000_000L / 48,
    1_000_000_000L / 30,
    1_000_000_000L / 24
)
private val SHUTTER_LABELS = listOf("1/1000", "1/500", "1/250", "1/120", "1/60", "1/48", "1/30", "1/24")
private val WB_PRESETS = listOf(2800, 3200, 4000, 4600, 5200, 5600, 6500, 7500)

@Composable
fun ProControlStrip(
    lens: LensInfo?,
    activeTab: ProTab?,
    manualIso: Int?,
    manualShutterNs: Long?,
    evIndex: Int,
    manualFocusDistance: Float?,
    manualWbKelvin: Int?,
    onSelectTab: (ProTab) -> Unit,
    onIsoChange: (Int?) -> Unit,
    onShutterChange: (Long?) -> Unit,
    onEvChange: (Int) -> Unit,
    onFocusChange: (Float?) -> Unit,
    onWbChange: (Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(CineTranslucentDark)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        if (activeTab != null) {
            ProRulerPanel(
                lens = lens,
                tab = activeTab,
                manualIso = manualIso,
                manualShutterNs = manualShutterNs,
                evIndex = evIndex,
                manualFocusDistance = manualFocusDistance,
                manualWbKelvin = manualWbKelvin,
                onIsoChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onIsoChange(it)
                },
                onShutterChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onShutterChange(it)
                },
                onEvChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onEvChange(it)
                },
                onFocusChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onFocusChange(it)
                },
                onWbChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onWbChange(it)
                }
            )
            Spacer(modifier = Modifier.height(6.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            ProTabButton(
                label = "ISO",
                value = manualIso?.toString() ?: "AUTO",
                isActive = activeTab == ProTab.ISO,
                isManual = manualIso != null,
                onClick = { onSelectTab(ProTab.ISO) }
            )
            ProTabButton(
                label = "SPEED",
                value = manualShutterNs?.let { ns ->
                    val denom = (1_000_000_000L / ns.coerceAtLeast(1L)).coerceAtLeast(1L)
                    "1/$denom"
                } ?: "AUTO",
                isActive = activeTab == ProTab.SPEED,
                isManual = manualShutterNs != null,
                onClick = { onSelectTab(ProTab.SPEED) }
            )
            ProTabButton(
                label = "EV",
                value = String.format(Locale.US, "%.1f", evIndex * (lens?.aeCompensationStep ?: 0.1f)),
                isActive = activeTab == ProTab.EV,
                isManual = evIndex != 0,
                onClick = { onSelectTab(ProTab.EV) }
            )
            ProTabButton(
                label = "FOCUS",
                value = manualFocusDistance?.let { String.format(Locale.US, "%.1f", it) } ?: "AF",
                isActive = activeTab == ProTab.FOCUS,
                isManual = manualFocusDistance != null,
                onClick = { onSelectTab(ProTab.FOCUS) }
            )
            ProTabButton(
                label = "WB",
                value = manualWbKelvin?.let { "${it}K" } ?: "AWB",
                isActive = activeTab == ProTab.WB,
                isManual = manualWbKelvin != null,
                onClick = { onSelectTab(ProTab.WB) }
            )
        }
    }
}

@Composable
private fun ProTabButton(
    label: String,
    value: String,
    isActive: Boolean,
    isManual: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (isActive) CineTranslucentPill else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = value,
            color = if (isManual || isActive) CineYellow else CineWhite,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = label,
            color = if (isActive) CineYellow else CineMuted,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun ProRulerPanel(
    lens: LensInfo?,
    tab: ProTab,
    manualIso: Int?,
    manualShutterNs: Long?,
    evIndex: Int,
    manualFocusDistance: Float?,
    manualWbKelvin: Int?,
    onIsoChange: (Int?) -> Unit,
    onShutterChange: (Long?) -> Unit,
    onEvChange: (Int) -> Unit,
    onFocusChange: (Float?) -> Unit,
    onWbChange: (Int?) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CineTranslucentPill)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "AUTO",
            color = CineYellow,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable {
                    when (tab) {
                        ProTab.ISO -> onIsoChange(null)
                        ProTab.SPEED -> onShutterChange(null)
                        ProTab.EV -> onEvChange(0)
                        ProTab.FOCUS -> onFocusChange(null)
                        ProTab.WB -> onWbChange(null)
                    }
                }
                .padding(horizontal = 8.dp, vertical = 6.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))

        Box(modifier = Modifier.weight(1f)) {
            when (tab) {
                ProTab.ISO -> {
                    if (lens?.supportsManualSensor == true) {
                        val idx = ISO_PRESETS.indexOfFirst { it == manualIso }.coerceAtLeast(0).toFloat()
                        RulerSlider(
                            value = idx,
                            valueRange = 0f..(ISO_PRESETS.lastIndex).toFloat(),
                            steps = ISO_PRESETS.lastIndex - 1,
                            onValueChange = { onIsoChange(ISO_PRESETS[it.toInt().coerceIn(0, ISO_PRESETS.lastIndex)]) }
                        )
                    } else {
                        LockedByHardwareText()
                    }
                }
                ProTab.SPEED -> {
                    if (lens?.supportsManualSensor == true) {
                        val idx = SHUTTER_PRESETS_NS.indexOfFirst { it == manualShutterNs }.coerceAtLeast(0).toFloat()
                        RulerSlider(
                            value = idx,
                            valueRange = 0f..(SHUTTER_PRESETS_NS.lastIndex).toFloat(),
                            steps = SHUTTER_PRESETS_NS.lastIndex - 1,
                            onValueChange = { onShutterChange(SHUTTER_PRESETS_NS[it.toInt().coerceIn(0, SHUTTER_PRESETS_NS.lastIndex)]) }
                        )
                    } else {
                        LockedByHardwareText()
                    }
                }
                ProTab.EV -> {
                    val range = lens?.aeCompensationRange
                    val min = range?.lower ?: -6
                    val max = range?.upper ?: 6
                    if (max > min) {
                        RulerSlider(
                            value = evIndex.toFloat(),
                            valueRange = min.toFloat()..max.toFloat(),
                            steps = (max - min - 1).coerceAtLeast(0),
                            onValueChange = { onEvChange(it.toInt()) }
                        )
                    } else {
                        LockedByHardwareText()
                    }
                }
                ProTab.FOCUS -> {
                    if (lens?.supportsManualFocus == true && lens.minFocusDistance > 0f) {
                        RulerSlider(
                            value = manualFocusDistance ?: 0f,
                            valueRange = 0f..lens.minFocusDistance,
                            steps = 0,
                            onValueChange = { onFocusChange(it) }
                        )
                    } else {
                        LockedByHardwareText()
                    }
                }
                ProTab.WB -> {
                    val idx = WB_PRESETS.indexOfFirst { it == manualWbKelvin }.coerceAtLeast(4).toFloat()
                    RulerSlider(
                        value = idx,
                        valueRange = 0f..(WB_PRESETS.lastIndex).toFloat(),
                        steps = WB_PRESETS.lastIndex - 1,
                        onValueChange = { onWbChange(WB_PRESETS[it.toInt().coerceIn(0, WB_PRESETS.lastIndex)]) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RulerSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    Column {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .padding(horizontal = 8.dp)
        ) {
            val count = 20
            for (i in 0..count) {
                val x = size.width * (i.toFloat() / count)
                val heightFactor = if (i % 5 == 0) 1f else 0.55f
                drawLine(
                    color = if (i % 5 == 0) Color.White.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.3f),
                    start = Offset(x, size.height * (1f - heightFactor)),
                    end = Offset(x, size.height),
                    strokeWidth = if (i % 5 == 0) 2f else 1f
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = CineYellow,
                activeTrackColor = CineYellow,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f)
            ),
            modifier = Modifier.height(26.dp)
        )
    }
}

@Composable
private fun LockedByHardwareText() {
    Text(
        text = "Locked by hardware",
        color = CineMuted,
        fontSize = 12.sp,
        modifier = Modifier.padding(vertical = 8.dp)
    )
}
