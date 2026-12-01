package moe.kurenai.endfield.dumper

import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.toByteString

object SerializedFileParser {

    private const val CLASS_ID_ASSET_BUNDLE = 142
    private const val BUILD_TARGET_NO_TARGET = -2

    fun parse(data: ByteArray): SerializedFileInfo {
        return parse(data.toByteString())
    }

    fun parse(data: ByteString): SerializedFileInfo {
        return parseConsuming(Buffer().write(data))
    }

    fun parse(buffer: Buffer): SerializedFileInfo {
        return parseConsuming(buffer.copy())
    }

    private fun parseConsuming(buffer: Buffer): SerializedFileInfo {
        val initialSize = buffer.size

        var metadataSize = buffer.readInt().toUInt()
        buffer.readInt() // file size, legacy field
        val version = buffer.readInt()
        var dataOffset = buffer.readInt().toUInt().toLong()

        val littleEndian: Boolean
        if (version >= 9) {
            littleEndian = buffer.readByte().toInt() == 0
            buffer.skip(3)
        } else {
            error("Legacy SerializedFile version $version is not supported")
        }

        var fileSize = 0L
        if (version >= 22) {
            metadataSize = buffer.readInt().toUInt()
            fileSize = buffer.readLong()
            dataOffset = buffer.readLong()
            buffer.skip(8)
        }

        val unityVersion = if (version >= 7) readUtf8UntilNull(buffer) else ""
        val targetPlatform = if (version >= 8) readInt32(buffer, littleEndian) else 0
        val enableTypeTree = version < 13 || buffer.readByte().toInt() != 0

        val typeCount = readCount(buffer, "typeCount", 100_000, littleEndian)
        val types = ArrayList<SerializedTypeInfo>(typeCount)
        repeat(typeCount) {
            types += SerializedTypeInfo(
                classID = readType(
                    buffer, version, enableTypeTree, isRefType = false, littleEndian = littleEndian,
                ),
            )
        }

        if (version >= 7 && version < 14) {
            readInt32(buffer, littleEndian) // bigIDEnabled
        }

        val objectCount = readCount(buffer, "objectCount", 1_000_000, littleEndian)
        val objects = ArrayList<SerializedObjectInfo>(objectCount)
        repeat(objectCount) {
            val pathID = if (version < 14) {
                readInt32(buffer, littleEndian).toLong()
            } else {
                align(buffer, 4, initialSize)
                readInt64(buffer, littleEndian)
            }

            var byteStart = if (version >= 22) {
                readInt64(buffer, littleEndian)
            } else {
                readInt32(buffer, littleEndian).toUInt().toLong()
            }
            byteStart += dataOffset
            val byteSize = readInt32(buffer, littleEndian).toUInt().toInt()
            val typeID = readInt32(buffer, littleEndian)
            val classID = if (version < 16) {
                readUInt16(buffer, littleEndian)
            } else {
                types.getOrNull(typeID)?.classID
                    ?: error("Invalid serialized type index $typeID")
            }

            if (version < 11) readUInt16(buffer, littleEndian)
            if (version in 11 until 17) readInt16(buffer, littleEndian)
            if (version == 15 || version == 16) buffer.readByte()

            objects += SerializedObjectInfo(
                pathID = pathID,
                byteStart = byteStart,
                byteSize = byteSize,
                typeID = typeID,
                classID = classID,
            )
        }

        if (version >= 11) {
            val scriptCount = readCount(buffer, "scriptCount", 1_000_000, littleEndian)
            repeat(scriptCount) {
                readInt32(buffer, littleEndian)
                if (version < 14) {
                    readInt32(buffer, littleEndian)
                } else {
                    align(buffer, 4, initialSize)
                    readInt64(buffer, littleEndian)
                }
            }
        }

        val externalCount = readCount(buffer, "externalCount", 100_000, littleEndian)
        val externals = ArrayList<String>(externalCount)
        repeat(externalCount) {
            if (version >= 6) readUtf8UntilNull(buffer)
            if (version >= 5) {
                buffer.skip(16)
                readInt32(buffer, littleEndian)
            }
            externals += readUtf8UntilNull(buffer)
        }

        if (version >= 20) {
            val refTypeCount = readCount(buffer, "refTypeCount", 100_000, littleEndian)
            repeat(refTypeCount) {
                readType(
                    buffer, version, enableTypeTree, isRefType = true, littleEndian = littleEndian,
                )
            }
        }

        if (version >= 5) readUtf8UntilNull(buffer)

        return SerializedFileInfo(
            metadataSize = metadataSize,
            fileSize = fileSize,
            version = version,
            dataOffset = dataOffset,
            littleEndian = littleEndian,
            unityVersion = unityVersion,
            targetPlatform = targetPlatform,
            types = types,
            objects = objects,
            externals = externals,
        )
    }

