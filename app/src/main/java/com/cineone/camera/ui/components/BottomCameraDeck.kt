package com.cineone.camera.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cineone.camera.ui.CameraMode
import com.cineone.camera.ui.theme.CineBlack
import com.cineone.camera.ui.theme.CineMuted
import com.cineone.camera.ui.theme.CineRed
import com.cineone.camera.ui.theme.CineSurfaceElevated
import com.cineone.camera.ui.theme.CineWhite
import com.cineone.camera.ui.theme.CineYellow

@Composable
fun BottomCameraDeck(
    mode: CameraMode,
    isRecording: Boolean,
    onSelectMode: (CameraMode) -> Unit,
    onShutterClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onFlipClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(CineBlack)
            .navigationBarsPadding()
            .padding(top = 10.dp, bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Mode Carousel
        Row(
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CameraMode.entries.forEach { entry ->
                val selected = entry == mode
                Text(
                    text = entry.label,
                    color = if (selected) CineYellow else CineMuted,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !isRecording) { onSelectMode(entry) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Gallery | Shutter | Flip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 36.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Gallery Thumbnail button
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(CineSurfaceElevated)
                    .border(1.5.dp, CineWhite.copy(alpha = 0.35f), CircleShape)
                    .clickable(onClick = onGalleryClick)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = "Gallery",
                    tint = CineWhite,
                    modifier = Modifier.size(22.dp)
                )
            }

            // Shutter / Record morph button
            val innerSize by animateDpAsState(
                targetValue = if (isRecording) 28.dp else if (mode == CameraMode.PHOTO) 58.dp else 54.dp,
                label = "shutterSize"
            )
            val innerCorner by animateDpAsState(
                targetValue = if (isRecording) 8.dp else 30.dp,
                label = "shutterCorner"
            )

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .border(3.dp, CineWhite, CircleShape)
                    .clickable(onClick = onShutterClick)
            ) {
                Box(
                    modifier = Modifier
                        .size(innerSize)
                        .clip(RoundedCornerShape(innerCorner))
                        .background(
                            when {
                                isRecording -> CineRed
                                mode == CameraMode.PHOTO -> CineWhite
                                else -> CineRed
                            }
                        )
                )
            }

            // Flip Camera button
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(CineSurfaceElevated)
                    .clickable(enabled = !isRecording, onClick = onFlipClick)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Cameraswitch,
                    contentDescription = "Flip Camera",
                    tint = if (isRecording) CineMuted else CineWhite,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}
