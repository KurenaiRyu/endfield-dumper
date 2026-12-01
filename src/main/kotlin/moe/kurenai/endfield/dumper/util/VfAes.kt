package moe.kurenai.endfield.dumper.util

import okio.ByteString
import okio.ByteString.Companion.toByteString

object VfAes {

    private val sBox = intArrayOf(
        0xE4, 0xB9, 0x45, 0x07, 0x92, 0x82, 0x2F, 0x43, 0xF5, 0xC9, 0x22, 0x25, 0xA9, 0x4F, 0x46, 0x6D,
        0x4A, 0x71, 0x8B, 0x6C, 0x8C, 0xEB, 0xB2, 0xAC, 0xCF, 0x0C, 0x9E, 0x01, 0x38, 0x32, 0xD3, 0x93,
        0x98, 0x63, 0xDA, 0x96, 0xE5, 0xC4, 0xC3, 0x6B, 0x7F, 0x26, 0x72, 0xD7, 0x97, 0xD5, 0x80, 0xBC,
        0x5D, 0xBB, 0x55, 0x67, 0x10, 0x73, 0xB3, 0x8D, 0xE2, 0x35, 0x29, 0x47, 0xA8, 0x60, 0x3F, 0xC5,
        0xEF, 0x68, 0xEC, 0xBE, 0xAB, 0xC6, 0xB8, 0x5C, 0xD8, 0x15, 0x09, 0x54, 0xF3, 0x7A, 0x40, 0xA2,
        0x30, 0x0A, 0xDC, 0x53, 0xFA, 0xDB, 0xF1, 0x78, 0xDE, 0xAD, 0xF0, 0xB5, 0xC1, 0x81, 0x9F, 0x3E,
        0x83, 0x90, 0x31, 0xF2, 0xFB, 0x21, 0x28, 0x85, 0x06, 0xCA, 0xCD, 0x1E, 0xD4, 0x3C, 0xA0, 0xC8,
        0x23, 0x16, 0x6E, 0x89, 0x1D, 0xE7, 0xEE, 0x5E, 0x42, 0xBD, 0xCB, 0x13, 0x50, 0xA6, 0x4E, 0x49,
        0x58, 0xDF, 0x2C, 0x84, 0x87, 0xB6, 0x91, 0x52, 0xDD, 0x19, 0xF9, 0x2B, 0x4D, 0x77, 0xBA, 0x04,
        0xA5, 0x41, 0xCE, 0x94, 0x3D, 0x5F, 0xFC, 0x9B, 0x79, 0x9A, 0x7E, 0x65, 0x5A, 0xB1, 0x66, 0x34,
        0x56, 0xA7, 0x1A, 0xBF, 0xEA, 0x7D, 0x27, 0x0B, 0x59, 0x2E, 0xAE, 0x14, 0x33, 0xC0, 0x51, 0x39,
        0xC7, 0x3A, 0x2A, 0x9D, 0xF4, 0x7C, 0xCC, 0xD1, 0xD6, 0x70, 0x37, 0x0E, 0x75, 0x02, 0x1B, 0xE3,
        0xE9, 0x48, 0x0D, 0x24, 0x2D, 0xF7, 0xD2, 0xB7, 0xAF, 0xA3, 0xA1, 0x64, 0x7B, 0xED, 0xF8, 0x05,
        0x95, 0x3B, 0x74, 0xFD, 0x62, 0xD0, 0x0F, 0xFF, 0x4B, 0xAA, 0x88, 0x5B, 0x03, 0xB4, 0xE8, 0x9C,
        0xB0, 0x17, 0x1C, 0x76, 0x57, 0xE0, 0xA4, 0x44, 0x20, 0xD9, 0x8E, 0x11, 0x86, 0x69, 0x36, 0xFE,
        0x4C, 0x6F, 0x61, 0x6A, 0x8F, 0xE1, 0x18, 0x8A, 0x12, 0x99, 0xE6, 0x1F, 0x00, 0x08, 0xF6, 0xC2,
    )

    private val key = intArrayOf(
        0x3A, 0xF1, 0x8C, 0x47, 0xB2, 0x09, 0x6D, 0xEE,
        0x51, 0x24, 0x90, 0x7C, 0x18, 0xD3, 0xA4, 0x62,
    )

    private val iv = intArrayOf(
        0xC7, 0x12, 0x5E, 0xA9, 0x04, 0xDB, 0x33, 0x88,
        0xF2, 0x0E, 0x77, 0x49, 0x65, 0xBA, 0x1C, 0x93,
    )

    private const val XOR_KEY = 0xF19AB7752CDD0196UL

    fun decryptBlock(buffer: ByteString): ByteString {
        val bytes = buffer.toByteArray()
        decryptBlock(bytes)
        return bytes.toByteString()
    }

    fun decryptBlock(buffer: ByteArray) {
        if (buffer.size <= 256) {
            decrypt(buffer).copyInto(buffer)
            return
        }

        val numBlocksFloor = buffer.size / 16
        var step = 256 / numBlocksFloor
        if (numBlocksFloor > 256) step = 1

        val decBuffer = ByteArray(256)
        val limit = minOf(numBlocksFloor, 256)
        for (i in 0 until limit) {
            buffer.copyInto(decBuffer, i * step, i * 16, i * 16 + step)
        }

        val decrypted = decrypt(decBuffer)
        for (i in 0 until limit) {
            decrypted.copyInto(buffer, i * 16, i * step, i * step + step)
        }
    }

