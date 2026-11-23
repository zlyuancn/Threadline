package cn.zly.threadline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zly.threadline.core.EndpointMode
import cn.zly.threadline.ui.theme.TlColors

/** 页头：标题 + 一行说明 + 右侧动作（与原型 `.appbar` 同构）。 */
@Composable
fun ScreenHeader(
    title: String,
    subtitle: String,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                color = TlColors.Ink,
            )
            Text(
                text = subtitle,
                fontSize = 12.5.sp,
                color = TlColors.Muted,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            actions()
        }
    }
}

/** 服务状态词与桌面同一份词表（核心给的就是这些字符串）。 */
fun tunnelStateLabel(state: String): String = when (state) {
    "running" -> "运行中"
    "connecting" -> "连接中"
    "needs_trust" -> "待确认指纹"
    "backoff" -> "重试中"
    "error" -> "出错"
    else -> "已停止"
}

fun tunnelStateColor(state: String): Color = when (state) {
    "running" -> TlColors.Ok
    "connecting", "backoff", "needs_trust" -> TlColors.Warn
    "error" -> TlColors.Err
    else -> TlColors.Off
}

@Composable
fun StateChip(state: String) {
    val color = tunnelStateColor(state)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = tunnelStateLabel(state),
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun StatusDot(state: String, size: Dp = 9.dp) {
    val color = tunnelStateColor(state)
    Box(
        modifier = Modifier
            .size(size + 6.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(modifier = Modifier.size(size).clip(CircleShape).background(color))
    }
}

/**
 * 「内网 ⇄ 外网」二态开关：整行可点，比会话开关小一号（原型里刻意区分两者）。
 * 位置是客户端偏好，核心只按它选入口。
 */
@Composable
fun ModeSwitch(mode: EndpointMode, onChange: (EndpointMode) -> Unit) {
    val wan = mode == EndpointMode.Wan
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable { onChange(if (wan) EndpointMode.Lan else EndpointMode.Wan) }
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = EndpointMode.Lan.label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (wan) TlColors.Off else TlColors.Brand,
        )
        Spacer(Modifier.width(6.dp))
        Switch(
            checked = wan,
            onCheckedChange = null,
            modifier = Modifier.scale(0.72f),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = TlColors.Wan,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFFD0D5DD),
                uncheckedBorderColor = Color.Transparent,
            ),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = EndpointMode.Wan.label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (wan) TlColors.Wan else TlColors.Off,
        )
    }
}

/** 小节标题（原型 `.section-title`）。 */
@Composable
fun SectionTitle(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
        color = TlColors.Muted,
        modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp),
    )
}

/** 说明性正文：不画成可点，也不截断。 */
@Composable
fun Hint(text: String) {
    Text(
        text = text,
        fontSize = 12.5.sp,
        lineHeight = 19.sp,
        color = TlColors.Muted,
        style = MaterialTheme.typography.bodySmall,
    )
}
