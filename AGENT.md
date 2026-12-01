# AGENT.md — 项目上下文

> 更新时间：2026-12-02 23:03 +08:00
> 仓库：`U:\WorkSpace\code\endfield-dumper`
> 参考项目：`U:\WorkSpace\code\EndfieldStudio`

## 1. 项目定位

这是一个 Kotlin/JVM 的《明日方舟：终末地》VFS 解析工具，目标是对齐 `EndfieldStudio` 的 C# 解析行为。

最终目标：

1. 解析 VFS 容器和 bundle。
2. 先读出文件头/元数据，提供筛选依据。
3. 先按文件名筛选文件。
4. 再按 container（文件路径）筛选。
5. 后续再考虑导出或其他处理。

当前阶段只关注“能正确读出元数据并筛选”，不追求完整资源导出。

## 2. 技术栈与构建

- 语言：Kotlin 2.4.20
- 构建：Gradle 9.9.2
- JVM：26
- 文件 I/O：Okio 3.16.4
- 测试：JUnit Platform + `kotlin("test")`
- 额外依赖：Log4j、Disruptor、UnityKt

构建文件：

- `build.gradle.kts`
- `gradle/libs.versions.toml`
- `settings.gradle.kts`

注意：

- Gradle wrapper 可能尝试联网下载；网络受限时优先使用 IDEA MCP 的 `build_project` 和已配置的运行项。
- IDEA 中已有的运行项包括 `VFSBlockParserTest.testBundle`、`VFSBlockParserTest.testChk` 等。

## 3. 当前实现状态

### 3.1 已完成

- `VFSBlockParser.kt`
  - `.blc` 文件解析。
  - 12 字节 nonce + ChaCha20 解密。
  - CRC32 校验。
  - block header、chunk、file 字段读取。
  - block 类型和 file tag 模型。
- `vfs-types.kt`
  - `VfsBlockType`：block 类型和存储目录名。
  - `VfsBlockHeader`、`VfsChunkInfo`、`VfsFileInfo`、`VfsBlockInfo`。
- `EndfieldVfsHash.kt`
  - VFS block 名称哈希。
- `BundleFileParser.kt`
  - `.ab` header 校验和字段反混淆。
  - block 索引解析。
  - directory 节点解析。
  - 已用 `ae1ded36f18732a24811aca5.ab` 验证：1 个 block，节点 `CAB-3c9088950273806c0870e8a94803ebb8`。
- `bundle-file.kt`
  - `Header`、`BlockInfo`、`Node`、`ArchiveFlag`、`BlockFlag`。
  - `BlockFlag` 使用位掩码语义，支持 LZ4Inv、Streamed、0x80 保护块。
- `BundleFileParser.parse`
  - 统一入口，支持 header、blocks info、block、directory 解析。
  - blocks info 支持 `VFSAES` + 普通 LZ4。
- `VfsBundleReader.kt`
  - 按 directory node 读取 VFS 解压逻辑流。
  - 未加密文件先定位起始 block 的物理 offset，再 `FileHandle.source(offset)`；
    加密文件从 VFS 文件起点顺序读取。
  - 数据 block 支持原样、`VFSAES + LZ4Inv`、0x80 保护块零填充。
- `SerializedFileParser.kt`
  - 解析 Unity `SerializedFile` header、metadata、types、objects、externals。
  - 定位 `AssetBundle` 对象并读取 `m_Container`。
- `VfsLoader.kt`
  - `load()` 为总入口：缓存 `.blc`、打开 chunk、按 block 主序扫描 `Bundle` container。
  - 每个需要解压的 block 只解压一次，按交集分发给多个 CAB。
  - 输出 container -> CAB / PathID / preload 信息。
- `VfAes.kt`、`Lz4.kt`、`Lz4Inv.kt`
  - VFS 解密与解压实现。

### 3.2 未完成

- `VfsLoader.load()` 已承担 `.blc` 加载、chunk 打开、bundle 元数据解析和
  `Bundle` container 扫描。
- `BlockInfoNeedPaddingAtStart` 的数据区对齐已接入 `VfsBundleReader.dataOffset`；
  尚未用真实 `BlocksInfoAtTheEnd` 样本回归。
- 文件名筛选、container 路径筛选、文件头筛选 API 尚未实现。
- container 索引持久化尚未实现。
- 没有 CLI/GUI 输出。

## 4. 数据流理解

### 4.1 物理层到 Container 的完整链路

`container` 不是 VFS 的 block/directory 元数据，而是位于 VFS 目录节点内部的
Unity `SerializedFile` 中，具体来自 `AssetBundle` 对象的 `m_Container` 列表。

完整链路：

