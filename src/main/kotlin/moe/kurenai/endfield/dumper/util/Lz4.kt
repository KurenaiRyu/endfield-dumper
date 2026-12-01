package moe.kurenai.endfield.dumper.util

import okio.ByteString
import okio.ByteString.Companion.toByteString

object Lz4 {

    fun decompress(compressed: ByteString, uncompressedSize: Int): ByteString {
        return decompress(compressed.toByteArray(), uncompressedSize).toByteString()
    }

    fun decompress(compressed: ByteArray, uncompressedSize: Int): ByteArray {
        val output = ByteArray(uncompressedSize)
        var cmpPos = 0
        var decPos = 0

        do {
            val token = compressed[cmpPos++].toInt() and 0xFF
            var encCount = token and 0x0F
            var litCount = (token ushr 4) and 0x0F

            if (litCount == 0xF) {
                var value: Int
                do {
                    value = compressed[cmpPos++].toInt() and 0xFF
                    litCount += value
                } while (value == 0xFF)
            }

            compressed.copyInto(output, decPos, cmpPos, cmpPos + litCount)
            cmpPos += litCount
            decPos += litCount
            if (cmpPos >= compressed.size) break

            val back = (compressed[cmpPos++].toInt() and 0xFF) or
                ((compressed[cmpPos++].toInt() and 0xFF) shl 8)
            if (encCount == 0xF) {
                var value: Int
                do {
                    value = compressed[cmpPos++].toInt() and 0xFF
                    encCount += value
                } while (value == 0xFF)
            }
            encCount += 4

            var source = decPos - back
            if (source < 0) error("Invalid LZ4 back offset: $back at $decPos")
            if (encCount <= back) {
                output.copyInto(output, decPos, source, source + encCount)
                decPos += encCount
            } else {
                repeat(encCount) {
                    output[decPos++] = output[source++]
                }
            }
        } while (cmpPos < compressed.size && decPos < output.size)

        if (decPos != uncompressedSize) {
            error("LZ4 decompressed $decPos bytes, expected $uncompressedSize")
        }
        return output
    }
}
