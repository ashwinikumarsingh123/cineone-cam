package com.cineone.camera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cineone.camera.camera.FlashMode
import com.cineone.camera.camera.LensInfo
import com.cineone.camera.camera.VideoCodecType
import com.cineone.camera.camera.VideoResolution
import com.cineone.camera.ui.theme.CineMuted
import com.cineone.camera.ui.theme.CineSurfaceElevated
import com.cineone.camera.ui.theme.CineTranslucentDark
import com.cineone.camera.ui.theme.CineTranslucentPill
import com.cineone.camera.ui.theme.CineWhite
import com.cineone.camera.ui.theme.CineYellow

@Composable
fun TopQuickBar(
    lens: LensInfo?,
    flashMode: FlashMode,
    selectedResolution: VideoResolution?,
    selectedFps: Int,
    selectedCodec: VideoCodecType,
    isRecording: Boolean,
    onSettingsClick: () -> Unit,
    onFlashClick: () -> Unit,
    onSelectResolutionFps: (VideoResolution, Int) -> Unit,
    onCodecClick: () -> Unit,
    onHdrClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showResMenu by remember { mutableStateOf(false) }
    val supportsHdr = (lens?.supportsHlg10 == true) || (lens?.supportsHdr10 == true)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(CineTranslucentDark)
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onSettingsClick, enabled = !isRecording) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = "Settings",
                tint = if (isRecording) CineMuted else CineWhite,
                modifier = Modifier.size(22.dp)
            )
        }

        IconButton(onClick = onFlashClick) {
            val icon = when (flashMode) {
                FlashMode.OFF -> Icons.Rounded.FlashOff
                FlashMode.ON -> Icons.Rounded.FlashOn
                FlashMode.AUTO -> Icons.Rounded.FlashAuto
                FlashMode.TORCH -> Icons.Rounded.FlashlightOn
            }
            Icon(
                imageVector = icon,
                contentDescription = "Flash",
                tint = if (flashMode == FlashMode.OFF) CineWhite else CineYellow,
                modifier = Modifier.size(22.dp)
            )
        }

        Box {
            val resLabel = "${selectedResolution?.shortLabel ?: "FHD"} · $selectedFps"
            Text(
                text = resLabel,
                color = CineWhite,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(CineTranslucentPill)
                    .clickable(enabled = !isRecording) { showResMenu = true }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )

            DropdownMenu(
                expanded = showResMenu,
                onDismissRequest = { showResMenu = false },
                modifier = Modifier.background(CineSurfaceElevated)
            ) {
                val resolutions = lens?.supportedVideoResolutions.orEmpty()
                resolutions.forEach { res ->
                    res.supportedFps.forEach { fps ->
                        val isSelected = res.label == selectedResolution?.label && fps == selectedFps
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "${res.label} (${res.width}×${res.height}) · ${fps}fps",
                                    color = if (isSelected) CineYellow else CineWhite,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = {
                                onSelectResolutionFps(res, fps)
                                showResMenu = false
                            }
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.width(2.dp))

        Text(
            text = selectedCodec.label,
            color = CineYellow,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(CineTranslucentPill)
                .clickable(enabled = !isRecording) { onCodecClick() }
                .padding(horizontal = 10.dp, vertical = 6.dp)
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(CineTranslucentPill)
                .clickable { onHdrClick() }
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Text(
                text = if (supportsHdr) "10-bit" else "SDR",
                color = if (supportsHdr) CineYellow else CineMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
