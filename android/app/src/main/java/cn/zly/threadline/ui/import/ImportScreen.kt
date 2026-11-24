package cn.zly.threadline.ui.import

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zly.threadline.core.CoreRepository
import cn.zly.threadline.ui.Hint
import cn.zly.threadline.ui.ScreenHeader
import cn.zly.threadline.ui.SectionTitle
import cn.zly.threadline.ui.theme.TlColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.tl_mobile.BundleAppliedInfo
import uniffi.tl_mobile.BundlePreviewInfo
import uniffi.tl_mobile.MobileException
import java.io.ByteArrayOutputStream

/**
 * 导入配置（A1.5）：两条通道（同一 WiFi 扫码 / `.tlmobile` 文件）+ 一次口令 + 看差异再确认。
 *
 * 三步固定：取到包 → 给口令 → **看差异再确认**。中间任何一步失败都停在原地，
 * 不落半套配置；覆盖不可撤销，所以「确认」不是可跳过的一步。
 *
 * 解密与合并都在核心（`previewBundle` / `applyBundle`），取包也在核心
 * （`fetchShareBundle`：只认私网地址、5 秒超时、4 MB 上限、只收 octet-stream、`TLMB` 魔数）。
 * 界面只负责收集输入与显示，不自己判地址、不自己判格式。
 */
