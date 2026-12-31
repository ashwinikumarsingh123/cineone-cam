package com.cineone.camera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cineone.camera.camera.LensInfo
import com.cineone.camera.ui.theme.CineTranslucentPill
import com.cineone.camera.ui.theme.CineWhite
import com.cineone.camera.ui.theme.CineYellow

@Composable
fun LensSelectorPills(
    lenses: List<LensInfo>,
    activeLens: LensInfo?,
    onSelectLens: (LensInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    if (lenses.isEmpty()) return

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(CineTranslucentPill)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        lenses.forEach { lens ->
            val isSelected = lens.cameraId == activeLens?.cameraId
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) CineWhite else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { onSelectLens(lens) }
            ) {
                Text(
                    text = lens.displayLabel,
                    color = if (isSelected) CineYellow else CineWhite,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium
                )
            }
        }
    }
}
