package cn.zly.threadline

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import kotlin.concurrent.thread

/**
 * 真机自动化调试通道：`LocalServerSocket` + 行式 JSON 协议。
 *
 * 用法（电脑侧）：
 * ```
 * adb forward tcp:9099 localabstract:tl-control
 * # 然后往 127.0.0.1:9099 写一行 JSON，读回一行 JSON
 * ```
 * 之所以不用广播：广播拿不到返回值，而且 Android 8+ 对隐式广播有限制。
 *
 * 命令：
 * - `{"cmd":"ping"}`
 * - `{"cmd":"dump"}` → 当前窗口节点树（text/desc/bounds/editable/clickable/focused）
 * - `{"cmd":"click","text":"启动转发"}` → 按 text 或 contentDescription 包含匹配
 * - `{"cmd":"tap","x":100,"y":200}`
 * - `{"cmd":"setText","index":0,"value":"..."}` → 第 index 个可编辑节点
 * - `{"cmd":"global","action":"back|home|recents|notifications"}`
 */
object ControlServer {
    private const val TAG = "ThreadlineCtl"
    private const val SOCKET_NAME = "tl-control"
    private const val MAX_NODES = 300

    @Volatile
    private var started = false

    @Synchronized
    fun start(@Suppress("UNUSED_PARAMETER") context: android.content.Context) {
        if (started) return
        started = true
        thread(name = "tl-control") {
            try {
                LocalServerSocket(SOCKET_NAME).use { server ->
                    Log.i(TAG, "control listening on $SOCKET_NAME")
                    while (true) {
                        val client = server.accept()
                        thread(name = "tl-client") { serve(client) }
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "control server died: ${t.message}")
                started = false
            }
        }
    }

    private fun serve(client: LocalSocket) {
        client.use { socket ->
            val reader = BufferedReader(InputStreamReader(socket.inputStream))
            val writer = BufferedWriter(OutputStreamWriter(socket.outputStream))
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isBlank()) continue
                val response = try {
                    execute(line)
                } catch (t: Throwable) {
                    fail("bad request: ${t.message}")
                }
                writer.write(response)
                writer.write("\n")
                writer.flush()
            }
        }
    }

    private fun execute(raw: String): String {
        val req = JSONObject(raw)
        val service = TlAccessibilityService.instance ?: return fail("accessibility not connected")
        return when (req.getString("cmd")) {
            "ping" -> ok(JSONObject().put("service", "connected"))
            "windows" -> windows(service)
            "dump" -> dump(service)
            "click" -> clickText(service, req.getString("text"))
            "tap" -> tap(service, req.getInt("x"), req.getInt("y"))
            "swipe" -> swipe(
                service,
                req.getInt("x1"), req.getInt("y1"),
                req.getInt("x2"), req.getInt("y2"),
                req.optInt("ms", 300),
            )
            "setText" -> setText(service, req.getInt("index"), req.getString("value"))
            "global" -> global(service, req.getString("action"))
            else -> fail("unknown cmd")
        }
    }

    /**
     * `rootInActiveWindow` 在部分系统页（实测：开发者选项）会返回 null。
     * 兜底顺序：active 窗口 → focused 窗口 → 层级最高的应用窗口 → 任何有 root 的窗口。
     *
     * 不能直接取 `windows.firstNotNullOfOrNull { it.root }`——`windows` 里桌面窗口常排在前面，
     * 会读到 `com.miui.home` 而误判「页面不可访问」（实测踩过）。
     */
    private fun activeRoot(service: AccessibilityService): AccessibilityNodeInfo? {
        service.rootInActiveWindow?.let { return it }
        val withRoot = service.windows.mapNotNull { window ->
            window.root?.let { window to it }
        }
        withRoot.firstOrNull { it.first.isActive }?.second?.let { return it }
        withRoot.firstOrNull { it.first.isFocused }?.second?.let { return it }
        return withRoot
            .filter { it.first.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .maxByOrNull { it.first.layer }
            ?.second
            ?: withRoot.firstOrNull()?.second
    }

    /** 诊断用：把当前所有交互窗口列出来（谁 active、谁有 root）。 */
    private fun windows(service: AccessibilityService): String {
        val list = JSONArray()
        service.windows.forEach { window ->
            list.put(
                JSONObject()
                    .put("type", window.type)
                    .put("layer", window.layer)
                    .put("active", window.isActive)
                    .put("focused", window.isFocused)
                    .put("hasRoot", window.root != null)
                    .put("pkg", window.root?.packageName?.toString().orEmpty())
            )
        }
        return ok(JSONObject().put("windows", list))
    }

    private fun dump(service: AccessibilityService): String {
        val root = activeRoot(service) ?: return fail("no active window")
        val nodes = JSONArray()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val node = queue.removeFirst()
            visited++
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val text = node.text?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            if (text.isNotEmpty() || desc.isNotEmpty() || node.isEditable) {
                nodes.put(
                    JSONObject()
                        .put("i", visited - 1)
                        .put("text", text)
                        .put("desc", desc)
                        .put("cls", node.className?.toString().orEmpty().substringAfterLast('.'))
                        .put("bounds", JSONArray(listOf(rect.left, rect.top, rect.right, rect.bottom)))
                        .put("editable", node.isEditable)
                        .put("clickable", node.isClickable)
                        .put("focused", node.isFocused)
                )
            }
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { queue.add(it) }
            }
        }
        return ok(
            JSONObject()
                .put("package", root.packageName?.toString().orEmpty())
                .put("nodes", nodes)
        )
    }

    private fun clickText(service: AccessibilityService, target: String): String {
        val root = activeRoot(service) ?: return fail("no active window")
        val found = findByText(root, target) ?: return fail("not found: $target")
        var node: AccessibilityNodeInfo? = found
        while (node != null) {
            if (node.isClickable) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return ok(JSONObject().put("via", "action").put("bounds", bounds(rect)))
                }
                break
            }
            node = node.parent
        }
        val rect = Rect()
        found.getBoundsInScreen(rect)
        return tap(service, rect.centerX(), rect.centerY())
    }

    private fun findByText(node: AccessibilityNodeInfo, target: String): AccessibilityNodeInfo? {
        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        if (text.contains(target) || desc.contains(target)) return node
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            findByText(child, target)?.let { return it }
        }
        return null
    }

    private fun tap(service: AccessibilityService, x: Int, y: Int): String {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = service.dispatchGesture(gesture, null, null)
        return if (dispatched) ok(JSONObject().put("tap", JSONArray(listOf(x, y)))) else fail("gesture rejected")
    }

    private fun swipe(
        service: AccessibilityService,
        x1: Int, y1: Int, x2: Int, y2: Int,
        ms: Int,
    ): String {
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, ms.coerceIn(50, 2000).toLong())
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = service.dispatchGesture(gesture, null, null)
        return if (dispatched) {
            ok(JSONObject().put("swipe", JSONArray(listOf(x1, y1, x2, y2))))
        } else {
            fail("gesture rejected")
        }
    }

    private fun setText(service: AccessibilityService, index: Int, value: String): String {
        val root = activeRoot(service) ?: return fail("no active window")
        val editables = ArrayList<AccessibilityNodeInfo>()
        collectEditable(root, editables)
        val node = editables.getOrNull(index) ?: return fail("no editable at $index (found ${editables.size})")
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        val okSet = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (okSet) ok(JSONObject().put("index", index)) else fail("setText rejected")
    }

    private fun collectEditable(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        if (node.isEditable) out.add(node)
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { collectEditable(it, out) }
        }
    }

    private fun global(service: AccessibilityService, action: String): String {
        val code = when (action) {
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK
            "home" -> AccessibilityService.GLOBAL_ACTION_HOME
            "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            else -> return fail("unknown action: $action")
        }
        return if (service.performGlobalAction(code)) ok(JSONObject()) else fail("global rejected")
    }

    private fun bounds(rect: Rect): JSONArray =
        JSONArray(listOf(rect.left, rect.top, rect.right, rect.bottom))

    private fun ok(payload: JSONObject = JSONObject()): String =
        payload.put("ok", true).toString()

    private fun fail(reason: String): String =
        JSONObject().put("ok", false).put("error", reason).toString()
}
