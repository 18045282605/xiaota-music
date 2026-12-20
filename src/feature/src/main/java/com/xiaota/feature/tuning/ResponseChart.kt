package com.xiaota.feature.tuning

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xiaota.core.tuning.ChannelDraft
import com.xiaota.core.tuning.StubResponseModel
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraType
import kotlin.math.abs
import kotlin.math.ceil

/** 频响示意：从上到下叠加 PEQ 高斯/架式形状，只用于工作台可视化，不是引擎/DSP 计算。 */
@Composable
fun FrequencyResponseChart(
    channel: ChannelDraft,
    modifier: Modifier = Modifier,
) {
    val values = remember(channel) {
        val freqs = StubResponseModel.sampleFrequencies(96)
        freqs.map { StubResponseModel.magnitudeDb(channel, it).toFloat() }
    }
    val maxAbs = remember(values) {
        ceil(values.maxOfOrNull { abs(it) } ?: 0f).coerceAtLeast(3f).coerceAtMost(12f)
    }
    val peqCount = channel.eq10ActiveCount + channel.peq.size
    ResponseChart(
        title = "频响示意 · ${channel.name}",
        caption = "10 段 EQ $peqCount 段生效 · ±${maxAbs.toInt()} dB · 示意（非实测）",
        values = values,
        yMin = -maxAbs,
        yMax = maxAbs,
        lineColor = AuroraColors.Accent,
        modifier = modifier,
    )
}

/** 相位示意：延时线性相移 + 极性翻转，折回 (-180, 180]，仅示意。 */
@Composable
fun PhaseResponseChart(
    channel: ChannelDraft,
    modifier: Modifier = Modifier,
) {
    val values = remember(channel) {
        val freqs = StubResponseModel.sampleFrequencies(96)
        freqs.map { StubResponseModel.phaseDeg(channel, it).toFloat() }
    }
    ResponseChart(
        title = "相位示意 · ${channel.name}",
        caption = "延时 ${"%.1f".format(channel.quantizedDelayMs)} ms · 极性 ${if (channel.polarity < 0) "−1" else "+1"} · 示意",
        values = values,
        yMin = -180f,
        yMax = 180f,
        lineColor = AuroraColors.AccentBlue,
        modifier = modifier,
    )
}

@Composable
private fun ResponseChart(
    title: String,
    caption: String,
    values: List<Float>,
    yMin: Float,
    yMax: Float,
    lineColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AuroraRadius.input))
            .background(AuroraColors.Panel.copy(alpha = 0.55f))
            .border(1.dp, AuroraColors.Hairline, RoundedCornerShape(AuroraRadius.input))
            .padding(horizontal = 8.dp, vertical = 5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = AuroraType.caption,
                color = AuroraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = caption,
                style = AuroraType.caption,
                color = AuroraColors.TextDecoration,
                maxLines = 1,
            )
        }
        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(top = 2.dp),
        ) {
            if (values.size < 2) return@Canvas
            val w = size.width
            val h = size.height
            val range = (yMax - yMin).takeIf { it > 0f } ?: 1f
            fun yOf(v: Float): Float = h - ((v - yMin) / range).coerceIn(0f, 1f) * h

            val grid = AuroraColors.Hairline
            // 横向网格：3 条
            for (i in 0..2) {
                val y = h * i / 2f
                drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            }
            // 纵向网格：4 条（对数频轴示意）
            for (i in 0..3) {
                val x = w * i / 3f
                drawLine(grid, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
            }
            // 零线 / 中心线
            if (yMin < 0f && yMax > 0f) {
                val y0 = yOf(0f)
                drawLine(
                    color = AuroraColors.HairlineStrong,
                    start = Offset(0f, y0),
                    end = Offset(w, y0),
                    strokeWidth = 1.2f,
                )
            }

            val path = Path()
            values.forEachIndexed { index, value ->
                val x = w * index / (values.size - 1).toFloat()
                val y = yOf(value)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                color = lineColor,
                style = Stroke(width = 2.2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("20Hz", style = AuroraType.caption, color = AuroraColors.TextDecoration)
            Spacer(Modifier.weight(1f))
            Text("1kHz", style = AuroraType.caption, color = AuroraColors.TextDecoration)
            Spacer(Modifier.weight(1f))
            Text("20kHz", style = AuroraType.caption, color = AuroraColors.TextDecoration)
        }
    }
}
