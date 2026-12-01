package moe.kurenai.endfield.dumper

import okio.ByteString
import java.util.Locale

enum class VfsBlockType(val id: Int, val storageName: String) {
    None(0, "None"),
    InitialAudio(1, "InitAudio"),
    InitialBundle(2, "InitBundle"),
    InitialExtendData(3, "InitialExtendData"),
    BundleManifest(4, "BundleManifest"),
    IFixPatch(5, "IFixPatchOut"),
    AuditStreaming(6, "AuditStreaming"),
    AuditDynamicStreaming(7, "AuditDynamicStreaming"),
    AuditIV(8, "AuditIV"),
    AuditAudio(9, "AuditAudio"),
    AuditVideo(10, "AuditVideo"),
    Bundle(11, "Bundle"),
    Audio(12, "Audio"),
    Video(13, "Video"),
    IV(14, "IV"),
    Streaming(15, "Streaming"),
    DynamicStreaming(16, "DynamicStreaming"),
    Lua(17, "Lua"),
    Table(18, "Table"),
    JsonData(19, "JsonData"),
    ExtendData(20, "ExtendData"),
    HotfixAudio(21, "HotfixAudio"),
    Terrain(22, "Terrain"),
    AudioChinese(101, "AudioChinese"),
    AudioEnglish(102, "AudioEnglish"),
    AudioJapanese(103, "AudioJapanese"),
    AudioKorean(104, "AudioKorean"),
    JsonLipChinese(105, "JsonLipChinese"),
    JsonLipEnglish(106, "JsonLipEnglish"),
    JsonLipJapanese(107, "JsonLipJapanese"),
    JsonLipKorean(108, "JsonLipKorean"),
    Raw(255, "Raw");

    companion object {
        val dumpable: List<VfsBlockType> = entries.filter { it != None && it != Raw }

        fun parse(value: Int): VfsBlockType = entries.firstOrNull { it.id == value } ?: Raw

        fun parseCliValue(value: String): VfsBlockType {
            val numeric = value.toIntOrNull()
            if (numeric != null) return parse(numeric)
            val normalized = normalize(value)
            return dumpable.firstOrNull {
                normalize(it.name) == normalized || normalize(it.storageName) == normalized
            } ?: throw IllegalArgumentException("unknown Endfield VFS block type: $value")
        }

        private fun normalize(value: String): String = value
            .replace("-", "")
            .replace("_", "")
            .lowercase(Locale.ROOT)
    }
}

@JvmInline
value class VfsFileTag(val value: Long) {
    companion object {
        val NONE = VfsFileTag(0L)
        val AUDIT = VfsFileTag(0x0020_9C85_5B11_B951)
    }
}

data class VfsFileInfo(
    val fileName: String,
    val fileNameHash: Long,
    val fileChunkMd5: ByteString,
    val fileDataMd5: ByteString,
    val offset: Long,
    val length: Long,
    val blockType: VfsBlockType,
    val useEncrypt: Boolean,
    val ivSeed: Long,
    val fileTag: VfsFileTag,
) {
    lateinit var bundle: BundleFile
}

data class VfsChunkInfo(
    val md5Name: ByteString,
    val contentMd5: ByteString,
    val length: Long,
    val blockType: VfsBlockType,
    val mainTag: VfsFileTag,
    val files: List<VfsFileInfo>,
) {
    val fileName: String
        get() = md5Name.hex() + ".chk"
}

data class VfsBlockHeader (
    val version: Int,
    val groupConfigName: String,
    val groupConfigHashName: Long,
    val groupFileInfoNum: Int,
    val groupChunksLength: Long,
    val blockType: VfsBlockType,
    val codeVersion: Int,
)

data class VfsBlockInfo(
    val header: VfsBlockHeader,
    val chunks: List<VfsChunkInfo>,
)
