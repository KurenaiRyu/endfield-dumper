package moe.kurenai.endfield.dumper

import moe.kurenai.endfield.dumper.util.EndfieldKeys
import moe.kurenai.endfield.dumper.util.OkioUtils.FS
import okio.CipherSource
import okio.Path.Companion.toPath
import okio.buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import javax.crypto.Cipher
import javax.crypto.spec.ChaCha20ParameterSpec
import javax.crypto.spec.SecretKeySpec

class VFSBlockParserTest {

    @Test
    fun testChk() {
        val info = FS.openReadOnly("U:\\Games\\EndField\\Endfield Game\\Endfield_Data\\StreamingAssets\\VFS\\7064D8E2\\7064D8E2.blc".toPath()).use {
            VFSBlockParser.parse(it, true)
        }
        val chunk = info.chunks.find { it.fileName.equals("CC91C176CF4167300C50D5801573869A.chk", true) }!!
        println("chunk files=${chunk.files.size}")
        val file = chunk.files.first()
        assertEquals("Data/Bundles/Windows/main/ae1ded36f18732a24811aca5.ab", file.fileName)

        FS.openReadOnly("U:\\Games\\EndField\\Endfield Game\\Endfield_Data\\StreamingAssets\\VFS\\7064D8E2\\${chunk.fileName}".toPath()).use { handle ->
            val bundle = BundleFileParser.parse(handle, file.offset)
            assertEquals(75U, bundle.header.compressedBlocksInfoSize)
            assertEquals(1, bundle.blocks.size)
            assertEquals(1, bundle.directory.size)
            assertEquals("CAB-3c9088950273806c0870e8a94803ebb8", bundle.directory.single().path)

            val cab = VfsBundleReader.readNode(handle, file.offset, bundle, bundle.directory.first())
            val serialized = SerializedFileParser.parse(cab)
            assertEquals(22, serialized.version)
            assertEquals(53892L, serialized.fileSize)
            val bundles = serialized.objects
                .filter { it.classID == 142 }
                .map { SerializedFileParser.readAssetBundle(cab, serialized, it) }
            assertEquals(1, bundles.size)
            assertEquals("main/ae1ded36f18732a24811aca5.ab", bundles.single().name)
            assertTrue(bundles.single().containers.any {
                it.path == "assets/beyond/dynamicassets/gameplay/actors/postmodels/enemies/eny_0065_lbmob2_postmodel.prefab"
            })
        }
    }

    @Test
    fun testBundleContainers() {
        val loader = VfsLoader(
            streamingAssetsPath = "U:\\Games\\EndField\\Endfield Game\\Endfield_Data\\StreamingAssets".toPath(),
            maxChunks = 1,
        )
        val result = loader.load()
        println(
            "chunks=${result.chunksScanned} bundles=${result.bundlesScanned} " +
                "cabs=${result.cabsScanned} containers=${result.entries.size} errors=${result.errors.size}",
        )
        result.errors.take(5).forEach { println(it) }
        assertFalse(result.entries.isEmpty())
        assertTrue(result.entries.any { it.containerPath.startsWith("assets/") })
    }

    @Test
    fun testBundle() {

//        val cipher = Cipher.getInstance("ChaCha20")
//        val key = SecretKeySpec(EndfieldKeys.chachaKey, "ChaCha20")
//        cipher.init(Cipher.DECRYPT_MODE, key, ChaCha20ParameterSpec(info.nonce.toByteArray(), 1))

        FS.openReadOnly("U:\\WorkSpace\\endfield\\output\\Data\\Bundles\\Windows\\main\\ae1ded36f18732a24811aca5.ab".toPath()).use { handler ->
            val bundleFile = BundleFileParser.parse(handler)

            assertEquals(75U, bundleFile.header.compressedBlocksInfoSize)
            assertEquals(75U, bundleFile.header.uncompressedBlocksInfoSize)
            assertEquals(0x240U, bundleFile.header.flag.value)

            assertEquals(1, bundleFile.blocks.size)
            assertEquals(5, bundleFile.blocks.single().flag.value.toInt())
            assertEquals(16926U, bundleFile.blocks.single().compressedSize)
            assertEquals(53892U, bundleFile.blocks.single().uncompressedSize)

            assertEquals(1, bundleFile.directory.size)
            val node = bundleFile.directory.single()
            assertEquals("CAB-3c9088950273806c0870e8a94803ebb8", node.path)
            assertEquals(0L, node.offset)
            assertEquals(53892L, node.size)

            println(bundleFile)
        }
    }

}
