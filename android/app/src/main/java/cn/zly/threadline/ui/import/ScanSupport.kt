package cn.zly.threadline.ui.import

/** 手机配置包上限：与核心 `share_lan::MAX_BUNDLE_BYTES` 同值，界面上先挡掉误选的大文件。 */
internal const val MAX_BUNDLE_BYTES = 4 * 1024 * 1024

/** 口令位数：电脑端固定生成 32 个 base32 字符，与是否含凭据无关。 */
internal const val PASSPHRASE_LEN = 32

/**
 * 口令归一化：**与核心同口径**（只留字母数字、转大写）。
 *
 * 二维码 / 微信 / 密码管理器搬过来的形态不可控，先在这里对齐再交给核心；
 * 真正的判定仍在核心（规范化 + GCM 认证），这里只影响「已输入几位」的显示与自动触发。
 */
internal fun normalizePassphrase(raw: String): String = raw.filter { it.isLetterOrDigit() }.uppercase()

/** 扫到的二维码只有两种有用形态；其余一律当作扫错了。 */
internal sealed interface ScanOutcome {
    /** 电脑上的分享地址：`http://192.168.x.x:port/s/<token>`。 */
    data class ShareAddress(val url: String) : ScanOutcome

    /** 电脑上后来出现的口令码。 */
    data class Passphrase(val passphrase: String) : ScanOutcome

    data class Unknown(val text: String) : ScanOutcome
}

/**
 * 把一条二维码原文归类。**只做形状识别**，一点判定都不多做：
 *
 * - 是不是局域网地址、超时多久、最多收多大、开头有没有 `TLMB` —— 全由核心
 *   `share_lan::fetch_bytes` 判（与桌面端同一份）；
 * - 口令对不对 —— 由核心解密判（GCM 认证只有「成立 / 不成立」一个结论）。
 *
 * 这里只回答「它看起来是地址还是口令」，因为界面要据此决定把值塞进哪个框。
 */
internal fun classifyScan(raw: String): ScanOutcome {
    val text = raw.trim()
    if (text.startsWith("http://", ignoreCase = true)) return ScanOutcome.ShareAddress(text)
    val passphrase = normalizePassphrase(text)
    if (passphrase.length == PASSPHRASE_LEN) return ScanOutcome.Passphrase(passphrase)
    return ScanOutcome.Unknown(text)
}