    fun readAssetBundle(data: ByteArray, file: SerializedFileInfo, obj: SerializedObjectInfo): AssetBundleInfo {
        return readAssetBundle(data.toByteString(), file, obj)
    }

    fun readAssetBundle(data: ByteString, file: SerializedFileInfo, obj: SerializedObjectInfo): AssetBundleInfo {
        return readAssetBundleConsuming(Buffer().write(data), file, obj)
    }

    fun readAssetBundle(buffer: Buffer, file: SerializedFileInfo, obj: SerializedObjectInfo): AssetBundleInfo {
        return readAssetBundleConsuming(buffer.copy(), file, obj)
    }

    private fun readAssetBundleConsuming(
        buffer: Buffer,
        file: SerializedFileInfo,
        obj: SerializedObjectInfo,
    ): AssetBundleInfo {
        require(obj.classID == CLASS_ID_ASSET_BUNDLE) {
            "Object ${obj.pathID} is not AssetBundle: ${obj.classID}"
        }

        val initialSize = buffer.size
        buffer.skip(obj.byteStart)

        if (file.targetPlatform == BUILD_TARGET_NO_TARGET) {
            buffer.skip(4) // Object.m_ObjectHideFlags
            buffer.skip(4 + 8) // EditorExtension prefab PPtrs, legacy pathID width
            buffer.skip(4 + 8)
        }

        val name = readAlignedString(buffer, initialSize, file.littleEndian)
        readInt32(buffer, file.littleEndian) // AssetBundle.m_PathFlags (Endfield)

        val preloadCount = readCount(buffer, "preloadCount", 10_000_000, file.littleEndian)
        val preloads = ArrayList<AssetBundleInfo.AssetBundlePptr>(preloadCount)
        repeat(preloadCount) {
            preloads += readPptr(buffer, file.version, file.littleEndian)
        }

        val containerCount = readCount(buffer, "containerCount", 1_000_000, file.littleEndian)
        val containers = ArrayList<AssetBundleInfo.AssetBundleContainer>(containerCount)
        repeat(containerCount) {
            val path = readAlignedString(buffer, initialSize, file.littleEndian)
            val preloadIndex = readInt32(buffer, file.littleEndian)
            val preloadSize = readInt32(buffer, file.littleEndian)
            val asset = readPptr(buffer, file.version, file.littleEndian)
            containers += AssetBundleInfo.AssetBundleContainer(path, preloadIndex, preloadSize, asset)
        }

        return AssetBundleInfo(obj.pathID, name, preloads, containers)
    }

    private fun readPptr(
        buffer: Buffer,
        version: Int,
        littleEndian: Boolean,
    ): AssetBundleInfo.AssetBundlePptr {
        val fileID = readInt32(buffer, littleEndian)
        val pathID = if (version < 14) {
            readInt32(buffer, littleEndian).toLong()
        } else {
            readInt64(buffer, littleEndian)
        }
        return AssetBundleInfo.AssetBundlePptr(fileID, pathID)
    }

