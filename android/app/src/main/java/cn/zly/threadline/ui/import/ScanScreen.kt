package cn.zly.threadline.ui.import

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.zly.threadline.ui.Hint
import cn.zly.threadline.ui.ScreenHeader
import cn.zly.threadline.ui.theme.TlColors
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

/**
 * 扫码页（A1.5「同一 WiFi」通道）：扫电脑上的二维码，地址码与口令码都认。
 *
 * 两种码**互不依赖**：谁先扫到谁先生效，另一项可以稍后再扫（口令也能手动粘）。
 * 桌面端是两段式的——地址码在时口令不在屏幕上，地址被取走后地址码立刻失效并显示口令码，
 * 所以正常顺序是「先扫地址 → 手机上取包 → 再扫口令」。
 *
 * 相机只在页面可见时打开：`onDispose` 立刻解绑，不在后台占着摄像头。
 */
@Composable
internal fun ScanScreen(
    hasBundle: Boolean,
    onClose: () -> Unit,
    onOutcome: (ScanOutcome) -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var granted by remember { mutableStateOf(hasCameraPermission(context)) }
    var asked by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    // 一次只认一个结果：扫到有效码后就不再往回调塞东西（相机随后被本页卸载）。
    var handled by remember { mutableStateOf(false) }

    val noPermissionText = "没有相机权限就扫不了码。可以在系统设置里给 Threadline 打开相机权限，" +
        "也可以先用手边的 .tlmobile 文件导入。"
    val blockedText = "相机权限已被拒绝：点下面的按钮会跳到系统设置，给 Threadline 打开「相机」权限后回来就能扫；" +
        "也可以先用手边的 .tlmobile 文件导入。"
    // 系统不再弹授权框（拒绝且不再询问 / 权限被标成 USER_FIXED）时，只能去系统设置里开。
    val blocked = denied && activity != null &&
        !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) {
            denied = false
            problem = null
        } else {
            denied = true
            problem = noPermissionText
        }
    }

    // 从系统设置授权回来时重新检查，授权了就直接进相机。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val ok = hasCameraPermission(context)
                if (ok) {
                    granted = true
                    denied = false
                    problem = null
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        if (!granted && !asked) {
            asked = true
            permission.launch(Manifest.permission.CAMERA)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(TlColors.Bg)) {
        ScreenHeader(
            title = "扫电脑上的二维码",
            subtitle = if (hasBundle) "配置包已到手：再扫口令码" else "地址码与口令码都认，先扫哪个都行",
        ) {
            TextButton(onClick = onClose) {
                Text("关闭", color = TlColors.Brand, fontSize = 14.sp)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp)
                .background(Color.Black, RoundedCornerShape(18.dp)),
        ) {
            if (granted) {
                CameraScanner { text ->
                    if (handled) return@CameraScanner
                    when (val outcome = classifyScan(text)) {
                        // 私网 / 超时 / 体积 / 内容类型由核心判：这里只看形状。
                        is ScanOutcome.Unknown -> problem =
                            "这不是 Threadline 的二维码（只认 http:// 局域网地址或 32 位口令）"

                        else -> {
                            handled = true
                            problem = null
                            onOutcome(outcome)
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = if (blocked) blockedText else problem ?: "正在申请相机权限…",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = {
                        if (blocked) {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            )
                            runCatching { context.startActivity(intent) }
                        } else {
                            permission.launch(Manifest.permission.CAMERA)
                        }
                    }) {
                        Text(if (blocked) "去系统设置授权" else "授予相机权限")
                    }
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (problem != null && granted) {
                Text(
                    text = problem!!,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = TlColors.Err,
                )
                Spacer(Modifier.height(8.dp))
            }
            Hint(
                if (hasBundle) {
                    "地址取走后电脑会切到口令态：屏幕上换成一张口令码，对着它扫一下就会自动填入并解密。"
                } else {
                    "电脑上「设置 → 配置迁移 → 分享到局域网」会先出现地址码。" +
                        "手机与电脑要连同一个 WiFi；地址只能用一次，过期就让电脑点「重新生成」。"
                },
            )
        }
    }
}

/** 相机预览 + 条码分析。识别器只开 QR 一种格式，其余留空档。 */
@Composable
private fun CameraScanner(onText: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnText by rememberUpdatedState(onText)
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(lifecycleOwner, previewView) {
        val executor = Executors.newSingleThreadExecutor()
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build(),
        )
        var provider: ProcessCameraProvider? = null
        var disposed = false

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (disposed) return@addListener
            val cameraProvider = runCatching { future.get() }.getOrElse { return@addListener }
            provider = cameraProvider
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val analysis = ImageAnalysis.Builder()
                // 只处理最新一帧：扫码不需要每一帧，积压只会让预览变卡。
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(executor) { proxy -> readBarcode(proxy, scanner, currentOnText) } }
            runCatching {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis,
                )
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            disposed = true
            runCatching { provider?.unbindAll() }
            runCatching { scanner.close() }
            executor.shutdown()
        }
    }

    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
}

/** 单帧识别。`proxy` 无论成败都要关，否则分析器会卡在上一帧。 */
private fun readBarcode(proxy: ImageProxy, scanner: BarcodeScanner, onText: (String) -> Unit) {
    val mediaImage = proxy.image
    if (mediaImage == null) {
        proxy.close()
        return
    }
    val image = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
    scanner.process(image)
        .addOnSuccessListener { barcodes ->
            barcodes.firstNotNullOfOrNull { it.rawValue }?.let(onText)
        }
        .addOnCompleteListener { proxy.close() }
}

private fun hasCameraPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
