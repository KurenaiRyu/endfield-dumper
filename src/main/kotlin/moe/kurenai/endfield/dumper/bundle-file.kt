package moe.kurenai.endfield.dumper

data class BundleFile(
    val header: Header,
    val blocks: List<BlockInfo>,
    val directory: List<Node>,
) {

    data class Header(
        val signature: String,
        val version: UInt,
        val unityVersion: String,
        val unityRevision: String,
        val size: UInt = 0U,
        val compressedBlocksInfoSize: UInt,
        val uncompressedBlocksInfoSize: UInt,
        val flag: ArchiveFlag,
        val encFlag: UInt,
    )

    data class BlockInfo (
        val compressedSize: UInt,
        val uncompressedSize: UInt,
        val flag: BlockFlag,
        val extra: UInt = 0U,
    )

    data class Node(
        val path: String,
        val flags: UInt,
        val offset: Long,
        val size: Long,
    )


    @JvmInline
    value class ArchiveFlag(val value: UInt) {

        companion object {
            val CompressionTypeMask = ArchiveFlag(0x3fU)
            val BlocksAndDirectoryInfoCombined = ArchiveFlag(0x40U)
            val BlocksInfoAtTheEnd = ArchiveFlag(0x80U)
            val OldWebPluginCompatibility = ArchiveFlag(0x100U)
            val BlockInfoNeedPaddingAtStart = ArchiveFlag(0x200U)
            val UnityCNEncryption = ArchiveFlag(0x400U)
            val UnityCNEncryption2 = ArchiveFlag(0x1000U)
        }
    }

    @JvmInline
    value class BlockFlag(val value: UShort) {

        val compressionType: UShort
            get() = (value.toInt() and 0x3f).toUShort()

        val streamed: Boolean
            get() = (value.toInt() and 0x40) != 0

        val protected: Boolean
            get() = (value.toInt() and 0x80) != 0

        companion object {
            val CompressionTypeMask = BlockFlag(0x3fU)
            val Streamed = BlockFlag(0x40U)

            fun from(value: UShort): BlockFlag = BlockFlag(value)
        }
    }
}
