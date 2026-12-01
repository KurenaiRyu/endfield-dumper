# PLAN.md — 计划清单

> 最后更新：2026-12-02 23:03 +08:00
> 说明：本文件是计划与状态看板。完成一项就更新状态和证据，不要只在对话里说完成。

## 当前阶段

当前阶段：**阶段一：VFS/CAB/Container 索引建立**。

本轮范围：已完成 `Bundle` 类型 VFS block 的 CAB/SerializedFile/Container 解析代码；
本轮同时补齐文档状态。未做持久化、CLI、全量导出和 block 主序批量扫描。

### 两阶段设计

#### 阶段一：建立索引（当前重点）

目标：只读取解析所需的元数据，建立可持久化的 container 索引，不导出全量 CAB。

```text
.chk/.blk
  -> VFS bundle
  -> VFS Header + BlocksInfo + Directory
  -> CAB 列表与逻辑偏移
  -> 按 block 分组并批量解析 CAB 元数据
  -> SerializedFile Header + Metadata + Object 表
  -> AssetBundle.m_Container
  -> PPtr { fileID, pathID }
  -> container -> (CAB, PathID) 映射
  -> 记录 CAB/对象区间和覆盖的 block
  -> 持久化索引
```

阶段一验收重点：

- 能列出 container 及其对应 CAB/PathID。
- 能记录外层文件、VFS bundle offset、CAB 节点偏移和 block 区间。
- 不要求解出完整 CAB 或对象内容。
- 扫描策略以 block 为主序，避免按 CAB 重复解压同一 block。

#### 阶段二：按需读取与导出（暂缓）

目标：根据索引只解压目标区间，输出 CAB 原始字节或对象内容。

暂不实现：

- block 级懒加载缓存。
- LZ4Inv 按需整块解压。
- 跨块对象拼接。
- 0x80 保护块处理。
- 完整资源导出。

当前只规划接口边界，不进入实现。

## 计划清单

### P0 文档与上下文

- [x] P0.1 增加 `AGENTS.md`，定义 Agent 工作方式和必读文件。
  - 状态：已完成。
  - 证据：仓库根目录 `AGENTS.md`。
  - 时间：2026-12-01 18:25 +08:00。
- [x] P0.2 增加 `AGENT.md`，记录项目上下文和当前实现状态。
  - 状态：已完成。
  - 证据：仓库根目录 `AGENT.md`。
  - 时间：2026-12-01 18:25 +08:00。
- [x] P0.3 增加 `PLAN.md`，维护计划清单和进度。
  - 状态：已完成。
  - 证据：本文件。
  - 时间：2026-12-01 18:25 +08:00。
- [x] P0.4 增加 `DISCUSSION.md`，记录分歧和结论。
  - 状态：已完成。
  - 证据：仓库根目录 `DISCUSSION.md`。
  - 时间：2026-12-01 18:25 +08:00。
- [x] P0.5 增加 `CONVENTIONS.md`，约束 Okio IO/字节处理与 DTO 文件组织。
  - 状态：已完成。
  - 证据：仓库根目录 `CONVENTIONS.md`；新增 `vfs-container-file.kt`，
    `SerializedFileParser`、`VfsBundleReader`、`VfsContainerScanner` 已改用
    `Buffer` / `ByteString`；`SerializedFileParser.Cursor` 已删除，改为直接调用 `Buffer`。
  - 时间：2026-12-02 19:45 +08:00。

### P1 VFS 索引与元数据

- [x] P1.1 `.blc` 12 字节 nonce + ChaCha20 解密。
  - 状态：已有实现，待用更多真实 `.blc` 样本回归。
  - 代码：`VFSBlockParser.kt`。
- [x] P1.2 CRC32 校验。
  - 状态：已有实现。
  - 代码：`VFSBlockParser.kt`。
- [x] P1.3 block header / chunk / file 元数据模型。
  - 状态：已有实现。
  - 代码：`vfs-types.kt`。
