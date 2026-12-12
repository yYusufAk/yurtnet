package io.github.yyusufak.yurtnet.data

/** Authenticated encryption of small blobs. [decrypt] throws if the blob is corrupt or the key is gone. */
interface Crypto {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(blob: ByteArray): ByteArray
}
