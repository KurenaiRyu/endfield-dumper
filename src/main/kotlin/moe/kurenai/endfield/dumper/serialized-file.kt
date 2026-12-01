package moe.kurenai.endfield.dumper

data class SerializedFileInfo(
    val metadataSize: UInt,
    val fileSize: Long,
    val version: Int,
    val dataOffset: Long,
    val littleEndian: Boolean,
    val unityVersion: String,
    val targetPlatform: Int,
    val types: List<SerializedTypeInfo>,
    val objects: List<SerializedObjectInfo>,
    val externals: List<String>,
)

data class SerializedTypeInfo(
    val classID: Int,
)

data class SerializedObjectInfo(
    val pathID: Long,
    val byteStart: Long,
    val byteSize: Int,
    val typeID: Int,
    val classID: Int,
)


data class AssetBundleInfo(
    val objectPathID: Long,
    val name: String,
    val preloads: List<AssetBundlePptr>,
    val containers: List<AssetBundleContainer>,
) {

    data class AssetBundlePptr(
        val fileID: Int,
        val pathID: Long,
    )

    data class AssetBundleContainer(
        val path: String,
        val preloadIndex: Int,
        val preloadSize: Int,
        val asset: AssetBundlePptr,
    )
}
