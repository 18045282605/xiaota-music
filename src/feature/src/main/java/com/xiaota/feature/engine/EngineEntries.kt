package com.xiaota.feature.engine

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType

/**
 * 播放主页入口：音效开关。
 * 语义 = 调音链总开关：关掉时引擎应用 flat 预设，开回来恢复所选预设。
 */
@Composable
fun SoundEffectEntry(
    enabled: Boolean,
    active: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EngineEntryCard(
        label = "音效",
        hint = if (enabled) "调音链生效" else "直通",
        value = if (enabled) "开" else "关",
        valueColor = if (enabled) AuroraColors.Accent else AuroraColors.TextTertiary,
        active = active,
        onClick = onToggle,
        modifier = modifier,
    )
}

/** 播放主页入口：预设选择。点按在已保存预设间轮换，行车态也允许。 */
@Composable
fun PresetEntry(
    presetName: String,
    active: Boolean,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EngineEntryCard(
        label = "预设",
        hint = "点按切换",
        value = presetName,
        valueColor = AuroraColors.TextPrimary,
        active = active,
        onClick = onNext,
        modifier = modifier,
    )
}

@Composable
private fun EngineEntryCard(
    label: String,
    hint: String,
    value: String,
    valueColor: Color,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(AuroraRadius.input))
            .background(AuroraColors.Panel.copy(alpha = 0.72f))
            .border(1.dp, AuroraColors.Hairline, RoundedCornerShape(AuroraRadius.input))
            .then(if (active) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = AuroraSpacing.sm, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = label, style = AuroraType.caption, color = AuroraColors.TextTertiary)
            Spacer(Modifier.weight(1f))
            Text(text = hint, style = AuroraType.caption, color = AuroraColors.TextDecoration)
        }
        Text(
            text = value,
            style = AuroraType.title,
            color = if (active) valueColor else AuroraColors.TextDecoration,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
