# AGENTS.md

> 适用范围：整个仓库。
> 最后更新：2026-12-02 23:03 +08:00

## 1. 项目目标

本项目用 Kotlin 仿照 `EndfieldStudio` 的解析方式读取《明日方舟：终末地》的 VFS 数据：

1. 解析 VFS 索引、block、chunk、file 等元数据。
2. 先读出各种文件的头部信息，用于筛选。
3. 支持按文件名筛选文件，再按 container（文件路径）筛选。
4. 当前阶段重点是“解析 + 筛选”，不是完整导出、预览或渲染。

## 2. 每次任务开始必须阅读

按以下顺序阅读，不要跳过项目上下文：

1. `AGENTS.md`：本文件，工作规则。
2. `AGENT.md`：项目上下文、当前实现状态、关键文件说明。
3. `CONVENTIONS.md`：IO、字节处理、DTO 放置和文件组织硬约束。
4. `PLAN.md`：当前计划、完成情况、下一步。
5. `DISCUSSION.md`：已经讨论过的分歧、结论和决策记录。
6. 与任务相关的 Kotlin 源码。
7. 与任务相关的 `EndfieldStudio` C# 对照实现。

如果 `PLAN.md` 与当前代码状态不一致，以代码和验证结果为准，并更新 `PLAN.md`。

## 3. 源码阅读地图

### 3.1 Kotlin 主实现

- `src/main/kotlin/moe/kurenai/endfield/dumper/VFSBlockParser.kt`
  - 解析 `.blc` 块索引：12 字节 nonce、ChaCha20 解密、CRC、block/chunk/file 元数据。
- `src/main/kotlin/moe/kurenai/endfield/dumper/vfs-file.kt`
  - VFS 领域模型：block 类型、block header、chunk、file、tag。
- `src/main/kotlin/moe/kurenai/endfield/dumper/BundleFileParser.kt`
  - 解析 `.ab` bundle：header 校验、header 字段反混淆、block 索引、directory 节点。
- `src/main/kotlin/moe/kurenai/endfield/dumper/bundle-file.kt`
  - Bundle 数据结构：`Header`、`BlockInfo`、`Node`、`ArchiveFlag`、`BlockFlag`。
- `src/main/kotlin/moe/kurenai/endfield/dumper/VfsBundleReader.kt`
  - 从 `FileHandle + offset` 流式读取 bundle，按 VFS directory node 输出 CAB `Buffer`；
    只解压与目标区间相交的数据 block。
- `src/main/kotlin/moe/kurenai/endfield/dumper/SerializedFileParser.kt`
  - 以 `Buffer` 为主入口解析 Unity `SerializedFile` header、metadata、types、objects、externals；
    定位 `ClassID=142` 的 `AssetBundle` 并读取 `m_Container`。
- `src/main/kotlin/moe/kurenai/endfield/dumper/serialized-file.kt`
  - `SerializedFile` / `AssetBundle` 纯 DTO。
- `src/main/kotlin/moe/kurenai/endfield/dumper/vfs-container-file.kt`
  - Container 扫描结果和错误 DTO。
- `src/main/kotlin/moe/kurenai/endfield/dumper/VfsLoader.kt`
  - `load()` 为总入口：缓存 `.blc`、打开 chunk、扫描 `Bundle` container、
    按 block 主序每个 block 只解压一次，输出 container → CAB/PathID；
    同时保留单 bundle 读取入口。
- `src/main/kotlin/moe/kurenai/endfield/dumper/LittleEndianCursor.kt`
  - 带边界检查的小端读取游标。
- `src/main/kotlin/moe/kurenai/endfield/dumper/util/CryptUtils.kt`
  - 当前只有 ChaCha20 解密。
- `src/main/kotlin/moe/kurenai/endfield/dumper/util/VfAes.kt`
  - VFS `VFSAES` 解密，blocks info 和数据 block 共用。
- `src/main/kotlin/moe/kurenai/endfield/dumper/util/Lz4.kt`
  - blocks info 的普通 LZ4 解压。
- `src/main/kotlin/moe/kurenai/endfield/dumper/util/Lz4Inv.kt`
  - VFS 数据 block 的 `LZ4Inv` 解压。
- `src/main/kotlin/moe/kurenai/endfield/dumper/util/EndfieldKeys.kt`
  - ChaCha20 key、XXTEA key、Unity hash secret。
- `src/main/kotlin/moe/kurenai/endfield/dumper/util/EndfieldVfsHash.kt`
  - VFS block name hash（XXH3 风格实现）。
- `src/main/kotlin/moe/kurenai/endfield/dumper/util/XxHash3.kt`
  - XXH3 移植，用于 VFS block 名称哈希。
- `src/main/kotlin/moe/kurenai/endfield/dumper/util/XxTea.kt`
  - XXTEA 移植，备用解密实现。
- `src/test/kotlin/moe/kurenai/endfield/dumper/VFSBlockParserTest.kt`
  - `.blc`、`.ab`、真实 `7064D8E2` chunk、container 扫描验证入口。

### 3.2 EndfieldStudio 对照实现

项目根目录：

- `U:\WorkSpace\code\EndfieldStudio`

优先阅读以下文件：

- `AnimeStudio\VFSFile.cs`
  - VFS 文件主流程：header、blocks info、directory、read blocks、read files。
- `AnimeStudio\Crypto\VFSUtils.cs`
  - VFS header 校验、header 反混淆、block/directory 反混淆、`VFSAES`、block 解密。