- [x] P1.4 block 名称 hash。
  - 状态：已有实现。
  - 代码：`EndfieldVfsHash.kt`。
- [ ] P1.5 用真实 `.blc` 与 `EndfieldStudio` 做字段级对照。
  - 状态：待开始。
  - 验收：同一 `.blc` 的 chunk 数、文件数、offset、length、blockType、tag 一致。

### P2 Bundle 容器元数据

- [x] P2.1 `.ab` header 校验。
  - 状态：完成。
  - 证据：`ae1ded36f18732a24811aca5.ab` 校验通过。
- [x] P2.2 header 字段反混淆。
  - 状态：完成。
  - 证据：`cbs=75`、`ubs=75`、`flag=0x240`、`encFlag=8`。
- [x] P2.3 block 索引解析。
  - 状态：完成。
  - 证据：1 个 block，flags `5`，`16926/53892`。
- [x] P2.4 directory 节点解析。
  - 状态：完成。
  - 证据：节点 `CAB-3c9088950273806c0870e8a94803ebb8`，offset `0`，size `53892`。
- [x] P2.5 `BlockFlag` 位掩码语义。
  - 状态：完成。
  - 证据：`BlockFlag(value=5)` 可正常解析。
- [ ] P2.6 `BlocksInfoAtTheEnd` / `BlockInfoNeedPaddingAtStart` 完整数据区偏移。
  - 状态：部分完成。
  - 已完成：`BundleFileParser` 按 header 计算 blocks info 位置；`VfsBundleReader.dataOffset`
    支持 `BlockInfoNeedPaddingAtStart` 的 16 字节对齐。
  - 未完成：还没有用真实 `BlocksInfoAtTheEnd` 样本做回归。
- [x] P2.7 blocks info 的 `VFSAES` 解密 + LZ4 解压。
  - 状态：完成。
  - 代码：`BundleFileParser.readBlocksInfo`、`util/VfAes.kt`、`util/Lz4.kt`。
  - 证据：真实 `.ab` blocks info `75/75` 解析成功；`testChk`、`testBundle` 通过。
- [x] P2.8 block 数据区 `VFSAES` + `LZ4Inv` 解码。
  - 状态：完成。
  - 代码：`VfsBundleReader.decodeBlock`、`util/Lz4Inv.kt`。
  - 证据：`ae1ded36f18732a24811aca5.ab` 解出 `53892` 字节 CAB；
    `SerializedFile` v22 解析成功。
- [ ] P2.9 0x80 保护块处理。
  - 状态：部分完成。
  - 已完成：`VfsBundleReader` 对 `BlockFlag.protected` 按 `uncompressedSize`
    生成零填充块，与当前 EndfieldStudio 样本路径一致。
  - 未完成：没有真实 0x80 保护块样本验证内部数据结构。

### P3 筛选能力

- [ ] P3.1 先按文件名筛选。
  - 状态：未开始。
  - 说明：先读取各文件头/元数据，拿到文件名后再筛选。
- [ ] P3.2 再按 container（文件路径）筛选。
  - 状态：未开始。
  - 说明：container 来自 CAB 内 `AssetBundle.m_Container`，不是 VFS file/directory 元数据。
- [ ] P3.3 提供统一的筛选结果模型。
  - 状态：未开始。
  - 目标：能输出“文件名 -> 所属 container/block/chunk/offset/length”。
- [ ] P3.4 增加筛选测试。
  - 状态：未开始。
  - 验收：给定文件名/路径条件，结果稳定且可重复。

### P4 加载入口与集成

- [ ] P4.1 扩展 `VfsLoader` 为完整加载入口。
  - 状态：基本完成。
  - 已有：block 目录发现、`.blc` 解析、chunk 定位、bundle header/blocks/directory 解析；
    blocks info 解密/解压；`VfsBundleReader` 按节点读取数据 block；
    `VfsLoader.load()` 扫描 Bundle block 并输出 container。
  - 未完成：block 主序批量扫描、container 索引持久化。
