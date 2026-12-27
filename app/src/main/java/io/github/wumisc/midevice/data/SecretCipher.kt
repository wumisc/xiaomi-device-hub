package io.github.wumisc.midevice.data

/** 敏感字段（设备 Token）静态加密接口，JVM 单测可注入假实现。 */
interface SecretCipher {
    /** 返回可逆密文（不带版本前缀）。 */
    fun encrypt(plaintext: String): String

    /** 解密失败或数据损坏时返回 null，不抛异常。 */
    fun decrypt(ciphertext: String): String?
}