    private fun readType(
        buffer: Buffer,
        version: Int,
        enableTypeTree: Boolean,
        isRefType: Boolean,
        littleEndian: Boolean,
    ): Int {
        val classID = readInt32(buffer, littleEndian)
        if (version >= 16) buffer.readByte() // m_IsStrippedType
        val scriptTypeIndex = if (version >= 17) readInt16(buffer, littleEndian) else -1

        if (version >= 13) {
            if (isRefType && scriptTypeIndex >= 0) {
                buffer.skip(16)
            } else if ((version < 16 && classID < 0) || (version >= 16 && classID == 114)) {
                buffer.skip(16)
            }
            buffer.skip(16) // old type hash
        }

        if (enableTypeTree) {
            if (version >= 12 || version == 10) {
                skipTypeTreeBlob(buffer, version, littleEndian)
            } else {
                skipLegacyTypeTree(buffer, version, littleEndian)
            }
            if (version >= 21) {
                if (isRefType) {
                    readUtf8UntilNull(buffer)
                    readUtf8UntilNull(buffer)
                    readUtf8UntilNull(buffer)
                } else {
                    val dependencyCount = readCount(buffer, "typeDependencyCount", 1_000_000, littleEndian)
                    buffer.skip(dependencyCount.toLong() * 4)
                }
            }
        }

        return classID
    }

    private fun skipTypeTreeBlob(buffer: Buffer, version: Int, littleEndian: Boolean) {
        val nodeCount = readCount(buffer, "typeTreeNodeCount", 100_000, littleEndian)
        val stringBufferSize = readCount(buffer, "typeTreeStringBufferSize", 10_000_000, littleEndian)
        val nodeSize = if (version >= 19) 32 else 24
        buffer.skip(nodeCount.toLong() * nodeSize)
        buffer.skip(stringBufferSize.toLong())
    }

    private fun skipLegacyTypeTree(buffer: Buffer, version: Int, littleEndian: Boolean) {
        readUtf8UntilNull(buffer)
        readUtf8UntilNull(buffer)
        readInt32(buffer, littleEndian)
        if (version == 2) readInt32(buffer, littleEndian)
        if (version != 3) readInt32(buffer, littleEndian)
        readInt32(buffer, littleEndian)
        readInt32(buffer, littleEndian)
        if (version != 3) readInt32(buffer, littleEndian)
        val children = readCount(buffer, "typeTreeChildren", 10_000, littleEndian)
        repeat(children) {
            skipLegacyTypeTree(buffer, version, littleEndian)
        }
    }

    private fun readUInt16(buffer: Buffer, littleEndian: Boolean): Int {
        val value = if (littleEndian) buffer.readShortLe() else buffer.readShort()
        return value.toInt() and 0xFFFF
    }

    private fun readInt16(buffer: Buffer, littleEndian: Boolean): Int {
        return (if (littleEndian) buffer.readShortLe() else buffer.readShort()).toInt()
    }

    private fun readInt32(buffer: Buffer, littleEndian: Boolean): Int {
        return if (littleEndian) buffer.readIntLe() else buffer.readInt()
    }

    private fun readInt64(buffer: Buffer, littleEndian: Boolean): Long {
        return if (littleEndian) buffer.readLongLe() else buffer.readLong()
    }

    private fun readCount(buffer: Buffer, field: String, max: Int, littleEndian: Boolean): Int {
        val value = readInt32(buffer, littleEndian)
        if (value < 0 || value > max) error("$field out of range: $value")
        return value
    }

    private fun readUtf8UntilNull(buffer: Buffer): String {
        val nullIndex = buffer.indexOf(0.toByte())
        if (nullIndex == -1L) return buffer.readUtf8()
        val value = buffer.readUtf8(nullIndex)
        buffer.readByte()
        return value
    }

    private fun readAlignedString(buffer: Buffer, initialSize: Long, littleEndian: Boolean): String {
        val length = readInt32(buffer, littleEndian)
        if (length < 0) error("Invalid aligned string length $length")
        val value = buffer.readUtf8(length.toLong())
        align(buffer, 4, initialSize)
        return value
    }

    private fun align(buffer: Buffer, alignment: Int, initialSize: Long) {
        val position = initialSize - buffer.size
        val mod = position % alignment
        if (mod != 0L) buffer.skip(alignment - mod)
    }
}