- [ ] P4.2 设计读取“文件头信息”的 API。
  - 状态：未开始。
  - 内容：先返回 header/metadata，不立即解出完整资源。
- [ ] P4.3 增加 CLI 或最小可调用入口。
  - 状态：未开始。
  - 说明：等 P3 筛选模型稳定后再做。
- [ ] P4.4 用多组真实样本回归。
  - 状态：待开始。
  - 覆盖：不同 block 类型、压缩类型、是否加密、是否 at-end。

### P5 持续维护

- [ ] P5.1 每次解析行为变化后更新 `PLAN.md`。
- [ ] P5.2 每次出现方案分歧时更新 `DISCUSSION.md`，并带时间。
- [ ] P5.3 保持 `AGENT.md` 的“当前实现状态”与代码一致。

### P6 阶段一：索引建立

- [ ] P6.1 明确索引数据模型。
  - 状态：部分完成。
  - 已有：`VfsContainerEntry` 覆盖 chunk、bundle、CAB、container、PPtr、AssetBundle 名称；
    `SerializedFileInfo` 覆盖 header、types、objects、externals。
  - 未完成：block 覆盖区间和持久化 schema 仍是规划。
  - 要求：只保留筛选和后续定位所需的字段，不建通用资源模型。
- [ ] P6.2 实现 VFS 元数据枚举。
  - 状态：`Bundle` 类型已完成，其他 block 类型未开始。
  - 内容：`VfsLoader.load()` 扫描 `.blc`、chunk、file，
    读取 bundle header/blocksInfo/directory。
  - 证据：`7064D8E2` 下 `385bf9...chk` 扫描 `51` 个 bundle，`0` 错误。
- [x] P6.3 按 block 分组 CAB 起始位置。
  - 状态：完成。
  - 实现：`VfsLoader.scanBundle` 改为 block 主序；每个需要的 block 只解压一次，
    按交集区间分发给多个 CAB，完成一个就解析并释放。
  - 证据：真实单 chunk `bundles=51`、`cabs=51`、`containers=764`、`errors=0`。
  - 目的：同一 block 只解压一次，批量解析其中的 CAB 元数据。
- [x] P6.4 解析 CAB 的 SerializedFile 元数据。
  - 状态：完成。
  - 内容：header、metadata、types、externals、Object 表。
  - 代码：`SerializedFileParser.kt`。
  - 证据：`ae1ded36...ab` 解析为 SerializedFile v22，`fileSize=53892`。
  - 参考：`EndfieldStudio\AnimeStudio\SerializedFile.cs`。
- [x] P6.5 定位 AssetBundle 并提取 Container。
  - 状态：完成。
  - 内容：按 type 找到 AssetBundle 对象，解析 `m_PreloadTable`、`m_Container`。
  - 代码：`SerializedFileParser.readAssetBundle`。
  - 证据：单 CAB 提取 AssetBundle `main/ae1ded36f18732a24811aca5.ab`，container 包含
    `assets/beyond/dynamicassets/gameplay/actors/postmodels/enemies/eny_0065_lbmob2_postmodel.prefab`。
  - 参考：`EndfieldStudio\AnimeStudio\Classes\AssetBundle.cs`、`AssetsHelper.cs`。
- [x] P6.6 解析 PPtr 与 externals。
  - 状态：完成解析，尚未用于输出跨 CAB 映射。
  - 规则：`fileID == 0` 为当前 CAB；`fileID > 0` 为 `externals[fileID - 1]`。
  - 代码：`SerializedFileParser.readPptr`、`SerializedFileInfo.externals`。
- [ ] P6.7 记录 CAB/对象到 block 的映射。
  - 状态：部分完成。
  - 已有：`SerializedFileObjectInfo` 记录 `byteStart/byteSize`；
    `VfsContainerEntry` 记录 CAB 节点 `offset/size` 和 bundle 外层 offset。
  - 未完成：尚未把对象区间反算到具体 VFS block 列表并写入索引。
  - 内容：CAB 逻辑区间、对象 byteStart/byteSize、覆盖的 block 列表。
