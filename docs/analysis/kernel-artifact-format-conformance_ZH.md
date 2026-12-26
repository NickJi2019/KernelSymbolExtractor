# KSE 内核工件格式研究（冻结版）

日期：2026-12-07。用途：记录 KSE 的格式合规与实现边界；只读研究，不是解析器实现审查或设备支持结论。

## 结论先行

1. **把“文件/数据不符合格式，但当前解析器还能读”称为 C/C++ undefined behavior（UB）是不准确的。** 格式合规属于数据格式规范；UB
   是执行 C/C++ 程序时违反语言规则（例如越界指针/解引用、有符号整数溢出、违反对象生命周期/别名规则）。非规范输入可能导致拒绝、崩溃、解析错值，也可能被实现容忍；只有在解析器用
   C/C++ 处理它时确实触发语言层未定义操作，才是 UB。若解析器用 Rust，未检查切片通常是 panic/错误而非 C/C++ UB。
2. **“存在空隙 / gap”本身不等于格式违规。** 文件格式经常明确规定 padding、alignment、保留区或未指定字节。要按对应规范看该字节区含义。当前关键例子
   `kallsyms_seqs_of_names`：Android common 特定 android14-6.1 tag 的生成器源码显示每符号输出 3-byte 序号项。Sample A 和
   historical sample set 两个实测 gap 长度恰为 `ALIGN(3*N, 8)`，强力支持“序号表长度加 8-byte 布局对齐”这一解释；但没有逐字节验证
   gap 内容，也没有证据确认镜像实际由该 tag/同一 producer 构建。因此这不是“kernel UB”的证据；也不应仅凭长度称整段已证明规范完全合规。
3. **“完全合规”必须限定到具体对象和版本。** KSE 输入可能是 Android boot 容器、内核 `Image`、压缩流、ELF、BTF
   blob、文本符号转储、DTB/DTBO/EFI MemoryMap 或 OTA delta。OTA 是分区转换输入，不等同于 kernel binary 格式；`init_boot` 通常是
   ramdisk 输入，不是 `boot` kernel 的替代品。
4. **某次 KSE `Completed` / 可用候选只说明当前调用链产出了值。** 它不能证明源文件严格合规，也不代表 KSE 做了完整
   validator；同样，一个字段 `NO_CANDIDATE` 不证明二进制格式有问题。需分别记：规范状态、实现接受情况、值/坐标语义、证据强度。

## 术语分层

| 标签                    | 含义                                                                          | 允许的结论                                                                       |
|-------------------------|-------------------------------------------------------------------------------|----------------------------------------------------------------------------------|
| 规范合规                | 数据满足引用的具体规范版本及其必需约束                                        | 可写“该字段/对象符合 X 规范”。文件全体合规还需覆盖其余区域、长度、版本和关联约束 |
| 扩展 / 未指定 / padding | 规范显式留扩展空间、允许对齐或没有规定 padding 内容                           | 不应判坏；但需证明解析器/消费者对版本可前向兼容                                  |
| 实现容忍 / 扩展         | 某个生成器或 reader 接受规范外的数据，或实际部署中存在厂商扩展                | 只能写“实现 X 接受/生成”；不能称规范合法，也不能据此推断其他 reader              |
| 非合规但当前可用        | 已能指出具体规范条款被违反，同时该实现通过了该输入                            | 这是实现行为；记录精确输入和版本，避免把成功运行解释为规范许可                   |
| 解析缺陷                | 边界检查、长度/偏移算术、候选筛选或语义校验不充分，造成错值/崩溃/拒绝有效输入 | 需复现与代码证据；未必涉及语言 UB                                                |
| C/C++ UB                | 在特定输入/运行路径上，C/C++ 抽象机行为未定义                                 | 需要解析器代码 + 输入触发条件；“格式不符合”或“越界风险”单独不是 UB 证明          |

## 输入矩阵：规范与 KSE 行为边界

### Android boot / vendor_boot / DTBO

