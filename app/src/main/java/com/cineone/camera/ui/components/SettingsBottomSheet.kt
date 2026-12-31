package com.cineone.camera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cineone.camera.camera.AudioBitratePreset
import com.cineone.camera.camera.HdrColorMode
import com.cineone.camera.camera.VideoBitratePreset
import com.cineone.camera.camera.VideoCodecType
import com.cineone.camera.ui.CameraUiState
import com.cineone.camera.ui.theme.CineBlack
import com.cineone.camera.ui.theme.CineMuted
import com.cineone.camera.ui.theme.CineSurface
import com.cineone.camera.ui.theme.CineSurfaceElevated
import com.cineone.camera.ui.theme.CineWhite
import com.cineone.camera.ui.theme.CineYellow

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsBottomSheet(
    state: CameraUiState,
    onDismiss: () -> Unit,
    onSelectCodec: (VideoCodecType) -> Unit,
    onSelectBitrate: (VideoBitratePreset) -> Unit,
    onAudioEnabledChange: (Boolean) -> Unit,
    onSelectAudioBitrate: (AudioBitratePreset) -> Unit,
    onStabilizationChange: (Boolean) -> Unit,
    onGridChange: (Boolean) -> Unit,
    onFocusPeakingChange: (Boolean) -> Unit,
    onScanQrChange: (Boolean) -> Unit,
    onHdr10BitChange: (Boolean) -> Unit,
    onSelectHdrColorMode: (HdrColorMode) -> Unit,
    onKeepModeChange: (Boolean) -> Unit,
    onKeepFiltersChange: (Boolean) -> Unit,
    onKeepHdrCodecChange: (Boolean) -> Unit,
    onKeepGridStabChange: (Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lens = state.activeLens
    val caps = state.capabilities

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CineSurface,
        contentColor = CineWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "CineOne Settings",
                color = CineWhite,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(16.dp))
            SectionHeader("VIDEO CODEC")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                caps?.availableCodecs.orEmpty().forEach { codec ->
                    ChoiceChip(
                        label = codec.label,
                        selected = codec == state.selectedCodec,
                        onClick = { onSelectCodec(codec) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            SectionHeader("VIDEO BITRATE")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VideoBitratePreset.entries.forEach { preset ->
                    ChoiceChip(
                        label = preset.label,
                        selected = preset == state.videoBitrate,
                        onClick = { onSelectBitrate(preset) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            ToggleRow(
                title = "Record Audio (AAC 48 kHz)",
                checked = state.audioEnabled,
                onCheckedChange = onAudioEnabledChange
            )

            if (state.audioEnabled) {
                Spacer(modifier = Modifier.height(8.dp))
                SectionHeader("AUDIO BITRATE")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioBitratePreset.entries.forEach { preset ->
                        ChoiceChip(
                            label = preset.label,
                            selected = preset == state.audioBitrate,
                            onClick = { onSelectAudioBitrate(preset) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            ToggleRow(
                title = "Video Stabilization",
                checked = state.stabilizationEnabled,
                onCheckedChange = onStabilizationChange
            )
            ToggleRow(
                title = "Rule-of-Thirds Grid (3×3)",
                checked = state.gridEnabled,
                onCheckedChange = onGridChange
            )
            ToggleRow(
                title = "Focus Peaking (Preview Only)",
                checked = state.focusPeakingEnabled,
                onCheckedChange = onFocusPeakingChange
            )
            ToggleRow(
                title = "Scan QR Codes (UPI / Links)",
                checked = state.scanQrEnabled,
                onCheckedChange = onScanQrChange
            )
            if (caps?.supportsEncoderHdr10 == true || caps?.supportsEncoderMain10 == true) {
                ToggleRow(
                    title = "10-bit HDR10 Recording (HEVC Encoder)",
                    checked = state.hdr10BitEnabled,
                    onCheckedChange = onHdr10BitChange
                )
                if (state.hdr10BitEnabled) {
                    Spacer(modifier = Modifier.height(6.dp))
                    SectionHeader("HDR CURVE / PROFILE")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HdrColorMode.entries.forEach { mode ->
                            ChoiceChip(
                                label = mode.label,
                                selected = mode == state.hdrColorMode,
                                onClick = { onSelectHdrColorMode(mode) }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = CineSurfaceElevated)
            Spacer(modifier = Modifier.height(14.dp))

            SectionHeader("SETTINGS TO KEEP")
            ToggleRow(
                title = "Camera Mode",
                checked = state.keepMode,
                onCheckedChange = onKeepModeChange
            )
            ToggleRow(
                title = "Filters & Intensity",
                checked = state.keepFilters,
                onCheckedChange = onKeepFiltersChange
            )
            ToggleRow(
                title = "HDR, Codec & Resolution",
                checked = state.keepHdrCodec,
                onCheckedChange = onKeepHdrCodecChange
            )
            ToggleRow(
                title = "Grid, Stabilization & Focus Peaking",
                checked = state.keepGridStab,
                onCheckedChange = onKeepGridStabChange
            )

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = CineSurfaceElevated)
            Spacer(modifier = Modifier.height(14.dp))

            SectionHeader("DEVICE CAMERA2 CAPABILITIES")
            Spacer(modifier = Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CineBlack)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DiagnosticRow("Hardware Level", lens?.hardwareLevel ?: "UNKNOWN")
                DiagnosticRow("Active Camera ID", lens?.cameraId ?: "-")
                DiagnosticRow("All Camera IDs", caps?.allCameraIds?.joinToString(", ") ?: "-")
                DiagnosticRow(
                    "Video Encoders",
                    caps?.availableCodecs?.joinToString(", ") { it.label } ?: "-"
                )
                val hdrProfiles = buildList {
                    if (lens?.supportsHlg10 == true) add("HLG10")
                    if (lens?.supportsHdr10 == true) add("HDR10")
                }.ifEmpty { listOf("None") }.joinToString(", ")
                DiagnosticRow("10-bit HDR Profiles", hdrProfiles)
                DiagnosticRow(
                    "HEVC 10-bit Encoder",
                    caps?.hevc10BitProfiles?.ifEmpty { listOf("None") }?.joinToString(", ") ?: "None"
                )
                DiagnosticRow("Manual Sensor", if (lens?.supportsManualSensor == true) "Supported" else "Locked")
                DiagnosticRow("Manual Focus", if (lens?.supportsManualFocus == true) "Supported" else "Locked")
                DiagnosticRow("RAW Capture", if (lens?.supportsRaw == true) "Supported" else "Unsupported")
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        color = CineMuted,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (selected) CineBlack else CineWhite,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) CineYellow else CineSurfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    )
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, color = CineWhite, fontSize = 14.sp)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = CineBlack,
                checkedTrackColor = CineYellow,
                uncheckedThumbColor = CineMuted,
                uncheckedTrackColor = CineSurfaceElevated
            )
        )
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, color = CineMuted, fontSize = 12.sp)
        Text(
            text = value,
            color = CineYellow,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold
        )
    }
}
