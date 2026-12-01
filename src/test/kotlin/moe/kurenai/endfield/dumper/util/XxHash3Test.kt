package moe.kurenai.endfield.dumper.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class XxHash3Test {

    @Test
    fun testVfsBlockHashes() {
        assertEquals("07A1BB91", XxHash3.vfsBlockHash("InitAudio"))
        assertEquals("0CE8FA57", XxHash3.vfsBlockHash("InitBundle"))
        assertEquals("19E3AE45", XxHash3.vfsBlockHash("Lua"))
        assertEquals("24ED34CF", XxHash3.vfsBlockHash("Audio"))
        assertEquals("7064D8E2", XxHash3.vfsBlockHash("Bundle"))
        assertEquals("A31457D0", XxHash3.vfsBlockHash("AudioEnglish"))
        assertEquals("DAFE52C9", XxHash3.vfsBlockHash("IFixPatchOut"))
        assertEquals("F6DCF266", XxHash3.vfsBlockHash("JsonLipKorean"))
    }

    @Test
    fun testSecretTooShort() {
        assertThrows(IllegalArgumentException::class.java) {
            XxHash3.hash64("test".toByteArray(Charsets.US_ASCII), ByteArray(100))
        }
    }

    @Test
    fun testMediumAndLongData() {
        val secret = EndfieldKeys.unityHashSecret
        val medium = "The quick brown fox jumps over the lazy dog".toByteArray(Charsets.US_ASCII)
        val long = ByteArray(1024)

        assertEquals(XxHash3.hash64(medium, secret), XxHash3.hash64(medium.copyOf(), secret))
        assertEquals(XxHash3.hash64(long, secret), XxHash3.hash64(long.copyOf(), secret))
        assertEquals(false, XxHash3.hash64(medium, secret) == 0UL)
        assertEquals(false, XxHash3.hash64(long, secret) == 0UL)
    }
}