- [ ] P6.8 确定索引存储格式。
  - 状态：待定，评估见 `DISCUSSION.md`。
  - 候选：SQLite + 纯 JDBC；MessagePack/JSON 快照；自定义二进制。
  - 约束：避免 ORM 和多余查询对象；优先支持增量写入和多条件查询。
- [ ] P6.9 持久化索引并支持版本失效。
  - 状态：未开始。
  - 内容：schema/build 版本、源文件大小与 mtime、索引构建时间。
- [ ] P6.10 提供 container/文件名查询接口。
  - 状态：未开始。
  - 验收：查询结果包含 container、CAB、对象区间和 block 区间。
- [ ] P6.11 用真实样本验证索引。
  - 状态：部分完成。
  - 已有：真实 `7064D8E2` 样本验证 container → CAB/PathID；单 chunk `764` 个 container，
    `0` 错误。
  - 未完成：同一 block 不重复解压的批量索引尚未实现。
  - 验收：container 能稳定映射到 CAB/PathID；同一 block 不被重复解压。

### P7 阶段二：按需读取（暂缓）

- [ ] P7.1 block 级读取器与缓存。
  - 状态：暂缓，不在当前迭代实现。
- [ ] P7.2 按索引解压目标 block。
  - 状态：暂缓。
- [ ] P7.3 输出 CAB 原始字节。
  - 状态：暂缓。
- [ ] P7.4 输出对象内容。
  - 状态：暂缓。

## 更新记录

| 时间 | 更新内容 |
| --- | --- |
| 2026-12-02 23:03 +08:00 | `VfsLoader.scanBundle` 改为 block 主序：每个 block 解压一次，按交集分发给多个 CAB；CAB 完成即解析释放；测试 `containers=764`、`errors=0`。 |
| 2026-12-02 23:00 +08:00 | `VfsContainerScanner` 并入 `VfsLoader`，`load()` 成为扫描入口；`readNode` 未加密路径改为定位起始 block 物理 offset 后重开 `FileHandle` source；测试 `containers=764`、`errors=0`。 |
| 2026-12-02 21:41 +08:00 | `SerializedFileParser.parse` 主入口改为 `Buffer`；`VfsBundleReader.readNode` 改为 `FileHandle + offset` 流式读取并返回 `Buffer`，扫描不再整包读入 bundle；测试恢复 `containers=764`、`errors=0`。 |
| 2026-12-02 19:55 +08:00 | 删除 `SerializedFileParser.Cursor`，解析逻辑直接调用 Okio `Buffer`；`CONVENTIONS.md` 新增“禁止额外包装 Buffer 做字节读取”。 |
| 2026-12-02 19:45 +08:00 | 新增 `CONVENTIONS.md`；拆分 `vfs-container-file.kt` DTO；解析链路改用 Okio `Buffer`/`ByteString`；构建与 3 个测试通过，container `764`、`errors=0`。 |
| 2026-12-02 19:16 +08:00 | 完成 Bundle 类型 VFS block 的 blocks info、数据 block、SerializedFile、AssetBundle Container 解析；真实 `7064D8E2` 单 chunk 验证 `containers=764`、`errors=0`；更新 P2/P4/P6 状态。 |
| 2026-12-02 18:13 +08:00 | 明确两阶段设计；阶段一聚焦 container 索引建立，阶段二按需解压暂缓；补充 P6/P7 计划。 |
| 2026-12-01 18:25 +08:00 | 创建 `AGENTS.md`、`AGENT.md`、`PLAN.md`、`DISCUSSION.md`；记录当前实现状态和后续计划。 |
| 2026-12-01 17:34 +08:00 | `BundleFileParser` 元数据解析通过 `ae1ded36f18732a24811aca5.ab` 验证：1 block + `CAB-3c9088950273806c0870e8a94803ebb8` 节点。 |

