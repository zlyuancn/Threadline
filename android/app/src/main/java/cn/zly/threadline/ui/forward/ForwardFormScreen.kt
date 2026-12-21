package cn.zly.threadline.ui.forward

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zly.threadline.core.CoreRepository
import cn.zly.threadline.core.CoreSnapshot
import cn.zly.threadline.ui.Hint
import cn.zly.threadline.ui.ScreenHeader
import cn.zly.threadline.ui.theme.TlColors
import kotlinx.coroutines.launch
import uniffi.tl_mobile.ForwardDraft
import uniffi.tl_mobile.TunnelInfo

/**
 * 新建 / 编辑一条应用转发（A2.1）。
 *
 * 只挂到已经导入的服务器上；服务器、凭据、SSH 会话都不在这里改。
 * 表单只做必填与端口数值预检（[ForwardRules]），名称重复 / 端口冲突 / 协议组合等
 * 判定仍由核心模型给出，失败原文显示在按钮上方。
 */
@Composable
fun ForwardFormScreen(
    snapshot: CoreSnapshot,
    serverId: String?,
    editing: TunnelInfo?,
    onClose: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val key = editing?.id ?: "new"
    val servers = snapshot.servers

    var selectedServerId by rememberSaveable(key) {
        mutableStateOf(
            editing?.serverId
                ?: serverId?.takeIf { id -> servers.any { it.id == id } }
                ?: servers.firstOrNull()?.id
                ?: "",
        )
    }
    var name by rememberSaveable(key) { mutableStateOf(editing?.name ?: "") }
    var scheme by rememberSaveable(key) { mutableStateOf(editing?.scheme?.lowercase() ?: "http") }
    var localPort by rememberSaveable(key) {
        mutableStateOf(editing?.localPort?.toString() ?: "")
    }
    var remoteHost by rememberSaveable(key) { mutableStateOf(editing?.remoteHost ?: "") }
    var remotePort by rememberSaveable(key) {
        mutableStateOf(editing?.remotePort?.toString() ?: "")
    }
    var domain by rememberSaveable(key) { mutableStateOf(editing?.domain ?: "") }
    var remoteScheme by rememberSaveable(key) {
        mutableStateOf(
            if (editing == null) {
                "http"
            } else {
                ForwardRules.effectiveRemoteScheme(editing.scheme, editing.remoteScheme)
            },
        )
    }
    var openPath by rememberSaveable(key) { mutableStateOf(editing?.openPath ?: "") }
    var note by rememberSaveable(key) { mutableStateOf(editing?.note ?: "") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val serverName = servers.firstOrNull { it.id == selectedServerId }?.name ?: "请选择服务器"

    val save: () -> Unit = {
        val input = ForwardFormInput(
            serverId = selectedServerId,
            name = name,
            scheme = scheme,
            localPort = localPort,
            remoteHost = remoteHost,
            remotePort = remotePort,
            domain = domain,
            remoteScheme = if (scheme == "https") remoteScheme else "auto",
        )
        val problem = ForwardRules.validate(input)
        if (problem != null) {
            error = problem
        } else {
            val draft = ForwardDraft(
                serverId = selectedServerId,
                name = name.trim(),
                scheme = scheme.trim().lowercase(),
                localPort = (ForwardRules.parsePort(localPort) ?: 0).toUShort(),
                remoteHost = remoteHost.trim(),
                remotePort = (ForwardRules.parsePort(remotePort) ?: 0).toUShort(),
                domain = domain.trim(),
                remoteScheme = input.remoteScheme,
                openPath = openPath.trim(),
                note = note.trim(),
            )
            scope.launch {
                busy = true
                error = null
                try {
                    if (editing == null) {
                        CoreRepository.createForward(draft)
                    } else {
                        CoreRepository.updateForward(editing.id, draft)
                    }
                    onSaved()
                } catch (e: Throwable) {
                    error = e.message?.takeIf { it.isNotBlank() } ?: "保存失败"
                } finally {
                    busy = false
                }
            }
        }
        Unit
    }

    Column(modifier = Modifier.fillMaxSize().background(TlColors.Bg)) {
        ScreenHeader(
            title = if (editing == null) "新建应用转发" else "编辑应用转发",
            subtitle = "只挂到已有服务器；服务器与登录材料仍由电脑端导入",
        ) {
            TextButton(onClick = onClose, enabled = !busy) {
                Text("关闭", color = TlColors.Brand, fontSize = 14.sp)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = TlColors.Card),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                    PickerField(
                        label = "所属服务器",
                        value = serverName,
                        enabled = editing == null && !busy,
                        options = servers.map { it.id to it.name },
                        onSelect = { selectedServerId = it },
                        onOpenBlocked = if (editing != null) {
                            { error = "编辑时不能更换所属服务器；要到别的服务器请新建一条" }
                        } else {
                            null
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("名称") },
                        singleLine = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    PickerField(
                        label = "协议",
                        value = ForwardRules.schemeLabel(scheme),
                        enabled = !busy,
                        options = ForwardRules.SCHEMES.map { it to ForwardRules.schemeLabel(it) },
                        onSelect = {
                            scheme = it
                            if (it == "https" && remoteScheme != "http" && remoteScheme != "https") {
                                remoteScheme = "http"
                            }
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = localPort,
                        onValueChange = { localPort = it.filter(Char::isDigit) },
                        label = { Text("本地端口") },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = remoteHost,
                        onValueChange = { remoteHost = it },
                        label = { Text("远端地址") },
                        singleLine = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = remotePort,
                        onValueChange = { remotePort = it.filter(Char::isDigit) },
                        label = { Text("远端端口") },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (scheme == "https") {
                        Spacer(Modifier.height(10.dp))
                        PickerField(
                            label = "远端协议",
                            value = if (remoteScheme == "http") {
                                "HTTP（本地 TLS 终止）"
                            } else {
                                "HTTPS（透传）"
                            },
                            enabled = !busy,
                            options = listOf(
                                "http" to "HTTP（本地 TLS 终止）",
                                "https" to "HTTPS（透传）",
                            ),
                            onSelect = { remoteScheme = it },
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = domain,
                            onValueChange = { domain = it },
                            label = { Text("域名（HTTPS 必填）") },
                            singleLine = true,
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(4.dp))
                        Hint("域名只写进本地证书 SAN，不需要能解析；手机端暂不做域名访问。")
                        if (remoteScheme == "https") {
                            Spacer(Modifier.height(4.dp))
                            Hint("远端 HTTPS 透传在手机端会因证书域名与回环地址不匹配而打不开；需要能打开请选远端 HTTP。")
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = openPath,
                        onValueChange = { openPath = it },
                        label = { Text("打开路径（可空）") },
                        singleLine = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("备注（可空，最多 120 字）") },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            val message = error
            if (message != null) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TlColors.Err.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    Text(message, fontSize = 12.5.sp, lineHeight = 18.sp, color = TlColors.Err)
                }
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = save,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TlColors.Brand),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        color = androidx.compose.ui.graphics.Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Text(if (editing == null) "创建" else "保存", fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PickerField(
    label: String,
    value: String,
    enabled: Boolean,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    onOpenBlocked: (() -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = {
                    if (enabled) open = true else onOpenBlocked?.invoke()
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(label, fontSize = 11.sp, color = TlColors.Muted)
                    Text(
                        text = value,
                        fontSize = 14.sp,
                        color = if (enabled) TlColors.Ink else TlColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = TlColors.Muted)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (id, text) ->
                    DropdownMenuItem(
                        text = { Text(text, fontSize = 14.sp) },
                        onClick = {
                            open = false
                            onSelect(id)
                        },
                    )
                }
            }
        }
    }
}