```text
.chk / .blk（外层物理文件）
  -> 按 offset 切出多个 VFS bundle
  -> VFS bundle
       -> VFS Header
       -> BlocksInfo：block[0..N]
       -> Directory：Node[0..M]
            path   = "CAB-xxxxxxxxxxxxxxxx"
            offset = 解压后逻辑流中的偏移
            size   = CAB 字节数
  -> 解压 block 并拼接为逻辑流
  -> 按 Node.offset / Node.size 切出 CAB
  -> CAB = Unity SerializedFile
       -> SerializedFile Header + Metadata
       -> Object 表 { pathID, typeID, byteStart, byteSize }
       -> 对象数据
            -> AssetBundle 对象
                 -> m_PreloadTable
                 -> m_Container
                      container 字符串
                        -> AssetInfo { preloadIndex, preloadSize, PPtr }
                        -> PPtr { fileID, pathID }
  -> 解析 PPtr
       fileID == 0：当前 CAB
       fileID > 0 ：externals[fileID - 1] 对应的其他 CAB
  -> 目标对象所在的 CAB + PathID
  -> ObjectInfo.byteStart / byteSize
  -> 映射回 VFS 逻辑流
  -> 映射到覆盖该区间的 VFS block
```

因此要严格区分以下三层：

| 概念 | 来源 | 含义 |
| --- | --- | --- |
| CAB 节点名 | VFS Directory `Node.path` | bundle 内部条目名，如 `CAB-...` |
| Container | CAB 内 `AssetBundle.m_Container` | 游戏资源路径/容器名 |
| 物理位置 | `.chk/.blk` + VFS bundle offset + block 表 | 数据实际所在位置 |

注意：

1. `AssetMap.AssetEntry.Offset` 表示 VFS bundle 在外层文件中的偏移，不是 CAB 或对象的字节偏移。
2. `AssetMap` 目前是资源搜索索引，不是随机读取索引；它没有直接记录 CAB 节点、对象区间和 block 区间。
3. 一个 container 可能对应多个 PPtr，也可能跨当前 CAB 和 external CAB。
4. `SerializedFile` 文件头本身不包含 `m_Container`，必须读 metadata 和 AssetBundle 对象数据。
5. `.resS` / `.resource` 节点是资源流，不是 `SerializedFile`，扫描 CAB 元数据时必须跳过。

### 4.2 两阶段索引设计

当前阶段主要实现阶段一，阶段二的按需解压暂不实现。

**阶段一：建立索引**

```text
1. 扫描 .chk/.blk，定位 VFS bundle。
2. 读取 VFS Header + BlocksInfo + Directory。
3. 按 block 分组 CAB 起始逻辑偏移。
4. 每个 block 只解压一次，批量解析其中的 CAB 元数据。
5. 读取 SerializedFile Header + Metadata + Object 表。
6. 定位 AssetBundle 对象，读取其 m_PreloadTable / m_Container。
7. 解析 PPtr 和 externals，得到 container -> 一组 (CAB, PathID)。
8. 记录 CAB 节点、对象区间和覆盖的 block 区间。
9. 持久化索引，供筛选查询使用。
```

索引至少需要保存：

```text
sourceFile           外层 .chk/.blk 路径
vfsOffset            VFS bundle 在 sourceFile 中的偏移
cabName              CAB 节点名
cabNodeOffset        CAB 在 VFS 解压逻辑流中的偏移
cabSize              CAB 大小
container            AssetBundle.m_Container 的 key
pathID               SerializedFile 内对象 ID
cabNameOfObject      目标对象所在 CAB
objectOffset         对象在目标 CAB 内的 byteStart
objectSize           对象字节数
blockIds             覆盖目标区间的 VFS block
```

**阶段二：按需读取（暂缓）**

在索引可用后，才实现：

```text
container 查询
  -> 得到 CAB / 对象区间 / block 区间
  -> 只解压覆盖目标区间的 block
  -> 输出 CAB 原始字节或对象内容
```

阶段二需要处理 LZ4Inv 整块解压、block 缓存、跨块对象和 0x80 保护块。
当前不实现阶段二，也不以全量解压作为默认读取路径。

### 4.3 索引构建注意点

1. 以 block 为主序扫描，避免按 CAB 逐个随机读取导致重复解压。
2. 一个 block 解压后可能包含多个 CAB 的元数据，应批量解析。
3. 如果 CAB 元数据分散在所有 block 中，索引构建的解压成本可能接近全量解压；但仍可避免全量 CAB 写盘和全量对象解析。
4. 索引应设计为可持久化、可增量更新，并用构建版本/源文件 mtime 失效。

### 4.4 `.blc` 解析

入口：`VFSBlockParser.parse(path, verifyCrc)`

处理：

1. 读取前 12 字节作为 nonce。
2. 剩余数据用 ChaCha20 解密。
3. 可选校验 CRC32。
4. 解析 block header。
5. 解析 chunk 和 file 条目。

### 4.5 `.ab` bundle 解析

入口：`BundleFileParser.parse(fileHandle, offset)`

处理：

1. 校验 header 前 8 字节。
2. 解析 header 字段并反混淆。
3. 根据 flags/encFlag 定位 blocks info。
4. 解析 block 索引。
5. 解析 directory 节点。

`BundleFileParser` 只解析元数据，不读取 block 数据区；数据区由 `VfsBundleReader` 读取。

### 4.6 实际 `7064D8E2` 验证

