package moe.kurenai.endfield.dumper.util

/**
 * Endfield VFS hash facade. The underlying XXH3 implementation lives in [XxHash3].
 */
object EndfieldVfsHash {
    fun vfsBlockHash(name: String, secret: ByteArray = EndfieldKeys.unityHashSecret): String {
        return XxHash3.vfsBlockHash(name, secret)
    }

    fun hash64(
        data: ByteArray,
        secret: ByteArray = EndfieldKeys.unityHashSecret,
        seed: Long = 0L,
    ): Long {
        return XxHash3.hash64(data, secret, seed.toULong()).toLong()
    }
}
