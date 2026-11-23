package cn.zly.threadline

import android.app.Application
import android.util.Log
import cn.zly.threadline.core.CoreRepository
import uniffi.tl_mobile.installKeystore

/**
 * 进程入口：唯一职责是把安卓的加解密桥装进核心。
 *
 * **顺序不能改**：凭据文件的读写都经 [installKeystore]，装晚了核心的 `init` 会直接报
 * 「先调 installKeystore 再 init」。所以这里比任何 Activity / Service 都早。
 *
 * 重复安装等于换主密钥（旧密文全废），核心会拒绝；进程内只会走到一次，异常仅记录。
 */
class TlApp : Application() {

    override fun onCreate() {
        super.onCreate()
        CoreRepository.bind(this)
        runCatching { installKeystore(KeystoreCipherImpl()) }
            .onFailure { Log.e(TAG, "安装 Keystore 桥失败：${it.message}", it) }
    }

    private companion object {
        const val TAG = "Threadline"
    }
}