@Composable
fun ImportScreen(onClose: () -> Unit, onImported: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var fileName by remember { mutableStateOf<String?>(null) }
    var sizeBytes by remember { mutableStateOf(0) }
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var passphrase by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<BundlePreviewInfo?>(null) }
    var applied by remember { mutableStateOf<BundleAppliedInfo?>(null) }
    var scanning by remember { mutableStateOf(false) }
    // 与 busy 分开：一个在等网络 / 文件选择器，一个在等口令与解密。
    var fetching by remember { mutableStateOf(false) }
    // 自动解密对同一组「包 + 口令」只试一次：口令错时不能每帧重试（换了包或口令才重试）。
    var autoTried by remember { mutableStateOf<Pair<ByteArray, String>?>(null) }

    // 用户从二维码 / 微信 / 密码管理器搬过来的形态不可控：先在这里对齐核心的规范化口径。
    val normalized = remember(passphrase) { normalizePassphrase(passphrase) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            error = null
            preview = null
            applied = null
            try {
                val picked = withContext(Dispatchers.IO) { readBundle(context, uri) }
                fileName = picked.first
                sizeBytes = picked.second.size
                bytes = picked.second
            } catch (e: Throwable) {
                fileName = null
                sizeBytes = 0
                bytes = null
                error = e.message ?: "读不了这个文件"
            } finally {
                busy = false
            }
        }
    }

    val runPreview: () -> Unit = {
        val data = bytes
        when {
            data == null -> error = "先选一个 .tlmobile 文件"
            normalized.length != PASSPHRASE_LEN -> error = "口令是 $PASSPHRASE_LEN 位，再核对一下"
            else -> scope.launch {
                busy = true
                error = null
                try {
                    preview = CoreRepository.previewBundle(data, normalized)
                } catch (e: Throwable) {
                    error = describeImportError(e)
                } finally {
                    busy = false
                }
            }
        }
        Unit
    }

    val runApply: () -> Unit = {
        val data = bytes
        if (data == null) {
            error = "先选一个 .tlmobile 文件"
        } else {
            scope.launch {
                busy = true
                error = null
                try {
                    applied = CoreRepository.applyBundle(data, normalized)
                    // 核心会自己推 changed()；这里再拉一次，让列表立刻反映结果。
                    CoreRepository.refresh()
                } catch (e: Throwable) {
                    error = describeImportError(e)
                } finally {
                    busy = false
                }
            }
        }
        Unit
    }

    // 两条通道谁先到都行：包与 32 位口令一齐就自动解密，用户不必再点一次「预览」。
    LaunchedEffect(bytes, normalized) {
        val data = bytes
        val key = if (data == null) null else data to normalized
        if (key != null &&
            normalized.length == PASSPHRASE_LEN &&
            preview == null &&
            applied == null &&
            autoTried != key
        ) {
            autoTried = key
            runPreview()
        }
    }

    // 扫码页开着时，系统返回键先退扫码，别把整个导入页一起关掉。
    BackHandler(enabled = scanning) { scanning = false }

    if (scanning) {
        ScanScreen(
            hasBundle = bytes != null,
            onClose = { scanning = false },
            onOutcome = { outcome ->
                when (outcome) {
                    is ScanOutcome.ShareAddress -> {
                        scanning = false
                        if (bytes != null) {
                            error = "配置包已经取到了：接下来扫口令码，或手动粘口令"
                        } else {
                            scope.launch {
                                fetching = true
                                error = null
                                preview = null
                                applied = null
                                try {
                                    val data = CoreRepository.fetchShareBundle(outcome.url)
                                    bytes = data
                                    sizeBytes = data.size
                                    fileName = "局域网分享"
                                } catch (e: Throwable) {
                                    error = describeFetchError(e)
                                } finally {
                                    fetching = false
                                }
                            }
                        }
                    }

                    is ScanOutcome.Passphrase -> {
                        scanning = false
                        error = null
                        passphrase = outcome.passphrase
                    }

                    // 扫错了：留在扫码页继续扫，提示由扫码页自己给。
                    is ScanOutcome.Unknown -> Unit
                }
            },
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize().background(TlColors.Bg)) {
        ScreenHeader(title = "导入配置", subtitle = "同一 WiFi 扫码，或选电脑导出的 .tlmobile 文件") {
            TextButton(onClick = onClose) {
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
            when {
                applied != null -> AppliedCard(applied!!, onDone = onImported)
                preview != null -> PreviewCard(
                    preview = preview!!,
                    busy = busy,
                    onCancel = { preview = null },
                    onConfirm = runApply,
                )

                else -> PickCard(
                    fileName = fileName,
                    sizeBytes = sizeBytes,
                    hasBytes = bytes != null,
                    passphrase = passphrase,
                    revealed = reveal,
                    normalizedLength = normalized.length,
                    busy = busy,
                    fetching = fetching,
                    onScan = { scanning = true },
                    onPick = { picker.launch(arrayOf("*/*")) },
                    onPassphrase = { passphrase = it },
                    onToggleReveal = { reveal = !reveal },
                    onPreview = runPreview,
                )
            }

            if (error != null) {
                Spacer(Modifier.height(12.dp))
                Notice(error!!)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PickCard(
    fileName: String?,
    sizeBytes: Int,
    hasBytes: Boolean,
    passphrase: String,
    revealed: Boolean,
    normalizedLength: Int,
    busy: Boolean,
    fetching: Boolean,
    onScan: () -> Unit,
    onPick: () -> Unit,
    onPassphrase: (String) -> Unit,
    onToggleReveal: () -> Unit,
    onPreview: () -> Unit,
) {
    val locked = busy || fetching

    SectionTitle("1 · 取到配置包")
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = TlColors.Card),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onScan,
                    enabled = !locked,
                    colors = ButtonDefaults.buttonColors(containerColor = TlColors.Brand),
                ) {
                    Text("扫电脑上的二维码")
                }
                Spacer(Modifier.size(10.dp))
                OutlinedButton(onClick = onPick, enabled = !locked) {
                    Text(if (hasBytes) "换文件" else "选文件")
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = when {
                    fetching -> "正在从电脑取包…"
                    fileName == null -> "还没有配置包"
                    else -> "$fileName · ${formatSize(sizeBytes)}"
                },
                fontSize = 12.5.sp,
                color = if (fileName == null) TlColors.Muted else TlColors.Ink,
            )
            Spacer(Modifier.height(6.dp))
            Hint(
                "两条路等价：同一 WiFi 下扫码（地址一次性有效，被取走后电脑会换成口令码），" +
                    "或让对方把 .tlmobile 文件发给你（这条与网络无关）。",
            )
        }
    }

    SectionTitle("2 · 输入口令")
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = TlColors.Card),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            OutlinedTextField(
                value = passphrase,
                onValueChange = onPassphrase,
                label = { Text("口令（$PASSPHRASE_LEN 位）") },
                singleLine = true,
                enabled = !locked,
                visualTransformation = if (revealed) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    TextButton(onClick = onToggleReveal, enabled = !locked) {
                        Text(if (revealed) "隐藏" else "显示", fontSize = 12.sp)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "已输入 $normalizedLength / $PASSPHRASE_LEN 位（空格与连字符不计）",
                    fontSize = 12.sp,
                    color = if (normalizedLength == PASSPHRASE_LEN) TlColors.Ok else TlColors.Muted,
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onScan, enabled = !locked) {
                    Text("扫口令码填入", fontSize = 12.5.sp)
                }
            }
            Spacer(Modifier.height(4.dp))
            Hint(
                "口令在电脑上导出或分享配置时显示；带连字符、大小写混着粘都没关系。" +
                    "电脑上没记下来就只能重新导出——文件本身不含明文。",
            )
        }
    }

    SectionTitle("3 · 看差异再确认")
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = TlColors.Card),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Button(
                onClick = onPreview,
                enabled = !locked,
                colors = ButtonDefaults.buttonColors(containerColor = TlColors.Brand),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = TlColors.Card,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text("处理中…")
                } else {
                    Text("解密并预览")
                }
            }
            Spacer(Modifier.height(10.dp))
            Hint(
                "包与口令都齐了会自动解密（扫完码不用再点一下）；口令不对就停在原地，" +
                    "不会写坏任何配置。",
            )
        }
    }
}

