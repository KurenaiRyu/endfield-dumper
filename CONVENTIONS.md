# CONVENTIONS.md — 编码与文件组织约束

> 适用范围：整个仓库。
> 最后更新：2026-12-02 23:00 +08:00

本文件是硬约束，不是建议。新增或修改代码时必须遵守；确有必要例外时，
在 `DISCUSSION.md` 记录原因和时间。

## 1. IO 与字节处理

### 1.1 优先使用 Okio

文件和字节处理优先使用 Okio，不要优先引入 `java.io`、`java.nio` 或手写字节容器。

推荐 API：

- 文件系统：`okio.FileSystem`、`okio.Path`、`okio.FileHandle`。
- 顺序读取：`BufferedSource`、`BufferedSink`。
- 内存字节：`okio.Buffer`、`okio.ByteString`。
- 文件偏移：`FileHandle.source(offset)`，不要用 `RandomAccessFile.seek`。
- 零拷贝切片：`ByteString.substring`、`Buffer.write(source, offset, byteCount)`。
- 大小端读取：`Buffer.readInt()` / `readIntLe()`、`readLong()` / `readLongLe()`。

禁止事项：

- 新增 `java.io.FileInputStream`、`java.io.RandomAccessFile`、`java.nio.ByteBuffer`
  作为主读取路径。
- 用 `ByteArray` 在模块之间传递大块文件内容。
- 用 `copyOfRange`、手工下标拼接代替 `ByteString.substring` / `Buffer.write`。
- 用平台默认字符集；Okio 的 `readUtf8()` / `writeUtf8()` 或显式 `Charsets`。

### 1.2 ByteArray 的允许范围

`ByteArray` 只允许出现在以下边界内：

- 密码学内核：JCA `Cipher` 的 key、nonce、输入输出。
- 压缩/解压内核：LZ4、LZ4Inv、XXTEA、XXH3 等需要可变缓冲区的算法。
- 与第三方 API 交互且对方只接受 `ByteArray`。

这些内核的公开 API 仍应优先提供 Okio 重载，例如：

```kotlin
fun decompress(compressed: ByteString, uncompressedSize: Int): ByteString
```

调用方应停留在 Okio 类型上，不要在每个调用点反复 `toByteArray()` / `toByteString()`。

### 1.3 解析器边界

- 解析器入口统一接受 `ByteString` 或 `BufferedSource`。
- 保留 `ByteArray` 重载仅用于兼容测试或旧调用，内部立即转成 `ByteString`。
- 不要在解析器内部用自定义 `ByteArray` 游标做随机下标访问；直接使用 `Buffer` 的读取方法。
- 解析器必须保留边界检查，错误信息要包含字段名、偏移和期望大小。

### 1.4 不要额外包装 Buffer

禁止再建 `Cursor`、`Reader`、`ByteReader`、`BinaryReader` 之类的类来包装 Okio `Buffer`
做字节读取。解析器直接调用：

```kotlin
buffer.readInt()
buffer.readIntLe()
buffer.readLong()
buffer.readLongLe()
buffer.readShort()
buffer.readShortLe()
buffer.readByte()
buffer.readUtf8(length)
buffer.skip(count)
```

允许保留的辅助函数仅限：

- 纯 endianness 选择：`if (littleEndian) buffer.readIntLe() else buffer.readInt()`。
- 纯字符串读取：读取到 NUL、读取 aligned string。
- 纯数值校验：count 范围检查、alignment 计算。
- 不持有独立字节状态、不复制 `Buffer` 语义、不把 `Buffer` 隐藏到新的读取类里。

### 1.5 流式优先，禁止整包读入

- 读取 `.chk/.ab` 时先 `FileHandle.source(offset).buffer()`，按需要 `skip` / `read`。
- 如果能先算出目标 block 的物理 offset，优先 `FileHandle.source(newOffset)` 重新开 source；
  只有在加密流或无法计算物理 offset 时，才从更早的位置顺序 `skip`。