    private fun decrypt(ciphertext: ByteArray): ByteArray {
        val output = ByteArray(ciphertext.size)
        var previous = iv.copyOf()
        var pos = 0
        while (pos < ciphertext.size) {
            val block = encryptBlock(previous)
            val size = minOf(16, ciphertext.size - pos)
            for (i in 0 until size) {
                output[pos + i] = (ciphertext[pos + i].toInt() xor block[i]).toByte()
            }

            val nextIv = IntArray(16)
            var count = 0
            for (i in 0 until 16) {
                val shift = (XOR_KEY shr (count and 0x38)).toInt() and 0xFF
                var temp = (block[i] xor (31 * i) xor shift) and 0xFF
                count += 8
                temp = ((temp ushr 5) or (8 * temp)) and 0xFF
                nextIv[i] = sBox[temp]
            }
            previous = nextIv
            pos += size
        }
        return output
    }

    private fun encryptBlock(plaintext: IntArray): IntArray {
        val keyMats = expandKey()
        val state = Array(4) { row ->
            IntArray(4) { col -> plaintext[row * 4 + col] }
        }

        addRoundKey(state, keyMats[0])
        for (round in 1 until 10) {
            subBytes(state)
            shiftRows(state)
            mixColumns(state)
            addRoundKey(state, keyMats[round])
        }
        subBytes(state)
        shiftRows(state)
        addRoundKey(state, keyMats[10])

        val output = IntArray(16)
        for (row in 0 until 4) {
            for (col in 0 until 4) {
                output[row * 4 + col] = state[row][col]
            }
        }
        return output
    }

    private fun expandKey(): Array<Array<IntArray>> {
        val keyCols = mutableListOf<IntArray>()
        for (i in key.indices step 4) {
            keyCols += intArrayOf(key[i], key[i + 1], key[i + 2], key[i + 3])
        }

        val rCon = intArrayOf(
            0x00, 0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40,
            0x80, 0x1B, 0x36, 0x6C, 0xD8, 0xAB, 0x4D, 0x9A,
            0x2F, 0x5E, 0xBC, 0x63, 0xC6, 0x97, 0x35, 0x6A,
            0xD4, 0xB3, 0x7D, 0xFA, 0xEF, 0xC5, 0x91, 0x39,
        )
        var rConIndex = 1
        while (keyCols.size < 44) {
            val word = keyCols.last().copyOf()
            if (keyCols.size % 4 == 0) {
                val first = word[0]
                word[0] = word[1]
                word[1] = word[2]
                word[2] = word[3]
                word[3] = first
                for (i in 0 until 4) word[i] = sBox[word[i]]
                word[0] = word[0] xor rCon[rConIndex++]
            }

            val prev = keyCols[keyCols.size - 4]
            for (i in 0 until 4) word[i] = word[i] xor prev[i]
            keyCols += word
        }

        return Array(11) { round ->
            Array(4) { col ->
                IntArray(4) { row -> keyCols[round * 4 + col][row] }
            }
        }
    }

    private fun subBytes(state: Array<IntArray>) {
        for (row in 0 until 4) {
            for (col in 0 until 4) {
                state[row][col] = sBox[state[row][col]]
            }
        }
    }

    private fun shiftRows(state: Array<IntArray>) {
        var tmp = state[0][1]
        state[0][1] = state[1][1]
        state[1][1] = state[2][1]
        state[2][1] = state[3][1]
        state[3][1] = tmp

        tmp = state[0][2]
        state[0][2] = state[2][2]
        state[2][2] = tmp
        tmp = state[1][2]
        state[1][2] = state[3][2]
        state[3][2] = tmp

        tmp = state[0][3]
        state[0][3] = state[3][3]
        state[3][3] = state[2][3]
        state[2][3] = state[1][3]
        state[1][3] = tmp
    }

    private fun addRoundKey(state: Array<IntArray>, roundKey: Array<IntArray>) {
        for (row in 0 until 4) {
            for (col in 0 until 4) {
                state[row][col] = state[row][col] xor roundKey[row][col]
            }
        }
    }

    private fun mixColumns(state: Array<IntArray>) {
        for (row in 0 until 4) {
            mixSingleColumn(state[row])
        }
    }

    private fun mixSingleColumn(column: IntArray) {
        val t = column[0] xor column[1] xor column[2] xor column[3]
        val u = column[0]
        column[0] = column[0] xor (t xor xTime(column[0] xor column[1]))
        column[1] = column[1] xor (t xor xTime(column[1] xor column[2]))
        column[2] = column[2] xor (t xor xTime(column[2] xor column[3]))
        column[3] = column[3] xor (t xor xTime(column[3] xor u))
    }

    private fun xTime(value: Int): Int {
        val v = value and 0xFF
        return if (v and 0x80 != 0) ((v shl 1) xor 0x1B) and 0xFF else (v shl 1) and 0xFF
    }
}
