package cn.zly.threadline

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A0.3：验证「一条转发一个回环地址 + 一个 WebView」。
 *
 * 两个 WebView 分别加载 `127.0.0.2:8124` 与 `127.0.0.5:8125`，目标服务会给每个 host
 * 发一个以 host 命名的 cookie：若 cookie 按 host 隔离，两个页面显示的「收到的 cookie」
 * 应该互不相干；若被共享，第二个页面会带着第一个页面的值回来。
 *
 * 直接加载真实 TCP 地址，**不走 shouldInterceptRequest 代理**（那样拦不住 WebSocket）。
 */
class WebSpikeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        root.addView(TextView(this).apply {
            text = "上：127.0.0.2:8124　下：127.0.0.5:8125（看两边的 cookie 是否独立）"
            setPadding(24, 24, 24, 24)
        })

        val upper = webView()
        val lower = webView()
        root.addView(upper, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.45f))
        root.addView(lower, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.45f))

        setContentView(root)

        upper.loadUrl("http://127.0.0.2:8124/")
        lower.loadUrl("http://127.0.0.5:8125/")
        Log.i("Threadline", "webview loading 127.0.0.2:8124 / 127.0.0.5:8125")
    }

    private fun webView(): WebView = WebView(this).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        webViewClient = WebViewClient()
    }
}
