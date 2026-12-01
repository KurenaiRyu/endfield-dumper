package moe.kurenai.endfield.dumper

import moe.kurenai.endfield.dumper.exception.EndfieldDumperException
import moe.kurenai.endfield.dumper.exception.VFSException
import moe.kurenai.endfield.dumper.util.CryptUtils.decryptChaCha20
import moe.kurenai.endfield.dumper.util.OkioUtils.FS
import okio.Buffer
import okio.BufferedSource
import okio.FileHandle
import okio.Path
import okio.buffer
import java.util.zip.CRC32

object VFSBlockParser {

    const val BLOCK_HEAD_LEN = 12L

    /**
     * Parse block info from [fileHandle]
     */
    fun parse(fileHandle: FileHandle, verifyCrc: Boolean = true): VfsBlockInfo {
        if (fileHandle.size() < BLOCK_HEAD_LEN) throw EndfieldDumperException("invalid block data: data too short")

        return fileHandle.source().buffer().use { buff ->

            val nonce = buff.readByteString(BLOCK_HEAD_LEN)
            val data = buff.readByteArray()

            val decrypted = decryptChaCha20(data, nonce.toByteArray())

            if (verifyCrc) verifyCrc(decrypted)

            doParse(decrypted)
        }
    }

    private fun verifyCrc(bytes: ByteArray) {

        val crc = CRC32()
        val dataLength = bytes.size - 4
        crc.update(bytes, 0, dataLength)
        val actual = crc.value.toInt()
        val expected = Buffer().write(bytes.sliceArray(dataLength..< dataLength + 4)).readIntLe()
        if (actual != expected) throw VFSException(
            "CRC mismatch: expected 0x${expected.toString(16).padStart(8, '0')}, " +
                    "got 0x${actual.toString(16).padStart(8, '0')}"
        )
    }

    private fun doParse(bytes: ByteArray): VfsBlockInfo {
        if (bytes.size < 4) throw VFSException("Data too short")
        val buffer = Buffer().write(bytes)

        val rawVersion = buffer.readIntLe()
        val codeVersion: Int
        val version: Int
        if (rawVersion < 11) {
            version = buffer.readIntLe()
            codeVersion = rawVersion
        } else {
            codeVersion = 3
            version = rawVersion
        }

//        if (codeVersion !in 1..5) {
//            throw EndfieldDumperException("invalid block data: unsupported code version $codeVersion")
//        }

        val groupConfigName = buffer.readUtf8(buffer.readShortLe().toLong())
        val groupConfigHashName = buffer.readLongLe()
        val groupFileInfoNum = buffer.readIntLe()
        val groupChunksLength = buffer.readLongLe()
        val blockType = VfsBlockType.parse(buffer.readByte().toUByte().toInt())
        val chunkCount = buffer.readCount( "chunk_count")

        val header = VfsBlockHeader(
            version = version,
            groupConfigName = groupConfigName,
            groupConfigHashName = groupConfigHashName,
            groupFileInfoNum = groupFileInfoNum,
            groupChunksLength = groupChunksLength,
            blockType = blockType,
            codeVersion = codeVersion,
        )

        val chunks = ArrayList<VfsChunkInfo>(chunkCount)
        with(header) {
            repeat(chunkCount) {
                chunks += buffer.readChunk()
            }
        }

        return VfsBlockInfo(
            header = header,
            chunks = chunks,
        )
    }

    context(header: VfsBlockHeader)
    private fun BufferedSource.readTag(): VfsFileTag {
        return when (header.codeVersion) {
            in 0..3 -> VfsFileTag.NONE
            4 -> VfsFileTag.AUDIT
            else -> VfsFileTag(readLongLe())
        }
    }

    context(header: VfsBlockHeader)
    private fun BufferedSource.readChunk(): VfsChunkInfo {
        val md5Name = readByteString(16)
        val contentMd5 = readByteString(16)
        val length = readLongLe()
        val chunkBlockType = VfsBlockType.parse(readByte().toUByte().toInt())
        val mainTag = readTag()

        val fileCount = readCount( "file_count")
        val files = ArrayList<VfsFileInfo>(fileCount)
        repeat(fileCount) {
            files += readFile()
        }
        return VfsChunkInfo(
            md5Name = md5Name,
            contentMd5 = contentMd5,
            length = length,
            blockType = chunkBlockType,
            mainTag = mainTag,
            files = files,
        )
    }

    context(header: VfsBlockHeader)
    private fun BufferedSource.readFile(): VfsFileInfo {
        val fileName = readUtf8(readShortLe().toUShort().toLong())
        val fileNameHash = readLongLe()
        val fileChunkMd5 = readByteString(16)
        val fileDataMd5 = readByteString(16)
        val offset = readLongLe()
        val fileLength = readLongLe()
        val fileType = VfsBlockType.parse(readByte().toUByte().toInt())
        val useEncrypt = readByte().toUByte().toInt() != 0
        val ivSeed = if (useEncrypt) readLongLe() else 0L
        val fileTag = readTag()

        return VfsFileInfo(
            fileName = fileName,
            fileNameHash = fileNameHash,
            fileChunkMd5 = fileChunkMd5,
            fileDataMd5 = fileDataMd5,
            offset = offset,
            length = fileLength,
            blockType = fileType,
            useEncrypt = useEncrypt,
            ivSeed = ivSeed,
            fileTag = fileTag,
        )
    }

    private fun BufferedSource.readCount(fieldName: String): Int {
        val count = readIntLe()
        if (count < 0) throw EndfieldDumperException("invalid block data: negative $fieldName $count")
        return count
    }

}