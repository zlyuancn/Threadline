package cn.zly.threadline.ui.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zly.threadline.core.CoreSnapshot
import cn.zly.threadline.core.EndpointMode
import cn.zly.threadline.ui.ModeSwitch
import cn.zly.threadline.ui.ScreenHeader
import cn.zly.threadline.ui.StatusDot
import cn.zly.threadline.ui.theme.TlColors
import uniffi.tl_mobile.TunnelInfo

/**
 * 首屏 = 应用磁贴：只放 `inApp` 的服务。
 *
 * A1.4 阶段点磁贴还不能打开内置浏览器（A3 才有 WebView 宿主），这里只把布局与信息层次钉死。
 */
@Composable
fun AppsScreen(
    snapshot: CoreSnapshot,
    onSwitchMode: (EndpointMode) -> Unit,
    onOpenImport: () -> Unit,
    onOpenApp: (TunnelInfo) -> Unit,
) {
    val apps = snapshot.tunnels.filter { it.inApp }.sortedBy { it.name }
    val running = apps.count { it.state == "running" }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "应用",
            subtitle = buildString {
                append("${apps.size} 个应用")
                if (apps.isNotEmpty()) append(" · $running 个在跑")
                if (snapshot.demo) append(" · 演示数据")
            },
        ) {
            ModeSwitch(mode = snapshot.endpointMode, onChange = onSwitchMode)
            TextButton(onClick = onOpenImport) { Text("导入") }
        }

        if (apps.isEmpty()) {
            EmptyApps(
                hint = if (snapshot.ready) "还没有导入任何配置" else "核心还没有起来",
                onOpenImport = onOpenImport,
            )
            return@Column
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(apps, key = { it.id }) { tunnel ->
                AppTile(tunnel = tunnel, onClick = { onOpenApp(tunnel) })
            }
            if (snapshot.error != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    NoticeCard(text = snapshot.error!!, color = TlColors.Err)
                }
            }
        }
    }
}

@Composable
private fun AppTile(tunnel: TunnelInfo, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(118.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = TlColors.Card),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(13.dp)) {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Glyph(name = tunnel.name)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = tunnel.name,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TlColors.Ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "${tunnel.localHost}:${tunnel.localPort}",
                    fontSize = 11.sp,
                    color = TlColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                StatusDot(state = tunnel.state)
            }
        }
    }
}

/** 名称首字当图标（还没有「图标上传」这一步；A2 之后再谈）。 */
@Composable
private fun Glyph(name: String) {
    val palette = listOf(
        TlColors.Brand,
        TlColors.Wan,
        Color(0xFF0E9384),
        Color(0xFFDD2590),
        Color(0xFFF79009),
    )
    val color = palette[(name.hashCode().let { if (it < 0) -it else it }) % palette.size]
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.take(1),
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun EmptyApps(hint: String, onOpenImport: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopCenter) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = TlColors.Card),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(TlColors.BrandSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("⊞", fontSize = 26.sp, color = TlColors.Brand)
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "从电脑带一份配置过来",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TlColors.Ink,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "$hint。手机只消费配置：扫码（同一 WiFi）或用电脑导出的 .tlmobile 文件。",
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = TlColors.Muted,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = onOpenImport, modifier = Modifier.fillMaxWidth().height(46.dp)) {
                    Text("导入配置", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun NoticeCard(text: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.08f))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(999.dp)).background(color))
        Spacer(Modifier.width(8.dp))
        Text(text = text, fontSize = 12.5.sp, lineHeight = 18.sp, color = color)
    }
}
