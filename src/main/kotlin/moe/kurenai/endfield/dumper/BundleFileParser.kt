package moe.kurenai.endfield.dumper

import okio.Buffer
import okio.BufferedSource
import okio.ByteString
import okio.ByteString.Companion.toByteString
import okio.FileHandle
import okio.buffer
import moe.kurenai.endfield.dumper.util.Lz4
import moe.kurenai.endfield.dumper.util.VfAes
import kotlin.experimental.xor

object BundleFileParser {

    fun parse(data: ByteArray): BundleFile {
        return parse(data.toByteString())
    }

    fun parse(data: ByteString): BundleFile {
        return Buffer().write(data).use { parse(it) }
    }

    fun parse(fileHandle: FileHandle, offset: Long = 0L): BundleFile {
        return fileHandle.source(offset).buffer().use { parse(it) }
    }

    fun parse(buffer: BufferedSource): BundleFile {
        if (!verifyHeader(buffer)) error("Invalid bundle header")

        val header = parseHeader(buffer)
        val blocksInfoOffset = if (
            header.flag.value and BundleFile.ArchiveFlag.BlocksInfoAtTheEnd.value != 0U
        ) {
            header.size.toLong() - header.compressedBlocksInfoSize.toLong()
        } else {
            if (header.encFlag >= 7U) 48L else 40L
        }

        val headerConsumed = 8L + 33L
        if (blocksInfoOffset < headerConsumed) {
            error("Invalid bundle blocks info offset: $blocksInfoOffset")
        }
        buffer.skip(blocksInfoOffset - headerConsumed)

        val blocksInfo = readBlocksInfo(buffer, header)
        return Buffer().write(blocksInfo).use { metadata ->
            BundleFile(
                header = header,
                blocks = parseBlock(metadata),
                directory = parseDirectory(metadata),
            )
        }
    }

    private fun readBlocksInfo(buffer: BufferedSource, header: BundleFile.Header): ByteString {
        val compressedSize = header.compressedBlocksInfoSize.toLong()
        if (compressedSize > MAX_BLOCKS_INFO_SIZE) {
            error("Bundle blocks info too large: $compressedSize")
        }

        val compressed = buffer.readByteString(compressedSize)
        val compressionType = header.flag.value and BundleFile.ArchiveFlag.CompressionTypeMask.value
        if (compressionType == 0U) {
            return compressed
        }

        val decrypted = VfAes.decryptBlock(compressed)
        return Lz4.decompress(decrypted, header.uncompressedBlocksInfoSize.toInt())
    }

    fun verifyHeader(buffer: BufferedSource): Boolean {
        val a = buffer.readInt().toUInt()
        val b = buffer.readInt().toUInt()
        val c1 = 4U * (a xor 0x4A92F0CDU) and 0xFFFF0000U
        val c2 = (a xor 0x4A92F0CDU).rotateRight(14)
        val c3 = c1 xor c2 xor 0xD8B1E637U
        return b == c3
    }

    fun parseHeader(buffer: BufferedSource): BundleFile.Header {
        val signature = "UnityFS"
        val version = 6U
        val unityVersion = "5.x.x"
        val unityRevision = "2021.3.3f5"

        val compressedBlocksInfoSize2 = buffer.readShort()
        val flags2 = buffer.readInt()
        var encFlag = buffer.readInt()
        val size2 = buffer.readInt()
        val flags1 = buffer.readInt()
        val uncompressedBlocksInfoSize1 = buffer.readShort()
        buffer.skip(4) // unknown
        val uncompressedBlocksInfoSize2 = buffer.readShort()
        val size1 = buffer.readInt()
        val compressedBlocksInfoSize1 = buffer.readShort()
        buffer.skip(1) // unknown

        // descramble

        var compressedBlocksInfoSize = Buffer()
            .writeShort(((compressedBlocksInfoSize1 xor compressedBlocksInfoSize2).toInt() xor 0xA121))
            .writeShort(compressedBlocksInfoSize2.toInt())
            .readInt()
            .toUInt()
        compressedBlocksInfoSize = compressedBlocksInfoSize.rotateRight(18) xor 0xF74324EEU

        var uncompressedBlocksInfoSize = Buffer()
            .writeShort((uncompressedBlocksInfoSize1 xor uncompressedBlocksInfoSize2).toInt() xor 0xA121)
            .writeShort(uncompressedBlocksInfoSize2.toInt())
            .readInt()
            .toUInt()
        uncompressedBlocksInfoSize = uncompressedBlocksInfoSize.rotateRight(18) xor 0xF74324EEU

        var size = Buffer()
            .writeInt(size1 xor size2 xor 0xDAD76848U.toInt())
            .writeInt(size2)
            .readLong()
            .toULong()
        size = size.rotateRight(18) xor 0xA4F1A11747816520UL

        encFlag = encFlag xor flags2
        val flag = flags1.toUInt() xor flags2.toUInt() xor 0xA7F49310U

        return BundleFile.Header(
            signature = signature,
            version = version,
            unityVersion = unityVersion,
            unityRevision = unityRevision,
            size = size.toUInt(),
            compressedBlocksInfoSize = compressedBlocksInfoSize,
            uncompressedBlocksInfoSize = uncompressedBlocksInfoSize,
            flag = BundleFile.ArchiveFlag(flag),
            encFlag = encFlag.toUInt(),
        )
    }

