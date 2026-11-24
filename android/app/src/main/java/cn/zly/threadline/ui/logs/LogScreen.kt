package cn.zly.threadline.ui.logs

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import cn.zly.threadline.AppDirs
import cn.zly.threadline.log.LogFiles
import cn.zly.threadline.log.LogKind
import cn.zly.threadline.log.TlLog
import cn.zly.threadline.ui.Hint
import cn.zly.threadline.ui.ScreenHeader
import cn.zly.threadline.ui.theme.TlColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime

/**
 * 日志页（A4）：核心与 App 两个来源，查看最近 7 天，可合并导出一份 txt。
 *
 * 读取与导出**由 App 直接读 `<data-dir>/logs`**（与桌面同一口径）：
 * 核心起不来时正是最需要日志的时候，这条路径不能依赖核心。
 * 文件名只走 `LogFiles` 的形状白名单，只在这一个目录里拼路径。
 *
 * 刷新：内容 3 秒、清单 15 秒（`LogFiles` 只读尾部 256 KB，轮询不是 O(文件大小)）。
 */
@Composable
fun LogScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val logsDir = remember(context) { AppDirs.logsDir(context) }

    var kindName by rememberSaveable { mutableStateOf(LogKind.Core.name) }
    var files by remember { mutableStateOf(listOf<String>()) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var lines by rememberSaveable { mutableIntStateOf(LogFiles.DEFAULT_LINES) }
    var tick by remember { mutableIntStateOf(0) }
    var content by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf(false) }

    val kind = LogKind.valueOf(kindName)

    // 文件清单：进入页面 / 切来源 / 点刷新。
    LaunchedEffect(kind, tick) {
        while (true) {
            val names = withContext(Dispatchers.IO) { LogFiles.names(logsDir, kind) }
            files = names
            if (selected == null || selected !in names) selected = names.firstOrNull()
            delay(15_000)
        }
    }

    // 内容：选中文件 / 行数 / 刷新变化时立刻读一次，之后每 3 秒一次。
    LaunchedEffect(kind, selected, lines, tick) {
        while (true) {
            val name = selected
            val text = if (name == null || LogFiles.kindOf(name) != kind) {
                ""
            } else {
                withContext(Dispatchers.IO) {
                    LogFiles.tail(logsDir, name, lines).joinToString("\n")
                }
            }
            content = text
            delay(3_000)
        }
    }

    val export: () -> Unit = {
        if (!exporting) {
            exporting = true
            scope.launch {
                val result = withContext(Dispatchers.IO) { buildExport(context, logsDir) }
                exporting = false
                if (result == null) {
                    Toast.makeText(context, "没有可导出的日志", Toast.LENGTH_SHORT).show()
                } else {
                    runCatching { shareLogs(context, result) }
                        .onFailure {
                            TlLog.w(TAG, "分享导出日志失败：${it.message}")
                            Toast.makeText(context, "导出失败：${it.message}", Toast.LENGTH_SHORT).show()
                        }
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = "日志", subtitle = "核心 / App 的运行记录，保留最近 7 天") {
            TextButton(onClick = onClose) {
                Text("返回", color = TlColors.Brand, fontSize = 14.sp)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogKind.entries.forEach { item ->
                    Chip(item.label, item == kind) { kindName = item.name }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { tick++ }) {
                    Text("刷新", color = TlColors.Brand, fontSize = 12.5.sp)
                }
                TextButton(onClick = export, enabled = !exporting) {
                    Text(
                        text = if (exporting) "导出中…" else "导出",
                        color = if (exporting) TlColors.Off else TlColors.Brand,
                        fontSize = 12.5.sp,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (files.isEmpty()) {
                    Text(
                        text = if (kind == LogKind.Core) "核心还没有写过日志" else "App 还没有写过日志",
                        fontSize = 12.sp,
                        color = TlColors.Muted,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                } else {
                    files.forEach { name ->
                        Chip(LogFiles.label(name), name == selected) { selected = name }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("行数", fontSize = 12.sp, color = TlColors.Muted)
                listOf(200, 1000, 2000).forEach { count ->
                    Chip(count.toString(), count == lines) { lines = count }
                }
            }

            Spacer(Modifier.height(8.dp))

            Card(
                modifier = Modifier.fillMaxWidth().weight(1f),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = TlColors.Card),
            ) {
                if (content.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (selected == null) "这个来源还没有日志" else "这个文件是空的",
                            fontSize = 12.5.sp,
                            color = TlColors.Muted,
                        )
                    }
                } else {
                    SelectionContainer {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            Text(
                                text = content,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
                                lineHeight = 15.sp,
                                color = TlColors.Ink,
                            )
                        }
                    }
                }
            }

            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                Hint(
                    "读取与导出都在手机上完成，不经过网络；导出会把核心与 App 两份日志合并成一个 txt，" +
                        "经系统分享发给别人。每个日志最多保留 7 天，内容每 3 秒自动刷新。",
                )
            }
        }
    }
}

/** 合并导出到缓存目录；一份日志都没有时返回 null（界面报「没有可导出的日志」）。 */
private fun buildExport(context: Context, logsDir: File): File? = runCatching {
    val now: LocalDateTime = LocalDateTime.now()
    val dir = AppDirs.exportDir(context)
    // 上一次导出的残留先清掉：cacheDir 会被系统回收，但用户不该看到一堆同名旧包。
    dir.listFiles()?.forEach { it.delete() }
    val dest = File(dir, LogFiles.exportName(now))
    if (LogFiles.export(logsDir, dest) == 0) null else dest
}.onFailure {
    TlLog.w(TAG, "生成导出日志失败：${it.message}")
}.getOrNull()

/** 走系统分享（微信 / 邮件 / 文件），不发网络。 */
private fun shareLogs(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, file.name)
        clipData = ClipData.newRawUri(file.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "导出日志"))
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(end = 6.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) TlColors.BrandSoft else TlColors.Card)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) TlColors.Brand else TlColors.Muted,
        )
    }
}

private const val TAG = "Threadline"
