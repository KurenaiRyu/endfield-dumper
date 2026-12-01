package moe.kurenai.endfield.dumper

import moe.kurenai.endfield.dumper.util.Lz4Inv
import moe.kurenai.endfield.dumper.util.VfAes
import okio.Buffer
import okio.BufferedSource
import okio.ByteString
import okio.ByteString.Companion.toByteString
import okio.FileHandle
import okio.buffer

object VfsBundleReader {

    fun dataOffset(bundle: BundleFile): Long {
        var offset = if (bundle.header.encFlag >= 7U) 48L else 40L
        if (bundle.header.flag.value and BundleFile.ArchiveFlag.BlocksInfoAtTheEnd.value == 0U) {
            var blocksInfoSize = bundle.header.compressedBlocksInfoSize.toLong()
            if (bundle.header.flag.value and BundleFile.ArchiveFlag.BlockInfoNeedPaddingAtStart.value != 0U) {
                blocksInfoSize = (blocksInfoSize + 15L) and 15L.inv()
            }
            offset += blocksInfoSize
        }
        return offset
    }

    fun readNode(
        fileHandle: FileHandle,
        bundleOffset: Long,
        bundle: BundleFile,
        node: BundleFile.Node,
    ): Buffer {
        validateNode(node)
        if (node.size == 0L) return Buffer()

        val start = locateBlock(bundle, node.offset)
        return fileHandle.source(bundleOffset + start.physicalOffset).buffer().use { source ->
            readNodeFrom(source, bundle, node, start.blockIndex, start.logicalOffset)
        }
    }

    fun readNode(source: BufferedSource, bundle: BundleFile, node: BundleFile.Node): Buffer {
        validateNode(node)
        if (node.size == 0L) return Buffer()

        source.skip(dataOffset(bundle))
        return readNodeFrom(source, bundle, node, 0, 0L)
    }

    private fun readNodeFrom(
        source: BufferedSource,
        bundle: BundleFile,
        node: BundleFile.Node,
        startBlockIndex: Int,
        startLogicalOffset: Long,
    ): Buffer {
        val result = Buffer()
        val nodeStart = node.offset
        val nodeEnd = node.offset + node.size
        var logicalOffset = startLogicalOffset

        for (index in startBlockIndex until bundle.blocks.size) {
            val block = bundle.blocks[index]
            val logicalEnd = logicalOffset + block.uncompressedSize.toLong()
            val intersects = logicalOffset < nodeEnd && logicalEnd > nodeStart

            if (!intersects) {
                source.skip(block.compressedSize.toLong())
                logicalOffset = logicalEnd
                continue
            }

            val compressed = source.readByteString(block.compressedSize.toLong())
            val uncompressed = decodeBlock(compressed, block, index)

            val copyStart = maxOf(nodeStart, logicalOffset) - logicalOffset
            val copyEnd = minOf(nodeEnd, logicalEnd) - logicalOffset
            result.write(uncompressed, copyStart.toInt(), (copyEnd - copyStart).toInt())

            logicalOffset = logicalEnd
            if (logicalOffset >= nodeEnd) break
        }

        check(result.size == node.size) {
            "Node ${node.path} read ${result.size} bytes, expected ${node.size}"
        }
        return result
    }

    private fun locateBlock(bundle: BundleFile, logicalOffset: Long): BlockStart {
        var blockLogicalOffset = 0L
        var physicalOffset = dataOffset(bundle)

        for ((index, block) in bundle.blocks.withIndex()) {
            val logicalEnd = blockLogicalOffset + block.uncompressedSize.toLong()
            if (logicalOffset < logicalEnd) {
                return BlockStart(index, blockLogicalOffset, physicalOffset)
            }
            blockLogicalOffset = logicalEnd
            physicalOffset += block.compressedSize.toLong()
        }

        error("Node logical offset $logicalOffset is outside bundle data")
    }

    private fun validateNode(node: BundleFile.Node) {
        require(node.offset >= 0 && node.size >= 0 && node.size <= Int.MAX_VALUE) {
            "Unsupported node range: ${node.path} offset=${node.offset} size=${node.size}"
        }
    }

    private data class BlockStart(
        val blockIndex: Int,
        val logicalOffset: Long,
        val physicalOffset: Long,
    )

    internal fun decodeBlock(compressed: ByteString, block: BundleFile.BlockInfo, index: Int): ByteString {
        val uncompressed = when {
            block.flag.protected -> ByteArray(block.uncompressedSize.toInt()).toByteString()
            block.flag.compressionType.toInt() == 0 -> compressed
            block.flag.compressionType.toInt() == 5 -> {
                Lz4Inv.decompress(VfAes.decryptBlock(compressed), block.uncompressedSize.toInt())
            }
            else -> error("Unsupported block compression type ${block.flag.compressionType} at block $index")
        }
        if (uncompressed.size.toLong() != block.uncompressedSize.toLong()) {
            error("Block $index uncompressed size ${uncompressed.size}, expected ${block.uncompressedSize}")
        }
        return uncompressed
    }
}