    fun parseBlock(buffer: BufferedSource): List<BundleFile.BlockInfo> {
        val encCount = Integer.reverseBytes(buffer.readIntLe() xor 0x8A7BF723U.toInt()).toUInt()
        val low = encCount and 0xFFFFU
        val high = encCount shr 16
        var blockCount = ((low xor high) shl 16) or low
        blockCount = blockCount.rotateRight(18) xor 0x91CE0A4FU

        // Sanity check: 合法 VFS bundle 的 block 数量通常 1-10，绝不会超过几千
        // 坏 bundle descramble 出来可能是几亿 → 循环分配十几 GB → OOM
        if (blockCount > 10000U) error("VFS blocksCount too large: $blockCount (likely corrupted/wrong-key bundle)")

        val blocks = mutableListOf<BundleFile.BlockInfo>()
        repeat(blockCount.toInt()) {
            val a = buffer.readShort().toUShort()
            val b = buffer.readShort().toUShort()
            val c = buffer.readShort().toUShort()
            val encFlag = buffer.readShort().toUShort() xor 0x9CD6U
            val d = buffer.readShort().toUShort()

            val encFlagLow = (encFlag.toInt() and 0xFF).toUShort()
            val encFlagHigh = (encFlag.toInt() ushr 8).toUShort()

            val flagBase = ((encFlagLow.toInt() xor encFlagHigh.toInt()) shl 8) or encFlagLow.toInt()
            val flagRotated = ((flagBase shl 14) or (flagBase ushr 2)) and 0xFFFF
            val flag = (c.toInt() xor flagRotated xor 0x523F).toUShort()

            var uncompressedSize = ((a xor c xor 0xA121U).toUInt() shl 16) or c.toUInt()
            uncompressedSize = uncompressedSize.rotateRight(18) xor 0xF74324EEU

            var compressedSize = ((b xor d xor 0xA121U).toUInt() shl 16) or d.toUInt()
            compressedSize = compressedSize.rotateRight(18) xor 0xF74324EEU

            // 1.7.2：flags 带 0x80 的块在索引里多一个 uint32；其数据区是受保护加密块。
            val extra = if ((flag.toInt() and 0x80) != 0) {
                buffer.readInt().toUInt()
            } else 0U

            blocks.add(BundleFile.BlockInfo(
                compressedSize = compressedSize,
                uncompressedSize = uncompressedSize,
                flag = BundleFile.BlockFlag.from(flag),
                extra = extra,
            ))
        }

        return blocks
    }

    fun parseDirectory(buffer: BufferedSource): List<BundleFile.Node> {
        val encCount = buffer.readInt().toUInt() xor 0x6B0AE55DU
        val low = encCount and 0xFFFFU
        val high = encCount shr 16
        var nodesCount = ((low xor high) shl 16) or low
        nodesCount = nodesCount.rotateRight(18) xor 0xE4C1D9F2U

        if (nodesCount > 10000U) error("VFS nodesCount too large: $nodesCount (likely corrupted/wrong-key bundle)")

        val nodes = mutableListOf<BundleFile.Node>()
        repeat(nodesCount.toInt()) {
            val a = buffer.readInt().toUInt() xor 0x8E06A9F8U
            val b = buffer.readInt().toUInt()
            val c = buffer.readInt().toUInt()
            val d = buffer.readInt().toUInt()

            val pathBuffer = Buffer()
            while (pathBuffer.size < 64 && !buffer.exhausted()) {
                val bt = buffer.readByte()
                if (bt == 0.toByte()) break
                val index = pathBuffer.size.toInt()
                pathBuffer.writeByte((bt.toInt() xor ((index xor 0x97) and 0xFF)))
            }
            val path = pathBuffer.readUtf8()

            val e = buffer.readInt().toUInt()

            val a0 = a and 0xFFFFU
            val a1 = a shr 16
            var flags = ((a1 xor a0) shl 16) or a0
            flags = flags.rotateRight(18) xor 0xF13927C4U xor b

            var offset = ((d xor c xor 0xDAD76848U).toULong() shl 32) or c.toULong()
            offset = offset.rotateLeft(14) xor 0xA4F1A11747816520UL

            var size = ((b xor e xor 0xDAD76848U).toULong() shl 32) or e.toULong()
            size = size.rotateLeft(14) xor 0xA4F1A11747816520UL

            nodes.add(BundleFile.Node(
                path = path,
                flags = flags,
                offset = offset.toLong(),
                size = size.toLong(),
            ))
        }

        return nodes
    }

    private const val MAX_BLOCKS_INFO_SIZE = 64L * 1024 * 1024
}
