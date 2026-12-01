package moe.kurenai.endfield.dumper.util

/**
 * XXTEA decryption translated from fluffy-dumper's `xxtea` crate.
 */
object XxTea {
    private const val DELTA = 0x9E3779B9U

    @OptIn(ExperimentalUnsignedTypes::class)
    fun decrypt(data: ByteArray, key: ByteArray = EndfieldKeys.xxteaKey): ByteArray {
        require(key.size == 16) { "key must be exactly 16 bytes, got ${key.size}" }
        if (data.isEmpty()) return ByteArray(0)

        val v = bytesToU32Le(data)
        val k = UIntArray(4) { readU32Le(key, it * 4) }
        val n = v.size
        if (n < 2) return data.copyOf()

        val rounds = 6 + 52 / n
        var sum = rounds.toUInt() * DELTA
        var y = v[0]

        while (sum != 0U) {
            val e = (sum shr 2) and 3U

            for (p in n - 1 downTo 1) {
                val z = v[p - 1]
                v[p] -= mx(sum, y, z, p, e, k)
                y = v[p]
            }

            val z = v[n - 1]
            v[0] -= mx(sum, y, z, 0, e, k)
            y = v[0]
            sum -= DELTA
        }

        val result = u32ToBytesLe(v)
        val originalLength = v[n - 1].toLong()
        val maxLength = n.toLong() * 4
        val minLength = (maxLength - 7).coerceAtLeast(0)
        return if (originalLength in minLength..maxLength) {
            result.copyOf(originalLength.toInt())
        } else {
            result
        }
    }

    private fun mx(sum: UInt, y: UInt, z: UInt, p: Int, e: UInt, k: UIntArray): UInt {
        val a = (z shr 5) xor (y shl 2)
        val b = (y shr 3) xor (z shl 4)
        val c = (sum xor y) + (k[(p and 3) xor e.toInt()] xor z)
        return (a + b) xor c
    }

    private fun bytesToU32Le(data: ByteArray): UIntArray {
        val paddedLength = (data.size + 3) / 4 * 4
        val result = UIntArray(paddedLength / 4)
        for (i in result.indices) {
            val offset = i * 4
            var value = 0U
            for (j in 0 until 4) {
                val byte = if (offset + j < data.size) {
                    data[offset + j].toUByte().toUInt()
                } else {
                    0U
                }
                value = value or (byte shl (j * 8))
            }
            result[i] = value
        }
        return result
    }

    private fun u32ToBytesLe(data: UIntArray): ByteArray {
        val result = ByteArray(data.size * 4)
        for (i in data.indices) {
            val value = data[i]
            val offset = i * 4
            result[offset] = (value and 0xFFU).toByte()
            result[offset + 1] = ((value shr 8) and 0xFFU).toByte()
            result[offset + 2] = ((value shr 16) and 0xFFU).toByte()
            result[offset + 3] = ((value shr 24) and 0xFFU).toByte()
        }
        return result
    }

    private fun readU32Le(data: ByteArray, offset: Int): UInt {
        return data[offset].toUByte().toUInt() or
            (data[offset + 1].toUByte().toUInt() shl 8) or
            (data[offset + 2].toUByte().toUInt() shl 16) or
            (data[offset + 3].toUByte().toUInt() shl 24)
    }
}
