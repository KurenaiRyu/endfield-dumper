package moe.kurenai.endfield.dumper.util

import okio.ByteString
import okio.ByteString.Companion.toByteString

object Lz4Inv {

    fun decompress(compressed: ByteString, uncompressedSize: Int): ByteString {
        return decompress(compressed.toByteArray(), uncompressedSize).toByteString()
    }

    fun decompress(compressed: ByteArray, uncompressedSize: Int): ByteArray {
        val output = ByteArray(uncompressedSize)
        var cmpPos = 0
        var decPos = 0

        do {
            val raw = compressed[cmpPos++].toInt() and 0xFF
            val lit = raw and 0b0011_0011
            val enc = (raw and 0b1100_1100) ushr 2
            var litCount = (lit and 0b11) or (lit ushr 2)
            var encCount = (enc and 0b11) or (enc ushr 2)

            if (litCount == 0xF) {
                var value: Int
                do {
                    value = compressed[cmpPos++].toInt() and 0xFF
                    litCount += value
                } while (value == 0xFF)
            }
            if (cmpPos + litCount > compressed.size || decPos + litCount > output.size) {
                error("Invalid LZ4Inv literal: cmpPos=$cmpPos litCount=$litCount decPos=$decPos")
            }
            compressed.copyInto(output, decPos, cmpPos, cmpPos + litCount)
            cmpPos += litCount
            decPos += litCount

            if (cmpPos >= compressed.size) break

            val back = ((compressed[cmpPos++].toInt() and 0xFF) shl 8) or
                (compressed[cmpPos++].toInt() and 0xFF)
            if (encCount == 0xF) {
                var value: Int
                do {
                    value = compressed[cmpPos++].toInt() and 0xFF
                    encCount += value
                } while (value == 0xFF)
            }
            encCount += 4
            var encPos = decPos - back
            if (encPos < 0) error("Invalid LZ4Inv back offset: $back at $decPos")

            if (encCount <= back) {
                if (decPos + encCount > output.size) error("LZ4Inv output overflow")
                output.copyInto(output, decPos, encPos, encPos + encCount)
                decPos += encCount
            } else {
                repeat(encCount) {
                    if (decPos >= output.size) error("LZ4Inv output overflow")
                    output[decPos++] = output[encPos++]
                }
            }
        } while (cmpPos < compressed.size && decPos < output.size)

        if (decPos != uncompressedSize) {
            error("LZ4Inv decompressed $decPos bytes, expected $uncompressedSize")
        }
        return output
    }

}
