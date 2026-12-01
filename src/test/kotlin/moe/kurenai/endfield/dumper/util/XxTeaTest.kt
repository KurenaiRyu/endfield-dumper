package moe.kurenai.endfield.dumper.util

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class XxTeaTest {
    private val key = "d41d8cd98f00b204".toByteArray(Charsets.US_ASCII)

    @Test
    fun testDecryptVectors() {
        assertEquals(
            "3428743ea63048cb",
            XxTea.decrypt("12345678".toByteArray(Charsets.US_ASCII), key).toHex(),
        )
        assertEquals(
            "0cb698746a622350c257adae3f3429b3a5807509",
            XxTea.decrypt("hello xxtea world".toByteArray(Charsets.US_ASCII), key).toHex(),
        )
        assertEquals(
            "8156c0aaefcf1c785fa79c0dccbdc34cb0a18f41",
            XxTea.decrypt(ByteArray(17) { 0x11 }, key).toHex(),
        )
    }

    @Test
    fun testEmptyAndShortData() {
        assertEquals(0, XxTea.decrypt(ByteArray(0), key).size)

        val short = byteArrayOf(1, 2, 3)
        assertArrayEquals(short, XxTea.decrypt(short, key))
    }

    @Test
    fun testInvalidKeyLength() {
        assertThrows(IllegalArgumentException::class.java) {
            XxTea.decrypt("test".toByteArray(Charsets.US_ASCII), "short".toByteArray(Charsets.US_ASCII))
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
