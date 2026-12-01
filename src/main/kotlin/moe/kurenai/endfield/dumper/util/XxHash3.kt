package moe.kurenai.endfield.dumper.util

import java.util.Locale

/**
 * XXHash3 64-bit implementation translated from fluffy-dumper's `xxhash3` crate.
 */
object XxHash3 {
    const val MIN_SECRET_SIZE = 136

    private const val MASK32 = 0xFFFF_FFFFuL

    @OptIn(ExperimentalUnsignedTypes::class)
    private val initAcc = ulongArrayOf(
        0xc2b2ae3dUL,
        0x9e3779b185ebca87UL,
        0xc2b2ae3d27d4eb4fUL,
        0x165667b19e3779f9UL,
        0x85ebca77c2b2ae63UL,
        0x85ebca77UL,
        0x27d4eb2f165667c5UL,
        0x9e3779b1UL,
    )

    fun hash64(data: ByteArray, secret: ByteArray, seed: ULong = 0UL): ULong {
        require(secret.size >= MIN_SECRET_SIZE) {
            "secret key must be at least $MIN_SECRET_SIZE bytes, got ${secret.size}"
        }

        val length = data.size
        return when {
            length < 16 -> hash64Len0To16(data, secret, seed)
            length < 128 -> hash64Len17To128(data, secret, seed)
            length < 240 -> hash64Len129To240(data, secret, seed)
            else -> hash64Long(data, secret)
        }
    }

    fun hash32Fold(data: ByteArray, secret: ByteArray, seed: ULong = 0UL): UInt {
        val h64 = hash64(data, secret, seed)
        return ((h64 and MASK32) xor (h64 shr 32)).toUInt()
    }

    fun vfsBlockHash(name: String, secret: ByteArray = EndfieldKeys.unityHashSecret): String {
        val h32 = hash32Fold(name.toByteArray(Charsets.US_ASCII), secret, 0UL)
        val swapped = Integer.reverseBytes(h32.toInt()).toUInt()
        return "%08X".format(Locale.ROOT, swapped.toLong())
    }

    private fun readU32Le(data: ByteArray, offset: Int): UInt {
        return data[offset].toUByte().toUInt() or
            (data[offset + 1].toUByte().toUInt() shl 8) or
            (data[offset + 2].toUByte().toUInt() shl 16) or
            (data[offset + 3].toUByte().toUInt() shl 24)
    }

    private fun readU64Le(data: ByteArray, offset: Int): ULong {
        var value = 0UL
        for (i in 0 until 8) {
            value = value or (data[offset + i].toUByte().toULong() shl (i * 8))
        }
        return value
    }

    private fun swap32(value: UInt): UInt = Integer.reverseBytes(value.toInt()).toUInt()

    private fun swap64(value: ULong): ULong = java.lang.Long.reverseBytes(value.toLong()).toULong()

    private fun rotateRight(value: ULong, count: Int): ULong {
        return (value shr count) or (value shl (64 - count))
    }

    private fun mult128Fold64(a: ULong, b: ULong): ULong {
        val a0 = a and MASK32
        val a1 = a shr 32
        val b0 = b and MASK32
        val b1 = b shr 32

        val w0 = a0 * b0
        val t = a1 * b0 + (w0 shr 32)
        val w1 = a0 * b1 + (t and MASK32)
        val high = a1 * b1 + (t shr 32) + (w1 shr 32)
        val low = (w1 shl 32) or (w0 and MASK32)
        return low xor high
    }

    private fun xxh3Avalanche(input: ULong): ULong {
        var value = input xor (input shr 37)
        value *= 0x165667919E3779F9UL
        value = value xor (value shr 32)
        return value
    }

    private fun xxh64Avalanche(input: ULong): ULong {
        var value = input xor (input shr 33)
        value *= 0xC2B2AE3D27D4EB4FUL
        value = value xor (value shr 29)
        value *= 0x165667B19E3779F9UL
        return value xor (value shr 32)
    }

    private fun xxh3Rrmxmx(input: ULong, length: Int): ULong {
        var value = input xor rotateRight(input, 15) xor rotateRight(input, 40)
        value *= 0x9FB21C651E98DF25UL
        value = ((value shr 35) + length.toULong()) xor value
        value *= 0x9FB21C651E98DF25UL
        return value xor (value shr 28)
    }

    private fun hash64Len0To16(data: ByteArray, secret: ByteArray, seed: ULong): ULong {
        val length = data.size
        if (length > 8) {
            val inputLo = readU64Le(data, 0)
            val inputHi = readU64Le(data, length - 8)

            val s18 = readU64Le(secret, 0x18)
            val s20 = readU64Le(secret, 0x20)
            val s28 = readU64Le(secret, 0x28)
            val s30 = readU64Le(secret, 0x30)

            val uVar1 = ((s20 xor s18) + seed) xor inputLo
            val uVar4 = ((s30 xor s28) - seed) xor inputHi

            val fold = mult128Fold64(uVar1, uVar4)
            val acc = fold + swap64(uVar1) + uVar4 + length.toULong()
            return xxh3Avalanche(acc)
        }
        if (length >= 4) {
            val inputLo = readU32Le(data, 0).toULong()
            val inputHi = readU32Le(data, length - 4).toULong()
            val combined = (inputLo shl 32) or inputHi

            val seedLo = (seed and MASK32).toUInt()
            val seedSwapped = swap32(seedLo)
            val seedAdj = seed xor (seedSwapped.toULong() shl 32)

            val bitflip = (readU64Le(secret, 0x08) xor readU64Le(secret, 0x10)) - seedAdj
            return xxh3Rrmxmx(combined xor bitflip, length)
        }
        if (length >= 1) {
            val c1 = data[0].toUByte().toUInt()
            val c2 = data[length shr 1].toUByte().toUInt()
            val c3 = data[length - 1].toUByte().toUInt()
            val combined = ((((c1 or (c2 shl 8)) shl 8) or length.toUInt()) shl 8) or c3
            val bitflip = (readU32Le(secret, 0) xor readU32Le(secret, 4)).toULong() + seed
            return xxh64Avalanche(combined.toULong() xor bitflip)
        }
        val bitflip = (readU64Le(secret, 0x38) xor readU64Le(secret, 0x40)) xor seed
        return xxh64Avalanche(bitflip)
    }

