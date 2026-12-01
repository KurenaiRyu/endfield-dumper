package moe.kurenai.endfield.dumper

import moe.kurenai.endfield.dumper.util.EndfieldKeys
import moe.kurenai.endfield.dumper.util.OkioUtils.FS
import moe.kurenai.endfield.dumper.util.XxHash3
import okio.Buffer
import okio.BufferedSource
import okio.CipherSource
import okio.FileHandle
import okio.Path
import okio.buffer
import javax.crypto.Cipher
import javax.crypto.spec.ChaCha20ParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.use

/**
 * VFS 总入口。
 *
 * - [load]：读取配置的 block 信息，并为 `Bundle` block 建立 container 索引。
 * - [loadVfsBlock]：读取单个 `.blc`。
 * - [loadBundle]：读取单个 VFS bundle 文件。
 *
 * [maxChunks] 和 [maxFilesPerChunk] 用于限制 `load` 的扫描量。
 */
class VfsLoader(
    val streamingAssetsPath: Path,
    val persistentPath: Path = streamingAssetsPath.parent!!.resolve("Persistent"),
    val filterTypes: List<VfsBlockType> = VfsBlockType.dumpable,
    val hashKey: ByteArray = EndfieldKeys.unityHashSecret,
    val chachaKey: ByteArray = EndfieldKeys.chachaKey,
    val xxteaKey: ByteArray = EndfieldKeys.xxteaKey,
    val maxChunks: Int? = null,
    val maxFilesPerChunk: Int? = null,
) {
    private val vfsRoot: Path = streamingAssetsPath.resolve(VFS_DIR)
    private val hashCache = mutableMapOf<String, String>()
    private val blockInfoCache = mutableMapOf<VfsBlockType, VfsBlockInfo>()
    private var containerScanResult: VfsContainerScanResult? = null

    /**
     * 加载入口。首次调用扫描一次，后续调用返回缓存结果。
     */
    fun load(): VfsContainerScanResult {
        containerScanResult?.let { return it }

        val entries = mutableListOf<VfsContainerEntry>()
        val errors = mutableListOf<VfsScanError>()
        var chunksScanned = 0
        var bundlesScanned = 0
        var cabsScanned = 0

        for (type in filterTypes) {
            val blockInfo = try {
                loadVfsBlock(type)
            } catch (_: java.io.FileNotFoundException) {
                continue
            }
            if (type != VfsBlockType.Bundle) continue

            val chunks = blockInfo.chunks.limit(maxChunks)
            chunksScanned += chunks.size

            for (chunk in chunks) {
                openChunk(type, chunk).use { chunkHandle ->
                    val files = chunk.files.limit(maxFilesPerChunk)
                    for (file in files) {
                        bundlesScanned++
                        try {
                            val (bundleEntries, bundleCabs, bundleErrors) =
                                scanBundle(chunkHandle, chunk.fileName, file)
                            entries += bundleEntries
                            cabsScanned += bundleCabs
                            errors += bundleErrors
                        } catch (e: Exception) {
                            errors += VfsScanError(
                                chunkFile = chunk.fileName,
                                bundleFile = file.fileName,
                                cabPath = null,
                                message = e.message ?: e.javaClass.name,
                            )
                        }
                    }
                }
            }
        }

        return VfsContainerScanResult(
            entries = entries,
            errors = errors,
            chunksScanned = chunksScanned,
            bundlesScanned = bundlesScanned,
            cabsScanned = cabsScanned,
        ).also { containerScanResult = it }
    }

    fun loadVfsBlock(type: VfsBlockType): VfsBlockInfo {
        return blockInfoCache.getOrPut(type) {
            FS.openReadOnly(type.filePath()).use { VFSBlockParser.parse(it) }
        }
    }

    fun loadBundle(type: VfsBlockType, chunk: VfsChunkInfo): List<BundleFile> {
        return openChunk(type, chunk).use { fileHandle ->
            chunk.files.limit(maxFilesPerChunk).map { file ->
                loadBundle(fileHandle, file)
            }
        }
    }

    fun loadBundle(fileHandle: FileHandle, file: VfsFileInfo): BundleFile {
        return openVfsFileSource(fileHandle, file).use { source ->
            BundleFileParser.parse(source)
        }.also {
            file.bundle = it
        }
    }

    private fun scanBundle(
        chunkHandle: FileHandle,
        chunkFile: String,
        file: VfsFileInfo,
    ): Triple<List<VfsContainerEntry>, Int, List<VfsScanError>> {
        val bundle = openVfsFileSource(chunkHandle, file).use { source ->
            BundleFileParser.parse(source)
        }
        file.bundle = bundle

        val entries = mutableListOf<VfsContainerEntry>()
        val errors = mutableListOf<VfsScanError>()
        val targets = bundle.directory
            .filter { it.isCabNode() }
            .sortedBy { it.offset }
            .map { CabTarget(it) }
        if (targets.isEmpty()) return Triple(entries, 0, errors)

        openBundleDataSource(chunkHandle, file, bundle).use { source ->
            var logicalOffset = 0L
            var nextTarget = 0
            val active = mutableListOf<CabTarget>()

            for ((blockIndex, block) in bundle.blocks.withIndex()) {
                val blockStart = logicalOffset
                val blockEnd = blockStart + block.uncompressedSize.toLong()

                while (nextTarget < targets.size && targets[nextTarget].node.offset < blockEnd) {
                    val target = targets[nextTarget++]
                    if (target.node.offset + target.node.size > blockStart) {
                        active += target
                    } else {
                        target.failed = true
                        errors += scanError(
                            chunkFile,
                            file,
                            target.node,
                            "CAB ends before block $blockIndex",
                        )
                    }
                }

                val expired = active.filter {
                    it.node.offset + it.node.size <= blockStart && it.written < it.node.size
                }
                for (target in expired) {
                    target.failed = true
                    errors += scanError(
                        chunkFile,
                        file,
                        target.node,
                        "CAB incomplete before block $blockIndex",
                    )
                    active.remove(target)
                    target.buffer.clear()
                }

                val intersecting = active.filter { it.intersects(blockStart, blockEnd) }
                if (intersecting.isEmpty()) {
                    source.skip(block.compressedSize.toLong())
                    logicalOffset = blockEnd
                    continue
                }

                val blockData = try {
                    val compressed = source.readByteString(block.compressedSize.toLong())
                    VfsBundleReader.decodeBlock(compressed, block, blockIndex)
                } catch (e: Exception) {
                    for (target in intersecting) {
                        target.failed = true
                        errors += scanError(
                            chunkFile,
                            file,
                            target.node,
                            "block $blockIndex decode failed: ${e.message ?: e.javaClass.name}",
                        )
                        active.remove(target)
                        target.buffer.clear()
                    }
                    logicalOffset = blockEnd
                    continue
                }

                for (target in intersecting) {
                    val node = target.node
                    val start = maxOf(blockStart, node.offset)
                    val end = minOf(blockEnd, node.offset + node.size)
                    if (start >= end) continue

                    target.buffer.write(blockData, (start - blockStart).toInt(), (end - start).toInt())
                    target.written += end - start

                    if (target.written == node.size) {
                        try {
                            entries += parseCabEntries(target, chunkFile, file)
                        } catch (e: Exception) {
                            errors += scanError(
                                chunkFile,
                                file,
                                node,
                                e.message ?: e.javaClass.name,
                            )
                        } finally {
                            target.buffer.clear()
                            active.remove(target)
                        }
                    }
                }

                logicalOffset = blockEnd
            }

            for (target in targets) {
                if (!target.failed && target.written < target.node.size) {
                    errors += scanError(
                        chunkFile,
                        file,
                        target.node,
                        "incomplete CAB: ${target.written}/${target.node.size}",
                    )
                    target.buffer.clear()
                }
            }
        }

        return Triple(entries, targets.size, errors)
    }

    private fun parseCabEntries(
        target: CabTarget,
        chunkFile: String,
        file: VfsFileInfo,
    ): List<VfsContainerEntry> {
        val node = target.node
        val serialized = SerializedFileParser.parse(target.buffer)
        val entries = mutableListOf<VfsContainerEntry>()

        for (obj in serialized.objects) {
            if (obj.classID != CLASS_ID_ASSET_BUNDLE) continue
            val assetBundle = SerializedFileParser.readAssetBundle(target.buffer, serialized, obj)
            for (container in assetBundle.containers) {
                entries += VfsContainerEntry(
                    chunkFile = chunkFile,
                    bundleFile = file.fileName,
                    bundleOffset = file.offset,
                    cabPath = node.path,
                    cabOffset = node.offset,
                    cabSize = node.size,
                    containerPath = container.path,
                    preloadIndex = container.preloadIndex,
                    preloadSize = container.preloadSize,
                    assetFileID = container.asset.fileID,
                    assetPathID = container.asset.pathID,
                    assetBundlePathID = assetBundle.objectPathID,
                    assetBundleName = assetBundle.name,
                )
            }
        }
        return entries
    }

    private fun scanError(
        chunkFile: String,
        file: VfsFileInfo,
        node: BundleFile.Node,
        message: String,
    ): VfsScanError {
        return VfsScanError(
            chunkFile = chunkFile,
            bundleFile = file.fileName,
            cabPath = node.path,
            message = message,
        )
    }

    private fun openBundleDataSource(
        chunkHandle: FileHandle,
        file: VfsFileInfo,
        bundle: BundleFile,
    ): BufferedSource {
        val dataOffset = VfsBundleReader.dataOffset(bundle)
        return if (file.useEncrypt) {
            openVfsFileSource(chunkHandle, file).also { it.skip(dataOffset) }
        } else {
            chunkHandle.source(file.offset + dataOffset).buffer()
        }
    }

    private fun BundleFile.Node.isCabNode(): Boolean {
        return size > 0 &&
            path.startsWith("CAB-") &&
            !path.endsWith(".resS") &&
            !path.endsWith(".resource")
    }

    private class CabTarget(val node: BundleFile.Node) {
        val buffer = Buffer()
        var written = 0L
        var failed = false

        fun intersects(blockStart: Long, blockEnd: Long): Boolean {
            return node.offset < blockEnd && node.offset + node.size > blockStart
        }
    }

    private fun openChunk(type: VfsBlockType, chunk: VfsChunkInfo): FileHandle {
        return FS.openReadOnly(vfsRoot.resolve(type.hash()).resolve(chunk.fileName))
    }

    private fun openVfsFileSource(chunkHandle: FileHandle, file: VfsFileInfo): BufferedSource {
        return if (file.useEncrypt) {
            val cipher = Cipher.getInstance("ChaCha20")
            val key = SecretKeySpec(chachaKey, "ChaCha20")
            val nonce = Buffer()
                .writeIntLe(VFS_PROTO_VERSION)
                .writeLongLe(file.ivSeed)
                .readByteArray()

            cipher.init(Cipher.DECRYPT_MODE, key, ChaCha20ParameterSpec(nonce, 1))
            CipherSource(chunkHandle.source(file.offset).buffer(), cipher).buffer()
        } else {
            chunkHandle.source(file.offset).buffer()
        }
    }

    private fun VfsBlockType.filePath(): Path {
        val hash = hash()
        return vfsRoot.resolve(hash).resolve("$hash.blc")
    }

    private fun VfsBlockType.hash(): String {
        return hashCache.computeIfAbsent(storageName) {
            XxHash3.vfsBlockHash(it, hashKey).uppercase()
        }
    }

    private fun <T> List<T>.limit(max: Int?): List<T> {
        return if (max == null) this else take(max)
    }

    companion object {
        const val VFS_DIR = "VFS"
        const val VFS_PROTO_VERSION = 3
        private const val CLASS_ID_ASSET_BUNDLE = 142
    }
}
