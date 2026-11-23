package cn.zly.threadline.ui.tunnels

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zly.threadline.core.CoreSnapshot
import cn.zly.threadline.core.EndpointMode
import cn.zly.threadline.ui.ModeSwitch
import cn.zly.threadline.ui.ScreenHeader
import cn.zly.threadline.ui.StateChip
import cn.zly.threadline.ui.StatusDot
import cn.zly.threadline.ui.theme.TlColors
import uniffi.tl_mobile.ServerInfo
import uniffi.tl_mobile.TunnelInfo

/**
 * 隧道页：按服务器（SSH 会话）分组，每条会话一张卡，卡上是它的服务。
 *
 * 卡头那把开关是「这组服务」的总开关：组内全在跑就全停，否则全起。
 * 真正的会话级开关要等 A2 的 keeper，这里的映射每一步都真的调到核心（见 `CoreRepository`）。
 */
@Composable
fun TunnelsScreen(
    snapshot: CoreSnapshot,
    onSwitchMode: (EndpointMode) -> Unit,
    onToggleServer: (String) -> Unit,
    onToggleTunnel: (TunnelInfo, Boolean) -> Unit,
    onOpenImport: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "隧道",
            subtitle = "按服务器分组的 SSH 会话 · 一条会话承载多个服务",
        ) {
            ModeSwitch(mode = snapshot.endpointMode, onChange = onSwitchMode)
            TextButton(onClick = onOpenImport) { Text("导入") }
        }

        if (snapshot.servers.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopCenter) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = TlColors.Card),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(24.dp)) {
                        Text("还没有服务器", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TlColors.Ink)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "服务器与隧道都由电脑端配置，手机端只消费。先导入一份配置。",
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            color = TlColors.Muted,
                        )
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = onOpenImport) { Text("导入配置") }
                    }
                }
            }
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(snapshot.servers, key = { it.id }) { server ->
                val group = snapshot.tunnels.filter { it.serverId == server.id }
                ServerCard(
                    server = server,
                    tunnels = group,
                    mode = snapshot.endpointMode,
                    onToggleServer = { onToggleServer(server.id) },
                    onToggleTunnel = onToggleTunnel,
                )
            }
            if (snapshot.error != null) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(TlColors.Err.copy(alpha = 0.08f))
                            .padding(12.dp),
                    ) {
                        Text(
                            text = snapshot.error!!,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = TlColors.Err,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerCard(
    server: ServerInfo,
    tunnels: List<TunnelInfo>,
    mode: EndpointMode,
    onToggleServer: () -> Unit,
    onToggleTunnel: (TunnelInfo, Boolean) -> Unit,
) {
    val allRunning = tunnels.isNotEmpty() && tunnels.all { it.state == "running" }
    val endpoint = when (mode) {
        EndpointMode.Lan -> server.endpointLan
        EndpointMode.Wan -> server.endpointWan
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = TlColors.Card),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            if (allRunning) TlColors.Ok.copy(alpha = 0.12f)
                            else TlColors.Bg,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    StatusDot(state = if (allRunning) "running" else "stopped", size = 8.dp)
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = server.name,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TlColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(6.dp))
                        if (tunnels.any { it.state == "running" }) {
                            StateChip(state = "running")
                        }
                    }
                    Text(
                        text = buildString {
                            append(endpoint ?: "没有${mode.label}入口")
                            append(" · ${server.username}")
                        },
                        fontSize = 11.5.sp,
                        color = if (endpoint == null) TlColors.Warn else TlColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (server.needsCredential) {
                        Text(
                            text = server.sessionError ?: "这台还没有登录材料",
                            fontSize = 11.5.sp,
                            color = TlColors.Warn,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = allRunning,
                    onCheckedChange = { onToggleServer() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = TlColors.Brand,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color(0xFFD0D5DD),
                        uncheckedBorderColor = Color.Transparent,
                    ),
                )
            }

            if (tunnels.isEmpty()) {
                HorizontalDivider(color = TlColors.Line)
                Text(
                    text = "这台服务器上还没有服务",
                    fontSize = 12.5.sp,
                    color = TlColors.Muted,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                )
            } else {
                tunnels.forEachIndexed { index, tunnel ->
                    if (index == 0) HorizontalDivider(color = TlColors.Line)
                    TunnelRow(tunnel = tunnel, onToggle = { onToggleTunnel(tunnel, tunnel.state != "running") })
                    if (index != tunnels.lastIndex) {
                        HorizontalDivider(color = TlColors.Line.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }
}

@Composable
private fun TunnelRow(tunnel: TunnelInfo, onToggle: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(state = tunnel.state, size = 8.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tunnel.name,
                fontSize = 14.sp,
                color = TlColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${tunnel.localHost}:${tunnel.localPort} → ${tunnel.remoteHost}:${tunnel.remotePort}",
                fontSize = 11.sp,
                color = TlColors.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val error = tunnel.lastError
            if (error != null && tunnel.state != "running") {
                Text(
                    text = error,
                    fontSize = 11.sp,
                    color = TlColors.Warn,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = tunnel.state == "running",
            onCheckedChange = { onToggle() },
            modifier = Modifier.scale(0.8f),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = TlColors.Brand,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFFD0D5DD),
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}
