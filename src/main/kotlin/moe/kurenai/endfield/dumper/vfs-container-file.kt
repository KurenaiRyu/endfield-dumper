package moe.kurenai.endfield.dumper

data class VfsContainerEntry(
    val chunkFile: String,
    val bundleFile: String,
    val bundleOffset: Long,
    val cabPath: String,
    val cabOffset: Long,
    val cabSize: Long,
    val containerPath: String,
    val preloadIndex: Int,
    val preloadSize: Int,
    val assetFileID: Int,
    val assetPathID: Long,
    val assetBundlePathID: Long,
    val assetBundleName: String,
)

data class VfsScanError(
    val chunkFile: String,
    val bundleFile: String?,
    val cabPath: String?,
    val message: String,
)

data class VfsContainerScanResult(
    val entries: List<VfsContainerEntry>,
    val errors: List<VfsScanError>,
    val chunksScanned: Int,
    val bundlesScanned: Int,
    val cabsScanned: Int,
)