    private fun mix16B(
        data: ByteArray,
        dataOffset: Int,
        secret: ByteArray,
        secretOffset: Int,
        seed: ULong,
    ): ULong {
        val inputLo = readU64Le(data, dataOffset)
        val inputHi = readU64Le(data, dataOffset + 8)
        return mult128Fold64(
            inputLo xor (readU64Le(secret, secretOffset) + seed),
            inputHi xor (readU64Le(secret, secretOffset + 8) - seed),
        )
    }

    private fun hash64Len17To128(data: ByteArray, secret: ByteArray, seed: ULong): ULong {
        val length = data.size
        var acc = length.toULong() * 0x9E3779B185EBCA87UL

        if (length > 32) {
            if (length > 64) {
                if (length > 96) {
                    acc += mix16B(data, 48, secret, 0x60, seed)
                    acc += mix16B(data, length - 64, secret, 0x70, seed)
                }
                acc += mix16B(data, 32, secret, 0x40, seed)
                acc += mix16B(data, length - 48, secret, 0x50, seed)
            }
            acc += mix16B(data, 16, secret, 0x20, seed)
            acc += mix16B(data, length - 32, secret, 0x30, seed)
        }

        acc += mix16B(data, 0, secret, 0x00, seed)
        acc += mix16B(data, length - 16, secret, 0x10, seed)
        return xxh3Avalanche(acc)
    }

    private fun hash64Len129To240(data: ByteArray, secret: ByteArray, seed: ULong): ULong {
        val length = data.size
        var acc = length.toULong() * 0x9E3779B185EBCA87UL

        for (i in 0 until 8) {
            acc += mix16B(data, i * 16, secret, i * 16, seed)
        }
        acc = xxh3Avalanche(acc)

        val numBlocks = (length + 15) / 16
        for (i in 8 until numBlocks) {
            val dataOffset = 128 + (i - 8) * 16
            val secretOffset = 3 + (i - 8) * 16
            if (dataOffset + 16 <= length) {
                acc += mix16B(data, dataOffset, secret, secretOffset, seed)
            }
        }

        acc += mix16B(data, length - 16, secret, 0x77, seed)
        return xxh3Avalanche(acc)
    }

    @OptIn(ExperimentalUnsignedTypes::class)
    private fun accumulateStripe(
        acc: ULongArray,
        data: ByteArray,
        dataOffset: Int,
        secret: ByteArray,
        secretOffset: Int,
    ) {
        for (i in 0 until 8) {
            val inputVal = readU64Le(data, dataOffset + i * 8)
            val keyed = inputVal xor readU64Le(secret, secretOffset + i * 8)

            acc[i xor 1] += inputVal
            acc[i] += (keyed shr 32) * (keyed and MASK32)
        }
    }

    @OptIn(ExperimentalUnsignedTypes::class)
    private fun scrambleAcc(acc: ULongArray, secret: ByteArray, secretOffset: Int) {
        for (i in acc.indices) {
            val secretVal = readU64Le(secret, secretOffset + i * 8)
            acc[i] = (acc[i] xor (acc[i] shr 47) xor secretVal) * 0x9E3779B1UL
        }
    }

    @OptIn(ExperimentalUnsignedTypes::class)
    private fun mixAcc(acc: ULongArray, secret: ByteArray, secretOffset: Int): ULong {
        var result = 0UL
        for (i in 0 until 8 step 2) {
            val a = acc[i] xor readU64Le(secret, secretOffset + i * 8)
            val b = acc[i + 1] xor readU64Le(secret, secretOffset + (i + 1) * 8)
            result += mult128Fold64(a, b)
        }
        return result
    }

    @OptIn(ExperimentalUnsignedTypes::class)
    private fun mergeAccs(acc: ULongArray, secret: ByteArray, secretOffset: Int, start: ULong): ULong {
        var result = start + mixAcc(acc, secret, secretOffset)
        result = (result xor (result shr 37)) * 0x165667919E3779F9UL
        return result xor (result shr 32)
    }

    @OptIn(ExperimentalUnsignedTypes::class)
    private fun hash64Long(data: ByteArray, secret: ByteArray): ULong {
        val length = data.size
        val acc = initAcc.copyOf()
        val nbBlocks = (length - 1) / 1024

        for (block in 0 until nbBlocks) {
            val blockOffset = block * 1024
            for (stripe in 0 until 16) {
                accumulateStripe(acc, data, blockOffset + stripe * 64, secret, stripe * 8)
            }
            scrambleAcc(acc, secret, 0x80)
        }

        val remaining = length - nbBlocks * 1024
        val nbStripes = (remaining - 1) / 64
        val lastBlockOffset = nbBlocks * 1024
        for (stripe in 0 until nbStripes) {
            accumulateStripe(acc, data, lastBlockOffset + stripe * 64, secret, stripe * 8)
        }

        accumulateStripe(acc, data, length - 64, secret, 121)
        val start = length.toULong() * 0x9E3779B185EBCA87UL
        return mergeAccs(acc, secret, 11, start)
    }
}
