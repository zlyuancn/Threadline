package cn.zly.threadline.ui.import

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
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

/** 手机配置包上限。核心解压后另有 8 MB 上限，这一层先挡掉误选的大文件。 */
private const val MAX_BUNDLE_BYTES = 4 * 1024 * 1024

/** 口令位数：电脑端固定生成 32 个 base32 字符，与是否含凭据无关。 */
private const val PASSPHRASE_LEN = 32

/**
 * 导入配置（A1.5，文件通道）。
 *
 * 三步固定：选文件 → 输口令 → **看差异再确认**。中间任何一步失败都停在原地，
 * 不落半套配置；覆盖不可撤销，所以「确认」不是可跳过的一步。
 *
 * 解密与合并都在核心（`previewBundle` / `applyBundle`），这里只负责收集输入与显示。
 * 同一 WiFi 的扫码导入要相机与条码识别组件，留到下一步接入；**不做点了没反应的假按钮**。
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

    // 用户从二维码 / 微信 / 密码管理器搬过来的形态不可控：先在这里对齐核心的规范化口径。
    val normalized = remember(passphrase) {
        passphrase.filter { it.isLetterOrDigit() }.uppercase()
    }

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

    Column(modifier = Modifier.fillMaxSize().background(TlColors.Bg)) {
        ScreenHeader(title = "导入配置", subtitle = "从电脑导出的 .tlmobile 文件") {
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
    onPick: () -> Unit,
    onPassphrase: (String) -> Unit,
    onToggleReveal: () -> Unit,
    onPreview: () -> Unit,
) {
    SectionTitle("1 · 选择文件")
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = TlColors.Card),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            OutlinedButton(onClick = onPick, enabled = !busy) {
                Text(if (hasBytes) "换一个文件" else "选择 .tlmobile 文件")
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = when {
                    fileName == null -> "还没选文件"
                    else -> "$fileName · ${formatSize(sizeBytes)}"
                },
                fontSize = 12.5.sp,
                color = if (fileName == null) TlColors.Muted else TlColors.Ink,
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
                enabled = !busy,
                visualTransformation = if (revealed) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    TextButton(onClick = onToggleReveal, enabled = !busy) {
                        Text(if (revealed) "隐藏" else "显示", fontSize = 12.sp)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "已输入 $normalizedLength / $PASSPHRASE_LEN 位（空格与连字符不计）",
                fontSize = 12.sp,
                color = if (normalizedLength == PASSPHRASE_LEN) TlColors.Ok else TlColors.Muted,
            )
            Spacer(Modifier.height(10.dp))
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
                enabled = !busy,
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
                "同一 WiFi 下扫电脑上的二维码导入要相机与条码识别组件，下一步接入；" +
                    "当前版本先用文件通道（与网络无关）。",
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
