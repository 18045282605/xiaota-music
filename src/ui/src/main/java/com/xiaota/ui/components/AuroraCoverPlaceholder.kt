package com.xiaota.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraType

/**
 * 封面占位：无封面/无音频源时的抽象图形，不伪造专辑图。
 * 真封面接入后由 SeamlessCover 替换（M3 后续迭代）。
 */
@Composable
fun AuroraCoverPlaceholder(
    modifier: Modifier = Modifier,
    shape: Shape = AuroraRadius.imageShape,
    label: String? = null,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        AuroraColors.Accent.copy(alpha = 0.32f),
                        AuroraColors.Overlay,
                        AuroraColors.MainCard,
                    ),
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.06f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val short = size.minDimension
            drawCircle(
                color = Color.White.copy(alpha = 0.06f),
                radius = short * 0.34f,
                center = Offset(size.width * 0.78f, size.height * 0.24f),
            )
            drawCircle(
                color = AuroraColors.Accent.copy(alpha = 0.16f),
                radius = short * 0.22f,
                center = Offset(size.width * 0.2f, size.height * 0.82f),
            )
        }
        if (label != null) {
            Text(
                text = label,
                style = AuroraType.caption.copy(fontSize = 13.sp),
                color = AuroraColors.TextTertiary,
            )
        }
    }
}