- `AnimeStudio\BundleFile.cs`
  - 普通 UnityFS bundle 流程，用于对照 `BundleFileParser.kt`。
- `AnimeStudio\FileReader.cs`
  - 文件读取器和 endian 处理。
- `AnimeStudio\EndianBinaryReader.cs`
  - 大端/小端读取语义。
- `AnimeStudio\LZ4\LZ4.cs`
  - 普通 LZ4。
- `AnimeStudio\LZ4\LZ4Inv.cs`
  - VFS block 使用的 LZ4Inv。
- `AnimeStudio\AssetsManager.cs`
  - VFS 文件发现、block 目录和加载入口。
- `AnimeStudio\GameManager.cs`
  - 游戏类型判定和整体加载流程。

## 4. 工作方式

1. 先读上下文，再动代码。
2. 修改前明确任务范围，不要顺手实现无关功能。
3. 解析逻辑以 `EndfieldStudio` 为参考，但必须确认字节序、偏移、字段宽度和掩码语义，不能只按变量名照抄。
4. 优先使用 IDE MCP：
   - IDEA MCP：Kotlin 项目 `U:\WorkSpace\code\endfield-dumper`，用于读文件、看符号、`build_project`、运行测试。
   - Rider MCP：C# 项目 `U:\WorkSpace\code\EndfieldStudio`，用于查看 `VFSUtils`、`VFSFile` 等对照实现。
5. 每次解析行为变化都要用真实样本验证。
6. 任务结束后更新 `PLAN.md` 的状态。
7. 出现方案分歧、取舍或“某段代码到底有没有问题”的讨论，记录到 `DISCUSSION.md`，必须带时间。
8. 不要自行 `git commit`、创建分支或撤销用户已有改动，除非用户明确要求。
9. 新增/修改代码必须遵守 `CONVENTIONS.md`；IO 优先 Okio，DTO 不与逻辑类同文件。

## 5. 验证协议

### 5.1 Bundle 元数据验证

样本：

```text
U:\WorkSpace\endfield\output\Data\Bundles\Windows\main\ae1ded36f18732a24811aca5.ab
```

期望：

- header 校验通过。
- `compressedBlocksInfoSize = 75`。
- `uncompressedBlocksInfoSize = 75`。
- `flag = 0x240`。
- `encFlag = 8`。
- blocks 数量 `1`。
- block flags `5`（LZ4Inv）。
- `compressedSize = 16926`。
- `uncompressedSize = 53892`。
- directory 数量 `1`。
- 节点路径 `CAB-3c9088950273806c0870e8a94803ebb8`。
- 节点 offset `0`，size `53892`。
- 数据区从 `128` 开始：`48 + align16(75)`。
- `128 + 16926 = 17054`，等于文件大小。

验证命令/入口：

- IDEA MCP `build_project`。
- IDEA MCP 运行 `VFSBlockParserTest.testBundle`。
- 检查 `build/test-results/test/TEST-moe.kurenai.endfield.dumper.VFSBlockParserTest.xml`。

### 5.2 解析不变量

- header 校验读取前 8 字节后，不要再次 `skip(8)`。
- `BlockInfo` 字段按大端读取。
- block flags 是位掩码，不是精确枚举值。
- `extra` 仅在 `flags & 0x80 != 0` 时读取，且按大端读取。
- directory 节点名需要按位置异或：`byte[i] ^ ((i ^ 0x97) & 0xFF)`。
- 不要用“看起来像”的字段猜测替代 `EndfieldStudio` 的明确常量。
- `container` 不在 VFS block/directory 头中，必须解析 CAB 内 `SerializedFile` 的 `AssetBundle.m_Container`。
- `Node.offset` 是解压后逻辑流偏移，不是外层 `.chk/.blk` 的物理偏移。

### 5.3 真实 VFS Bundle 验证

样本根目录：

```text
U:\Games\EndField\Endfield Game\Endfield_Data\StreamingAssets\VFS\7064D8E2
```

入口：

- `VFSBlockParserTest.testChk`：解析 `.blc`，定位
  `Data/Bundles/Windows/main/ae1ded36f18732a24811aca5.ab`，解压 CAB 并提取 AssetBundle。
- `VFSBlockParserTest.testBundleContainers`：扫描 1 个真实 chunk 的 Bundle block。

期望：

- `testChk`：chunk 文件数 `104`，SerializedFile version `22`，`fileSize = 53892`。
- `testBundleContainers`：`chunks=1`、`bundles=51`、`cabs=51`、`containers=764`、`errors=0`。
- `VFSBlockParserTest` 总体：`tests=3`、`failures=0`、`errors=0`。

注意：

- 当前只支持 `VfsBlockType.Bundle`。
- 当前扫描已按 block 主序：每个需要解压的 block 只解压一次，再分发给多个 CAB；
  尚未做持久化索引。

## 6. 当前阶段约束

- 当前任务方向是 VFS 解析和筛选基础能力。
- 不要主动实现导出、Unity 对象反序列化、资源预览。
- 没有真实样本和对照结论时，不要把推测写死为规则。
- 文档中的“已完成”必须有代码或测试证据。

## 7. 文档维护

- `AGENT.md`：项目上下文和关键结论。
- `PLAN.md`：计划清单和状态。
- `DISCUSSION.md`：分歧、取舍、结论，带时间。
- `CONVENTIONS.md`：编码与文件组织硬约束。
- `README.md`：稳定的外部说明和 block 类型表。