样本根目录：

```text
U:\Games\EndField\Endfield Game\Endfield_Data\StreamingAssets\VFS\7064D8E2
```

验证结果：

```text
chunk 385bf9a3913ea9346e2d40c9696e8c57.chk
  bundles = 51
  cabs = 51
  containers = 764
  errors = 0
```

单文件验证：

```text
Data/Bundles/Windows/main/ae1ded36f18732a24811aca5.ab
  CAB-3c9088950273806c0870e8a94803ebb8
  SerializedFile version = 22
  AssetBundle = 1
  container 示例 = assets/beyond/.../eny_0065_lbmob2_postmodel.prefab
```

当前扫描是“`FileHandle + offset` 流式读取 bundle 元数据 -> block 主序解压一次
-> 分发给多个 CAB -> 解析元数据”，还没有持久化索引。

## 5. 已验证样本

样本：

```text
U:\WorkSpace\endfield\output\Data\Bundles\Windows\main\ae1ded36f18732a24811aca5.ab
```

大小：

```text
17054 字节
```

解析结果：

```text
header:
  signature = UnityFS
  version = 6
  unityVersion = 5.x.x
  unityRevision = 2021.3.3f5
  size = 3815818295 (0xE370C437，按 EndfieldStudio 的 uint 截断)
  compressedBlocksInfoSize = 75
  uncompressedBlocksInfoSize = 75
  flag = 0x240
  encFlag = 8

blocks:
  compressedSize = 16926
  uncompressedSize = 53892
  flag = 5 (LZ4Inv)
  extra = 0

directory:
  path = CAB-3c9088950273806c0870e8a94803ebb8
  flags = 4
  offset = 0
  size = 53892
```

布局：

```text
blocks info offset = 48
blocks info size   = 75
data offset        = 48 + align16(75) = 128
data size          = 16926
end                = 128 + 16926 = 17054
```

## 6. 关键文件说明

| 文件 | 作用 |
| --- | --- |
| `BundleFileParser.kt` | `.ab` header、block、directory 解析 |
| `bundle-file.kt` | bundle 数据模型 |
| `VFSBlockParser.kt` | `.blc` 解密和元数据解析 |
| `vfs-file.kt` | VFS block/chunk/file 模型 |
| `EndfieldVfsHash.kt` | VFS block 哈希 |
| `CryptUtils.kt` | 目前只有 ChaCha20 |
| `EndfieldKeys.kt` | key 和 secret |
| `VfsLoader.kt` | `load()` 总入口：`.blc`、chunk、bundle、container 扫描 |
| `VfsBundleReader.kt` | 按 directory node 流式解压 CAB 数据（`FileHandle` + offset） |
| `SerializedFileParser.kt` | SerializedFile 元数据、AssetBundle、Container（`Buffer` 主入口） |
| `serialized-file.kt` | SerializedFile / AssetBundle DTO |
| `vfs-container-file.kt` | Container 扫描结果和错误 DTO |
| `VfAes.kt` | VFS AES 解密 |
| `Lz4.kt` | blocks info 普通 LZ4 解压 |
| `Lz4Inv.kt` | VFS block LZ4Inv 解压 |
| `VFSBlockParserTest.kt` | `.blc` / `.ab` 验证测试 |

## 7. EndfieldStudio 对照重点

| C# 文件 | 作用 | 对应 Kotlin |
| --- | --- | --- |
| `AnimeStudio\VFSFile.cs` | VFS 主流程 | 待实现到 `VfsLoader` |
| `AnimeStudio\Crypto\VFSUtils.cs` | header/block/directory 反混淆、VFSAES | `BundleFileParser` 部分已对齐 |
| `AnimeStudio\BundleFile.cs` | 普通 bundle 流程 | `BundleFileParser` |
| `AnimeStudio\EndianBinaryReader.cs` | endian 语义 | Okio Buffer 读取 |
| `AnimeStudio\LZ4\LZ4Inv.cs` | VFS block 解压 | `Lz4Inv.kt` |
| `AnimeStudio\AssetsManager.cs` | VFS 文件发现/加载 | `VfsLoader` 部分借鉴 |

## 8. 重要结论

1. `verifyHeader` 已经消费前 8 字节，解析 header 时不能再 `skip(8)`。
2. VFS block/directory 的 16-bit/32-bit 拼接必须和 C# 的大端语义一致。
3. `BlockFlag` 是位掩码，不能按精确枚举匹配。
4. 样本 `.ab` 的 blocks info 当前是未压缩（flags 低 6 位为 0），但数据 block 是 `LZ4Inv`。
5. 该样本有 `BlockInfoNeedPaddingAtStart`，数据区不是紧跟 blocks info，而是对齐到 128。
6. `container` 来自 CAB 内 `AssetBundle.m_Container`，不能从 VFS block 头或 directory 直接读取。
7. `Node.offset` 是解压后逻辑流偏移，不是外层 `.chk/.blk` 的物理偏移。
8. 索引建立优先按 block 扫描；阶段二按需解压暂不实现。