- AOSP boot header 规范定义 v0-v4 的分段布局、各版 header 大小、page alignment 及 kernel/ramdisk/signature
  等内容。[Android boot image header](https://source.android.com/docs/core/architecture/bootloader/boot-image-header?hl=en)
  与 AOSP `mkbootimg`
  的常量/写入顺序是首要参照。[AOSP bootimg.h](https://android.googlesource.com/platform/system/tools/mkbootimg/+/refs/heads/android17-release/include/bootimg/bootimg.h) [AOSP mkbootimg.py](https://android.googlesource.com/platform/system/tools/mkbootimg/+/refs/heads/main/mkbootimg.py)
- GKI v3/v4 把 vendor 内容移至 `vendor_boot`；v4 vendor_boot 有 ramdisk fragment table，boot v4 有 signature size。二者不可只凭共同
  magic 或固定 offset
  互换解释。[Vendor boot partitions](https://source.android.com/docs/core/architecture/partitions/vendor-boot-partitions)
- DTBO 分区不是简单“在压缩 Image 后拼一个表”。AOSP 说明 `dt_table_header` 是 dtb/dtbo partition 格式，不能附加在
  `image.gz` 尾部；即使单 DTB/DTBO
  也要使用表格式。[AOSP DTB/DTBO partitions](https://source.android.com/docs/core/architecture/dto/partitions)
- `boot`、`vendor_boot`、`init_boot` 与 DTBO 是职责不同的分区工件，不能仅凭文件名、共同 magic 或 OTA
  中的相邻关系互换解释。识别一个分区或容器不等于验证其中所有内嵌对象。
- KSE 源码实际位于 `/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/engine/src/main/{java,kotlin}`；
  `KernelInput.VendorBoot` 是 DeviceTree 容器输入，不是 BTF/符号 kernel-image 路由。`VendorBootParser` 实际接受 v3/v4
  header，page size 限于 2048/4096/8192/16384，要求声明 headerSize 匹配 2112/2128，计算 ramdisk 和 DTB 对齐区间，要求 DTB
  region 完整由一个或多个 FDT span 覆盖；v4 另验证 108-byte ramdisk table entry 与 `tableSize=count*entrySize`、bootconfig
  范围。它不验证 boot signature/AVB。
- KSE Android boot/BTF 路径只接受 boot header v3/v4，`header_size` 在 1580..4096，固定以 4096 为 kernel 起点，`kernel_size`
  必须在源范围内。它没有按 v4 `signature_size` 走后续分段校验。因此这是有边界 guard 的 kernel-slice reader，不是完整
  boot/AVB validator。

### arm64 Image / gzip / legacy LZ4

- Linux arm64 boot 文档规定解压后的 Image 有 64-byte header，`ARM\x64` magic 位于 offset 56，`text_offset` / `image_size`
  和 flags 有语义；`image_size=0` 是旧版兼容情况，不应机械按零长度解释。AArch64 内核本身没有通用 decompressor；bootloader 对
  `Image.gz` 解压属于上游引导流程。[Booting AArch64 Linux](https://docs.kernel.org/arch/arm64/booting.html)
- KSE 检查 64-byte header/magic、flags 高位和 reserved u64 words、endianness target；BTF route 可在 `image_size=0` 时按
  source slice继续，Symbol prepare route 则报告 `symbol.image_size_unavailable`。Image parser对 Android boot仍固定切 4096
  bytes，而不是按任意 page size 解 header后动态算kernel位置。现代 Image magic/target通过并不等于 payload中其他段或压缩流均符合所有启动规则。
- RFC 1952 定义 gzip member；一个 gzip file 由一个或多个串接 member
  构成。[RFC 1952](https://www.rfc-editor.org/rfc/rfc1952) KSE `CompressedKernelDecoder` 实际只解一个 member；它检查 gzip
  magic/method/reserved flags、可选 extra/name/comment/FHCRC、DEFLATE、CRC32 与 ISIZE，member 后只容忍零
  padding（非零尾随数据拒绝）。因此串接合法 gzip members 的规范文件可能超出 KSE reader 接受面；这是 KSE 单 member 限制，不是该输入
  UB。
- LZ4 Frame Format v1.6.2 的 Legacy frame 小节描述 `02 21 4c 18` magic、little-endian 长度字段及末块判别：通常由 EOF 或后续已知
  frame magic 表示；该小节特别说明 Linux kernel 实现还把紧随其后的 4 个零字节（即 block compressed size=0）当作结束标志。这是
  **Linux legacy decoder 扩展/兼容终止符**，不是 LZ4 legacy
  通用规范要求。[LZ4 Frame format v1.6.2, Legacy frame](https://github.com/lz4/lz4/blob/v1.9.4/doc/lz4_Frame_format.md#legacy-frame)
  Linux
  引入该行为的实现变更见 [upstream Linux commit 2c484419](https://github.com/torvalds/linux/commit/2c484419efc09e7234c667aa72698cb79ba8d8ed)
  。KSE 实际识别该 legacy magic，读 4-byte little-endian block length，接受零长度 block 为终止符，并只容忍零 padding；modern
  frame magic 明确拒绝。KSE 的终止与 padding 行为见 `CompressedKernelDecoder.kt:159-188`。
- **具体“规范外但当前 reader 接受”的例子：** LZ4 Block Format v1.9.4 的 offset 规则规定 2-byte offset 值 0 无效，出现 0 表示
  corrupted block；KSE `CompressedKernelDecoder.kt:227-240` 却对 offset=0 执行零字节填充，测试
  `CompressedKernelDecoderTest.kt:188-192` 直接验证 decoder
  接受该块并产生输出。[LZ4 Block Format v1.9.4, Offset](https://github.com/lz4/lz4/blob/v1.9.4/doc/lz4_Block_format.md#offset)
  因而这是有规范条款和 reader 源码/测试支撑的**实现兼容接受行为**，不等于规范认可，也不证明任何生产镜像实际包含这种块。这里的“容忍”是
  parser/decoder 数据处理行为，不是 C/C++ UB。除这个具体例子外，本轮没有找到可同样严谨归类为“违反明确规范条款但被 KSE
  reader 接受”的真实 artifact 实例。
- “gzip/legacy LZ4 在生产镜像中能解”证明兼容路径可用；只有长度、校验、终止标记、尾部规则也按该格式验证后，才能称完整格式验证。Linux
  legacy LZ4 的零块长度终止符属于 Linux 扩展；零 offset 则是与 Block Format 明文无效规则冲突的 KSE 兼容路径，二者需分开记账。

### ELF `vmlinux` `.BTF` / `.symtab`

- ELF section header、`sh_offset`、`sh_size`、`sh_addralign` 和 `SHT_NOBITS` 等定义决定 section 的解释；padding/节间空白不能脱离
  section table 直接视为异常。ELF gABI section header 页面可作正式引文（当前 web renderer
  对直接页拒绝访问，但原始链接有效）：[ELF gABI: Sections](https://refspecs.linuxfoundation.org/elf/gabi4+/ch4.sheader.html)
  。优先引用 gABI 页面，不以 `readelf` 恰巧显示的空洞推断违规。
- `.symtab` 是可选 symbol table，strip 后消失并不令 ELF 非合规；`System.map`/`/proc/kallsyms` 是另一种符号文本接口，不是
  ELF 段。把符号地址坐标（ELF VA、运行时 KASLR VA、`_text` 相对 offset、物理地址）当作格式不同或 UB 都不对，首先是坐标/重定位/slide
  语义问题。
- 本机 KSE checkout `/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/engine/src/main` 中，`ElfBtfLocator` 按
  ELF section table 定位唯一 `.BTF` section；`ElfSymbolParser` 读取 SHT_SYMTAB。两者都是自写 guard/parser，不应把“读取成功”提升成对所有
  ELF gABI 要求都完整实现。当前 ELF BTF 路径限 ELF64、ET_EXEC/ET_DYN、EM_AARCH64、ELF version 1、64-byte section entry；压缩
  `.BTF` 不支持。Symbol 路径也限 ELF64 AArch64，要求单一普通未压缩 SHT_SYMTAB、24-byte entries、关联 STRTAB；没有 symtab 视为正常
  `SYMBOL_ABSENT`。

### BTF：ELF section、raw/sysfs blob 与嵌入式扫描

- 上游 Linux BTF 文档规定 blob header 有 `magic/version/flags/hdr_len`，section offsets 相对于 header 末尾，`hdr_len` 使
  header 可扩展；string section 第一项必须为空字符串，其余 NUL 结尾；type record 顺序编号。规范也逐 kind 规定大小、字段及
  reserved/unused 要求。[Linux BTF documentation](https://docs.kernel.org/bpf/btf.html)
- `.BTF` ELF section 与 `/sys/kernel/btf/vmlinux` 的 raw BTF blob共享 BTF type/string 编码，但容器层不同；文件里恰好出现
  BTF magic，不充分证明它是一个完整、边界正确的 BTF。sysfs 导出还应由实际 kernel interface 语义确认来源及访问权限。
- KSE raw BTF / sysfs BTF 把来源身份分开，但要求同一 raw BTF header magic/endian/version=1/flags=0；header 至少 24 bytes；
  `hdr_len>=24`、`type_off` 4-byte aligned；checked section ordering/ranges、非空且首尾 NUL 的 string table；逐个完整 type
  record 解码、kind 支持、name offset/string UTF-8、引用 ID 有效性都做检查。未知 kind / malformed extent 被拒绝。BTF kind
  的全部规范细则仍需逐 kind 逐约束 review，不能仅凭这些 guards 宣称“全规范 validator”。KSE parser 是 Kotlin/Java，越界如果逃过
  guard 属于 JVM exception/logic defect；不是 C/C++ UB。
- “能解析到 BTF type”也不意味着全 blob 严格合规。可核实字段时，应至少记录 header endian/magic/version/header
  length、checked arithmetic 后 type/string 的范围、`type_len` record 是否完整、name offset 与 NUL 终止、每 kind 的
  vlen/extra-size、type IDs/引用完整性和尾随字节策略。

### kallsyms embedded、System.map 与 proc text

- `/proc/kallsyms` 与 `System.map` 是文本行，不是同一二进制格式。KSE `TextSymbolParser` 严格 UTF-8、3或4列、hex地址、单字节
  type、不含空白的符号名；只有 KALLSYMS/PROC 输入允许形如 `[module]` 的第四列，System.map 不允许。非空、格式错误行会返回
  `symbol.text_malformed`，不静默跳过。Eager path 还设 64 MiB/1,000,000 records/4096-byte line limits；streaming path
  不走这些对应的 eager limits。
- 内核自身 embedded kallsyms 的标准布局需依赖对应 kernel 版本的 `scripts/kallsyms.c`，而不是猜测 linker gap。Android
  common android14-6.1 的 generator 明确先输出 markers；`sort_symbols_by_name()` 后输出 label `kallsyms_seqs_of_names`
  ，对每一项输出 3 个 byte 的 original sequence number；紧接输出 token table 与 token
  index。见 [Android common android14-6.1
  `scripts/kallsyms.c` (lines 606–627)](https://android.googlesource.com/kernel/common/+/refs/tags/android14-6.1-2025-05_r6/scripts/kallsyms.c)
  。这直接解释了该辅助表存在且长度为 `3 * symbol_count`。
- Sample A / historical sample set 的 observed gap 长度分别是 `align8(101454*3)=304368` 和 `align8(101743*3)=305232`。这与
  android14-6.1 特定 generator 的 `3 * symbol_count` 输出再按 8-byte 对齐的预测值精确相符，**强力支持**这些 gap 对应
  `kallsyms_seqs_of_names` 和其布局间隙。它并不单独证明实际镜像采用这个 tag 的 producer，也没有逐字节验证 gap 是否真是序号表和
  padding。结论限于：该长度有官方 generator source 可解释，不能据此称 UB；也不能把“长度吻合”提升为这两个镜像的逐字节完全合规证明。
- 同一生成器在符号名字压缩区输出 markers、token table/token index；注意不同 Android kernel tag / CONFIG_KALLSYMS 选项和供应商
  backport 会改变 emitted layout。解析器应以目标实际 kernel producer/version 为准。不得把新 Android added seq table
  当作旧版本不兼容数据，也不得把 marker/token text bytes 随意扫描成唯一 truth。
- **重要 reader 行为，真实输入 span 本回合已探测：** KSE `EmbeddedKallsymsParser.readMarkers()` 从 marker start 开始读
  4-byte marker，最后要求 `align(cursor)==token.start` 且 marker end 与 token start 间全为零（源码 325–343 行）。另一 agent
  本回合对真实 Sample A / Sample B boot 的 image-relative span 执行 `KseMarkerProbe.java` 反射探针：以
  `limit=token.start` 输入得到 `null`；以 marker table 自身 aligned end 作 limit 可返回 `Markers`。这证明 reader 对这两段输入使用
  `token.start` 作 limit 时无法通过 marker 解析分支。结合 observed gap 长度与 android14-6.1 generator
  计算吻合，强烈支持该分支把实际序号表布局当作零 padding 导致支持缺口；但因未逐字节验证序号表、也未确认实际
  producer/tag，不能把两份完整镜像宣称为已证明完全合规，也不应把其不接受直接称为格式违规。探针来源
  `[external fixture path omitted]`；Sample A SHA `ede90c1b2335ea78b9e046a65464d7d5f86364749e6c8c9c80409ee56c16b961`
  ，Sample B SHA `754a0703491e2a58417db60d8d96d00f4d90305a13cbef66d37d73c886c4af52`。我没有亲自执行该探针；这是本回合 agent
  报告的复现证据。它定位 readMarkers 的局部结果，不单独证明完整 `KernelAnalyzer` 对两张镜像的最终 report terminal。

### DeviceTree FDT 与 Android DTBO

- DTSpec FDT 是一个单线性、无指针 binary，头后按 reservation block、structure block、strings block 排列；各块之间可能有
  free-space，规范明确说这些 free-space sections 可不存在，也可能因 alignment constraint
  而需要。[Devicetree Specification v0.3: Flattened Format](https://devicetree-specification.readthedocs.io/en/v0.3/flattened-format.html)
  这是一条直接反例：看见 gap 不足以指控非合规，更不能叫 UB。
- FDT offsets/sizes、version、alignment、token终止都需按版本检查。扫描 `memreserve`/“MemoryMap” marker 或猜 node property
  不等于完整 FDT validation。Android DTBO table 与 DTB FDT 内部结构是两层不同格式，分别校验。
- KSE `FdtParser` 对 FDT header 版本、total/section bounds、align、reserve map terminator、结构 token
  顺序/stack/root/end、strings bounds 和 property ranges 做验证；FDT 两 section 中间 free space 被容忍/允许，不按零字节强制填充。
  `DtboTableParser` 只接受大端 DT table version 0，检查 header/entry ranges、32-byte 最小 entry 和 overlay payload
  不重叠；它不决定设备适用 overlay，也不自动声明整体格式符合所有 AOSP VTS 规则。`DeviceTreeScanCoordinator` 通过调用者明确选择的
  child/span 才扫描某棵树。
- KSE `MemoryMapParser` 解析 caller 从选定 DT property 提供的 custom `[MemoryMap]` 文本：ASCII、section 唯一、requested
  label 行 8 CSV fields、hex base/size、label/token 和非零不溢出范围；它不是通用 UEFI binary MemoryMap parser，也不是
  `/proc/iomem` parser。

### UEFI MemoryMap 与 `proc/iomem`

- UEFI MemoryMap 原始 EFI 结构是 boot-service descriptor array，需依据来源版本和 descriptor size 解释。KSE 当前
  `MemoryMapParser` 解析的是 FDT property 中的 `[MemoryMap]` 逗号分隔文本，并不读 EFI descriptor binary；不能将这种文本
  parser 泛称为 UEFI binary parser。OTA 内的相关分区是转换输入，不是 ELF/kernel binary。
- `/proc/iomem` 是内核呈现的文本 resource tree 接口；文本行可接受空白、缩进和父子范围，不应凭一行 address token 格式宣称
  underlying physical map 违规。KSE 当前 `KernelInput` 没有 `/proc/iomem` 来源类型。只有确认具体解析规则、range containment
  与 address derivation 后，才能把结果当物理区域事实。
- KSE 没有 OTA/payload input kind；OTA 重建属于调用者的输入准备工作。重建成功本身不证明 operation hash 或完整性已独立验证。

### OTA payload / ZIP

- AOSP `update_metadata.proto` 定义 CrAU metadata、`DeltaArchiveManifest`、partition/install operation、data
  offsets/extents、操作版本及数据压缩类型等；payload 可能是增量操作而非一份可直接解释的完整 boot
  bytes。[AOSP update_metadata.proto](https://android.googlesource.com/platform/system/update_engine/+/HEAD/update_metadata.proto)
- OTA parser 按 manifest operations 重建分区内容后，才能将重建产物交给对应分区 parser。直接在 payload.bin 查 `ANDROID!` 或把
  operation payload 当作 Image，是层级混淆。ZIP 只是可能承载 `payload.bin` 的外层容器；任何重建与完整性结论均须有独立证据。
- 可称“OTA 调用者转换输入”而非“kernel artifact format”。
  `payload.bin -> boot partition -> kernel segment -> decompressed Image -> BTF/symbol facts` 应各自保留证据链、hash、状态与
  offset。

## 实际输入证据（项目记录，不等于规范判断）

Downloads 中可读的 manifest 已核对 `images/boot.img`、`vendor_boot.img`、`dtbo.img` 的长度/hash/前 16-byte magic：Android!
、VNDRBOOT(v4)、DT table magic；也列出三份不同 hash 的附属工件。我没有在本轮重新计数 FDT/overlay 或解析 UEFI `[MemoryMap]`
，因此这些计数/地址不纳入已验证结论。manifest 样本 boot SHA `7c9e0777...880342` 与另一个历史样本 SHA `5f250c28...202027`
不同，分别标记，不交叉引用。

以下来自留存的测试/计划记录，不是本轮重新执行的复验。部分历史调用位置已省略；相关派生值和当前漂移状态为 `NOT_VERIFIED`：

| 样本                               | 已记录的输入与结果                                                                                                                                                                                                           | 格式结论可到哪一步                                                                                                                                                                 |
|------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 历史样本 5.15.189                  | 留存记录给出 boot SHA `5f250c28...202027`，但调用记录与相关测试位置已省略；偏移观察无法复核，状态为 `NOT_VERIFIED`。它与 Downloads 79-image manifest 里的 `boot.img` 不是同一字节文件：manifest SHA 是 `7c9e0777...880342`。 | 仅保留历史输入身份；该观察不能外推到另一份 boot image。                                                                                                                            |
| 历史样本 / 6.1.138                 | 精确 recovered boot SHA `754a0703...c4af52`；留存记录显示 BTF 33/33 匹配、一种结构体大小为 176 bytes。image-relative symbol span 的局部 marker-parser probe 返回拒绝；该 probe 未在本轮执行。                                | 说明该输入存在可解析的 BTF，也说明所测 marker/token span 未通过该局部分支；这不是完整文件合规结论，也不构成对整个分析结果的复验。结构体大小不是策略结论。                          |
| Mondrian 5.10.252                  | 精确 boot SHA `9448f9d7...a1713`；无 embedded BTF；留存记录显示匹配 8 个 symbols 和 `_text` base，并观察到一个 `+0x10` 偏移。                                                                                                | “没有 BTF”可作为该镜像记录的事实；因未记录 BTF blob，不能据此判断 BTF reader 对 malformed BTF 的处理。偏移观察状态为 `NOT_VERIFIED`。                                              |
| Sample A OS3.0.6.0-WNCMIXM 6.1.118 | 精确 boot SHA `ede90c1b...b961`；留存记录显示 BTF 33/33 匹配，另有 10 个 missing symbol/base facts；没有报告数值不一致。                                                                                                     | 这些记录只说明字段级结果，不认证整份输入格式。序号表 gap 的 304368 bytes 与特定 generator 的长度加对齐模型吻合，但尚未逐字节确认序号表或 producer；相关观察状态为 `NOT_VERIFIED`。 |

样本身份以本表保留的 hash 和当前源码/测试记录为限；已省略的路径不可作为核验来源。缩写 hash 仅便于阅读，完整身份须以留存
manifest 为准。历史观察与本轮源码阅读是不同证据类型；本轮没有重新运行镜像。

## C/C++ UB 判断 checklist（供审查用）

要声称某个 KSE parser 有 UB，报告至少需给出：

1. 解析器确实由 C/C++ 实现；记录版本和实际被调用代码路径。
2. 输入 bytes 与严格偏移/长度，指出触发解析代码具体分支；格式本身违法只作为触发条件。
3. 指出语言层操作，如 `p + length` 超出对象或构成非法指针、越界 load/store、signed overflow、invalid shift count、错误对象
   lifetime、alignment violation、strict-aliasing violation，或读未初始化对象。
4. 排除“只是返回错误、抛异常/abort、算错协议字段”这类定义行为或实现错误；若用 sanitizer，说明 sanitizer 实测与具体 UB
   类别。Clang UBSan 文件列出的是 instrumentation
   可检测的一组动态错误类别，而非格式验证器。[Clang UBSan](https://clang.llvm.org/docs/UndefinedBehaviorSanitizer.html)

典型分类示例：

- BTF `str_off + str_len > file_size`：输入违反 BTF 边界。受检查的切片访问可能返回错误或触发运行时异常；C++用 checked range
  返回 error 是定义行为；C++用原始指针越界读取才可能触发 UB。
- kallsyms gap 长度吻合某个官方 producer 的布局模型、FDT free-space：是规范/实现允许 gap
  的证据；若未核实具体字节和版本，不足以认证整份输入完全合规；解析器是否应跳过该区域还取决于 producer 布局。
- malformed LZ4 block 被 decoder 拒绝：格式拒绝，不是 UB。
- 错把 physical address 当 kernel virtual symbol offset：语义错配/数据错误，不是语言 UB。
- unsigned 32-bit offset 累加 wrap：C/C++ unsigned wrap 有定义，但仍可能造成结果错误；signed overflow 才是
  UB。不要将“整数溢出风险”一概写 UB。

## 当前不能做出的结论 / 证据缺口

- KSE engine 实现在 `/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/engine/src/main/{java,kotlin}`
  ，Android native C++ 在 `android/src/main/cpp/decoder.cpp`。本次已审查上述核心 parser paths；这些工件格式 parser 本身是
  Kotlin/Java。C++ Capstone instruction decoder 属于 AArch64 code scanning，需单独审它的 native pointer/length
  contract，不能把 binary format 非合规称为 decoder UB。
- 未在本次任务对四个镜像重新运行 KSE；引用的是已留存的测试观察和固定样本身份。精确 hash 有记录，但若用于正式审批，应核对可用
  manifest 与结果摘要。
- 没有逐一验证历史样本、Mondrian、Sample A 每个 artifact byte against AOSP/ELF/BTF规范，因此只能对被直接证实的结构或特定
  gap 作格式级结论，不应给整文件“100% compliant”标签。
- 本轮检查了 parser 实际接受条件与 rejection behavior，但没有对每个格式运行独立验证器；KSE Android v4/ELF/raw BTF/raw
  Image/text/DTBO/vendor_boot 的具体现实输入与测试覆盖必须依唯一计划记录，不以“parser exists”冒充现场验证。

## 主来源清单

- AOSP boot header: https://source.android.com/docs/core/architecture/bootloader/boot-image-header
- AOSP vendor_boot: https://source.android.com/docs/core/architecture/partitions/vendor-boot-partitions
- AOSP DTBO table: https://source.android.com/docs/core/architecture/dto/partitions
- AOSP `mkbootimg`
  definitions: https://android.googlesource.com/platform/system/tools/mkbootimg/+/refs/heads/android17-release/include/bootimg/bootimg.h
- Linux arm64 Image header: https://docs.kernel.org/arch/arm64/booting.html
- Linux BTF binary format: https://docs.kernel.org/bpf/btf.html
- Android common 6.1
  `kallsyms.c`: https://android.googlesource.com/kernel/common/+/refs/tags/android14-6.1-2025-05_r6/scripts/kallsyms.c
- Devicetree FDT: https://devicetree-specification.readthedocs.io/en/v0.3/flattened-format.html
- ELF gABI section headers: https://refspecs.linuxfoundation.org/elf/gabi4+/ch4.sheader.html
- RFC 1952 gzip: https://www.rfc-editor.org/rfc/rfc1952
- LZ4 Frame Format v1.9.4 (specification version 1.6.2): https://github.com/lz4/lz4/blob/v1.9.4/doc/lz4_Frame_format.md
- LZ4 Block Format v1.9.4 (zero offset invalid): https://github.com/lz4/lz4/blob/v1.9.4/doc/lz4_Block_format.md
- Linux legacy LZ4 zero-padding terminator
  commit: https://github.com/torvalds/linux/commit/2c484419efc09e7234c667aa72698cb79ba8d8ed
- AOSP OTA manifest proto: https://android.googlesource.com/platform/system/update_engine/+/HEAD/update_metadata.proto
- Clang UBSan runtime categories: https://clang.llvm.org/docs/UndefinedBehaviorSanitizer.html
