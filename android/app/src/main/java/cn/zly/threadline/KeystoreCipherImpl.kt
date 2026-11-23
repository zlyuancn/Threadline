package cn.zly.threadline

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import uniffi.tl_mobile.KeystoreCipher
import uniffi.tl_mobile.MobileException

/**
 * 凭据加密：主密钥在 Android Keystore（不可导出），这里只做 AES-256-GCM 加解密。
 *
 * 为什么走 Keystore 而不是自己存一把对称密钥：密钥材料**永远不出 Keystore**，
 * 拿到 `credentials.dat` 的密文也解不开；卸载 App 时密钥随之失效，密文自然作废（合理）。
 *
 * 密文布局：`nonce(12) || 密文+tag`——核心不解析这段字节，只当不透明块存盘。
 *
 * 失败态：Keystore 里的密钥被系统作废（改锁屏、恢复出厂等）时 [open] 会抛
 * `MobileException.Failed`，核心把凭据标成「不可读」而不是崩掉。
 *
 * 线程：Rust 侧可能从任意工作线程回调，所以每次调用各建一个 [Cipher] 实例（Cipher 非线程安全）；
 * 主密钥用 `by lazy` 缓存，只需加载一次。
 */
class KeystoreCipherImpl : KeystoreCipher {

    companion object {
        /** 别名只在本 App 的 keystore 命名空间里，不需要带包名。 */
        private const val KEY_ALIAS = "threadline.credentials"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val NONCE_LEN = 12
        private const val TAG_BITS = 128
    }

    private val key: SecretKey by lazy { loadOrCreateKey() }

    override fun `seal`(`plaintext`: ByteArray): ByteArray {
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val body = cipher.doFinal(plaintext)
            cipher.iv + body
        } catch (e: Exception) {
            throw MobileException.Failed(reason = "凭据加密失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    override fun `open`(`sealed`: ByteArray): ByteArray {
        if (sealed.size <= NONCE_LEN) {
            throw MobileException.Failed(reason = "凭据密文太短，文件可能已损坏")
        }
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_LEN),
            )
            cipher.doFinal(sealed, NONCE_LEN, sealed.size - NONCE_LEN)
        } catch (e: Exception) {
            throw MobileException.Failed(
                reason = "凭据解密失败（主密钥可能已被系统作废，需重新导入配置）：${e.message ?: e.javaClass.simpleName}",
            )
        }
    }

    private fun loadOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}