@Composable
private fun PreviewCard(
    preview: BundlePreviewInfo,
    busy: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    SectionTitle("确认改动")
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = TlColors.Card),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "配置来自 ${preview.generatedAt}（导出方 ${preview.appVersion}）",
                fontSize = 12.sp,
                color = TlColors.Muted,
            )
            Spacer(Modifier.height(10.dp))
            CountLine("新增", preview.added, TlColors.Ok)
            CountLine("覆盖", preview.replaced, TlColors.Warn)
            CountLine("保留", preview.kept, TlColors.Muted)
            if (preview.credentials > 0u) {
                Text(
                    text = "随包带来 ${preview.credentials.toInt()} 条登录材料（用手机 Keystore 重新加密）",
                    fontSize = 12.sp,
                    color = TlColors.Muted,
                )
            }
            if (preview.disconnects.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "将被断开重连：${preview.disconnects.joinToString("、")}",
                    fontSize = 12.sp,
                    color = TlColors.Warn,
                )
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = TlColors.Line)
            Spacer(Modifier.height(10.dp))
            Text(
                text = "⚠ 覆盖不可撤销：桌面删掉的服务，重新导入后手机上也会消失。",
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = TlColors.Err,
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onConfirm,
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = TlColors.Brand),
                ) {
                    Text(if (busy) "导入中…" else "确认导入")
                }
                Spacer(Modifier.size(10.dp))
                OutlinedButton(onClick = onCancel, enabled = !busy) {
                    Text("取消")
                }
            }
        }
    }
}

@Composable
private fun AppliedCard(applied: BundleAppliedInfo, onDone: () -> Unit) {
    SectionTitle("导入完成")
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = TlColors.Card),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "新增 ${applied.added.toInt()} 台 · 覆盖 ${applied.replaced.toInt()} 台 · " +
                    "保留 ${applied.kept.toInt()} 台",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = TlColors.Ink,
            )
            if (applied.renamed.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "有重名自动改了名：${applied.renamed.joinToString("；")}",
                    fontSize = 12.sp,
                    color = TlColors.Muted,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "服务不会自动连：到「隧道」页用开关打开要用的那几条。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = TlColors.Muted,
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onDone,
                colors = ButtonDefaults.buttonColors(containerColor = TlColors.Brand),
            ) {
                Text("完成")
            }
        }
    }
}

@Composable
private fun CountLine(label: String, names: List<String>, color: androidx.compose.ui.graphics.Color) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(text = "$label ${names.size}", fontSize = 13.sp, color = color, fontWeight = FontWeight.SemiBold)
        if (names.isNotEmpty()) {
            Spacer(Modifier.size(8.dp))
            Text(
                text = names.joinToString("、"),
                fontSize = 13.sp,
                color = TlColors.Ink,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun Notice(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(TlColors.Err.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .padding(12.dp),
    ) {
        Text(text = text, fontSize = 12.5.sp, lineHeight = 18.sp, color = TlColors.Err)
    }
}

/**
 * 包错误 → 人能读的话。`code` 由核心给（不解析文案）：
 * 口令错与内容被改动在密码学上不可区分，所以两种原因写在同一句里。
 */
private fun describeImportError(e: Throwable): String = when (e) {
    is MobileException.ImportRejected -> when (e.code) {
        "auth_failed" -> "口令不对，或文件已损坏。口令是电脑上显示的 $PASSPHRASE_LEN 位，可带连字符粘贴。"
        "newer_version" -> "这个文件来自更新的版本：请先升级手机 App。"
        "not_a_bundle" -> "这不是手机配置文件（需要电脑导出的 .tlmobile）。"
        "corrupted" -> "文件已损坏或被改动过，重新导出一次试试。"
        else -> e.reason
    }

    else -> e.message ?: "导入失败"
}

/**
 * 取包失败 → 人能读的话。
 *
 * 核心给的原因本身就可行动（不在局域网 / 对方没响应 / 地址已失效 / 内容不是配置包），
 * 这里只在它没给原因时补一句，不覆盖它的判断。
 */
private fun describeFetchError(e: Throwable): String =
    e.message?.takeIf { it.isNotBlank() }
        ?: "取配置包失败：确认手机和电脑连的是同一个 WiFi，电脑上的分享窗口还开着。"

/** 读选中的文件：先按 4 MB 上限挡住误选，内容对不对由核心判。 */
private fun readBundle(context: Context, uri: Uri): Pair<String, ByteArray> {
    val name = context.contentResolver
        .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        ?: "配置包"

    val data = context.contentResolver.openInputStream(uri)?.use { input ->
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(chunk)
            if (read <= 0) break
            if (buffer.size() + read > MAX_BUNDLE_BYTES) {
                throw IllegalStateException("文件太大：配置包不会超过 4 MB")
            }
            buffer.write(chunk, 0, read)
        }
        buffer.toByteArray()
    } ?: throw IllegalStateException("打不开这个文件")

    return name to data
}

private fun formatSize(bytes: Int): String = when {
    bytes >= 1024 * 1024 -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}
