package cn.zly.threadline.ui.browser

import android.net.Uri
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import cn.zly.threadline.core.CoreRepository
import cn.zly.threadline.ui.theme.TlColors
import uniffi.tl_mobile.TunnelInfo

/**
 * 内置浏览器：单页单实例 WebView，直接加载 `http://127.0.0.x:port`。
 *
 * - 不做请求代理（`shouldInterceptRequest` 拦不住 WebSocket），WebView 直连核心转发的本地端口；
 * - 地址栏只读（本地入口地址不可编辑），右侧刷新重载当前页；
 * - 返回键先 `goBack()`，到顶再关闭浏览器回应用页；
 * - 离开时暂停并销毁 WebView，不在后台继续渲染。
 */
@Composable
fun BrowserScreen(tunnel: TunnelInfo, onClose: () -> Unit) {
    val context = LocalContext.current
    val url = BrowserUrl.entryUrl(tunnel.scheme, tunnel.localHost, tunnel.localPort.toInt(), tunnel.openPath)
    val unsupported = BrowserUrl.unsupportedReason(tunnel.scheme)

    if (url == null) {
        UnsupportedEntry(tunnel = tunnel, reason = unsupported ?: "这条服务不能在浏览器里打开", onClose = onClose)
        return
    }

    var webView by remember { mutableStateOf<WebView?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val rootPem = remember { CoreRepository.gatewayRootPem() }
    val trust = remember(rootPem) { LocalTlsTrust.fromPem(rootPem) }

    BackHandler {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onClose()
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.let { view ->
                runCatching { view.stopLoading() }
                runCatching { view.onPause() }
                runCatching { view.pauseTimers() }
                runCatching { view.destroy() }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(TlColors.Bg)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = {
                val view = webView
                if (view != null && view.canGoBack()) view.goBack() else onClose()
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = TlColors.Ink)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(TlColors.Card)
                    .clickable {
                        Toast.makeText(context, "本地入口地址，不可编辑", Toast.LENGTH_SHORT).show()
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(
                    text = tunnel.name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TlColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = url,
                    fontSize = 11.sp,
                    color = TlColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(2.dp))
            IconButton(onClick = {
                error = null
                webView?.reload()
            }) {
                Icon(Icons.Filled.Refresh, contentDescription = "刷新", tint = TlColors.Ink)
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        // noVNC 等面板需要不经手势也能播放媒体。
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.setSupportMultipleWindows(false)
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                err: WebResourceError?,
                            ) {
                                if (request?.isForMainFrame == true) {
                                    error = err?.description?.toString() ?: "页面加载失败"
                                }
                            }

                            override fun onReceivedSslError(
                                view: WebView?,
                                handler: SslErrorHandler?,
                                err: android.net.http.SslError?,
                            ) {
                                @Suppress("DEPRECATION")
                                val leaf = err?.certificate?.x509Certificate
                                val host = view?.url?.let { Uri.parse(it).host }
                                    ?: Uri.parse(url).host
                                    ?: ""
                                if (trust != null && err != null &&
                                    trust.shouldProceed(host, err.primaryError, leaf)
                                ) {
                                    // 本地 TLS 终止：叶子确由本机网关根签发且 SAN 含这个回环地址。
                                    handler?.proceed()
                                    return
                                }
                                handler?.cancel()
                                error = "HTTPS 证书校验失败：证书不受信任。手机端只放行本机网关签发的证书；" +
                                    "远端自签证书的透传模式不支持，请改用 http 入口或本地 TLS 终止。"
                            }
                        }
                        loadUrl(url)
                        webView = this
                    }
                },
            )

            val message = error
            if (message != null) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = TlColors.Card),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
                            Text(
                                text = "面板打不开",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TlColors.Ink,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = message,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = TlColors.Muted,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "地址：$url",
                                fontSize = 12.sp,
                                color = TlColors.Muted,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                TextButton(onClick = onClose) { Text("关闭") }
                                Button(onClick = {
                                    error = null
                                    webView?.reload()
                                }) { Text("重试") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnsupportedEntry(tunnel: TunnelInfo, reason: String, onClose: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(TlColors.Bg)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = TlColors.Ink)
            }
            Text(
                text = tunnel.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = TlColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopCenter) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = TlColors.Card),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
                    Text(
                        text = "不能在浏览器里打开",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TlColors.Ink,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = reason,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = TlColors.Muted,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "本地入口：${tunnel.localHost}:${tunnel.localPort}",
                        fontSize = 12.sp,
                        color = TlColors.Muted,
                    )
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = onClose) { Text("返回应用页") }
                }
            }
        }
    }
}