- 禁止为了把数据传给下一层而 `readByteString()` 整个 `.chk` 或整个 `.ab`。
- 单个 block 必须整块解压时，可以读取该 block 的压缩字节到内存；这是边界例外。
- 单个 CAB 需要解析 metadata 和随机访问对象时，允许保留该 CAB 的 `Buffer`，
  但不要同时保留整个外层 bundle。
- `SerializedFileParser.parse(buffer: Buffer)` 是主入口；内部可复制一份消费，
  避免消耗调用方仍要用于 `readAssetBundle` 的 CAB `Buffer`。

## 2. DTO 与逻辑类分离

### 2.1 基本规则

DTO（`data class`、`value class`、纯结果模型）不得和解析/扫描/加载逻辑放在同一个文件。

允许的放置位置：

1. 独立 DTO 文件：`xxx-file.kt`、`xxx-type.kt`、`xxx-types.kt`。
2. `model` package 下的独立文件。

当前仓库采用第一种，文件名使用 kebab-case：

```text
bundle-file.kt          BundleFile / Header / BlockInfo / Node / Flag
vfs-file.kt             VFS block / chunk / file 元数据
serialized-file.kt      SerializedFile / AssetBundle DTO
vfs-container-file.kt   Container 扫描结果 DTO
```

逻辑文件只放 `object`、`class`、函数和私有实现：

```text
BundleFileParser.kt
SerializedFileParser.kt
VfsBundleReader.kt
VfsLoader.kt
```

### 2.2 同一文件内的内聚要求

如果 DTO 必须和逻辑同文件，必须满足：

- DTO 只服务该文件的一个明确流程。
- DTO 之间强内聚，例如都属于同一个文件格式的 header/entry/node。
- 不把无关的扫描结果、错误模型、配置模型混在一起。
- 一旦 DTO 被两个以上逻辑文件复用，立即拆到独立 DTO 文件。

### 2.3 DTO 约束

- DTO 默认不可变，使用 `val`。
- 不在 DTO 中放解析器、文件句柄、Okio `Buffer` 等生命周期对象。
- 不在 DTO 中做 IO；需要懒加载时另建索引/读取器。
- 结果 DTO 可以包含错误列表，但错误 DTO 本身应是纯数据。
- 命名使用领域名，不用 `Result1`、`Data`、`Info2` 这类无语义名称。

## 3. 文件与包组织

- 一个文件一个主要职责。
- 解析器和 DTO 文件名必须能看出格式：`xxx-file.kt`、`xxx-parser.kt`。
- 工具类放 `util`，但不要在 `util` 里放领域 DTO。
- 测试文件名与被测对象一致，例如 `VFSBlockParserTest.kt`。
- 新增文件后同步更新 `AGENTS.md` 的源码阅读地图。

## 4. 错误处理

- 解析失败使用 `error(...)`/`require(...)` 或项目异常类型，不要静默返回空结果。
- 错误信息包含足够定位信息：字段、偏移、长度、节点名、block 索引。
- 批量扫描允许收集 `VfsScanError`，但单条错误不能吞掉堆栈语义。
- 不用 `println` 作为生产错误输出；测试可以临时打印。

## 5. 验证要求

- 修改解析行为后必须用真实样本回归。
- 至少运行 `VFSBlockParserTest`，并检查测试 XML 的 `failures`、`errors`。
- 当前基线：`tests=3`、`failures=0`、`errors=0`；
  单 chunk `containers=764`、`errors=0`。
- 没有样本覆盖的分支必须标注“未验证”，不能写成“已完成”。

## 6. 代码审查清单

- [ ] 新增 IO 是否使用 Okio？
- [ ] 模块之间是否传递 `ByteString`/`Buffer` 而不是大块 `ByteArray`？
- [ ] `ByteArray` 是否只出现在密码学/压缩内核或第三方边界？
- [ ] DTO 是否已拆到 `xxx-file.kt` / `xxx-type.kt` 或 `model` package？
- [ ] 逻辑文件是否只剩逻辑？
- [ ] 是否更新 `AGENTS.md`、`PLAN.md`、`DISCUSSION.md`？
- [ ] 是否用真实样本验证并记录结果？
