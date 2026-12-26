# KSE 当前计划

## 1.0.0 发布收尾（R1，当前执行入口）

用户授权按1.0.0修通CI、审查冻结公共API、补齐签名及Java/Android独立consumer，并先合并main。本批取代此前“禁止commit/merge”的执行限制，仅授权为本次合并所需的提交与本地merge；不触发Maven/GitHub Packages上传、tag或GitHub Release。用户随后询问SLEIGH预编译库，调查结论纳入下表，不改变三字段及无新规则边界。

**基线与范围。** Code工作树为codex/code-main-design，基线c7f22534；main已推进至97cad9b，新增GitHub Packages发布和安装文档、softprops release步骤。这些改动必须保留。main当前干净；先保存已通过M1–M4的本批源码，再merge最新main到工作分支，保留两边有效内容，验证后将main快进到最终提交。合并请求已授权必要commit，旧研究树保持冻结。当前所有R1门NOT_RUN；M4结果仅为基线。

**1.0.0公共合同。** 现行非internal的Java façade/immutable object model及Kotlin DSL作为1.x兼容基线；逐入口检查输入、结果、失败、取消、线程与资源owner。Java继续同步终态返回，DSL仅构造同一AST，默认空Code规则不变。现有record组件、构造器、sealed允许子类和enum集合冻结；未来若新增节点/枚举破坏调用者穷举、改变record形状或已有语义，必须新的major，不能用“功能新增”规避。向后兼容的新工厂/重载/新目标规则可按minor推进。预算/native wire/缓存为内部实现；report不定义持久化wire，不保证跨版本proof列表逐字节相同，仍保证语义和完整性合同。公开Javadoc和现有规则/证据指南是合同入口，新增1.0.0双语release notes说明从0.1.0迁移、minSdk31和实际平台；不增加未来predicate/十五字段API空壳。独立caller按Java与Kotlin两条真实编写/消费路线审查冻结是否可接受。

### 来源对照与取舍

| 官方/成熟来源 | 具体调查与可复用机制 | 本批设计评价与差异 |
|---|---|---|
| [Ghidra 12.2 native构建](https://github.com/NationalSecurityAgency/ghidra/blob/Ghidra_12.2_build/Ghidra/Features/Decompiler/buildNatives.gradle)、[pypcode安装](https://api.angr.io/projects/pypcode/en/latest/guide.html#installation)、[ghidra-sleigh](https://github.com/patacca/ghidra-sleigh) | 官方sleigh/decompile是NativeExecutableSpec；pypcode有Python wheels；ghidra-sleigh供应预编译SLA数据 | 均不是当前KSE JVM/Android JNI的直接替换。复用固定Ghidra源码、只构建已验证最小JNI与AARCH64 SLA。最终消费者仍用JAR/AAR内预编译产物，免工具链；不引Python、全Ghidra运行时或新Maven模块 |
| [GitHub hosted runners](https://docs.github.com/en/actions/reference/runners/github-hosted-runners) | macos-15为arm64；该虚拟机不支持嵌套虚拟化 | CI/publish改用macos-15构建当前平台矩阵；不为迁就Ubuntu临时扩充Linux后端。host与AAR/consumer构建进CI；实际arm64 ART沿现有本地API31/35只读AVD验证，不把hosted runner编译当ART通过 |
| [Gradle signing](https://docs.gradle.org/current/userguide/signing_plugin.html)、既有nmcp1.6.2 | sign(publications)覆盖制品及发布元数据；CI内存key、本地GnuPG agent均为既有能力 | 继续Gradle signing/nmcp，不造签名器；显式kse.signingBackend=gpg才用本地agent，默认沿CI内存注入。已登记指纹是身份权威，使用其公开证书验证实际签名；私钥不导出、不写仓库或日志 |
| [SemVer](https://semver.org/lang/zh-CN/)、Gradle发布/既有isolated samples | 1.0确立公共合同；Maven consumer按固定坐标独立解析 | 复用现有Java/Android样例和M4摘要检查，以空白Gradle home验证最终1.0.0；不要求所有未来规则完成，不将本地staging当已发布版本，不用project/includeBuild替代 |

### R1a 构建、身份与冻结落点

- `gradle.properties`版本改1.0.0；`engine/sleigh.gradle.kts`取消硬编码Homebrew路径。源码默认改为engine/build内专用依赖目录；新增显式prepareSleighSource任务，从官方固定release tag浅克隆并验证backend.properties中的完整revision，已有非匹配/脏输入拒绝，不覆盖。已有kse.ghidraSource显式本地目录保持可用；日常构建不静默下载，CI明确先运行准备任务。backend.properties增加匹配tag，仍是revision/SLA身份唯一owner。
- root公共signing脚本统一两模块已有signing选择；仅允许inMemory/gpg两种显式模式，releaseSigning=true不得跳过签名。从现有密钥环导出**公钥证书**到gradle用于离线核验，核对固定指纹；Gradle验证任务以仅公钥的临时GnuPG home核验全部主制品/sources/Javadoc/POM/module的.asc和指纹，不读取或复制私钥。未知/缺失/错误签名一律失败。
- M4 staging脚本扩展为最终版本的unsigned验证与signed发布验收共用同一文件集合；保留原stageCodeConsumerArtifacts入口，增加verifySignedReleaseArtifacts。从实际Gradle产物生成manifest，核对module引用和所有复制文件；签名与制品同源，无publish任务依赖。签名门是未来远端upload的前置依赖。
- 既有samples/java-consumer增加三字段公开Code smoke和runtime GAV/SHA/project-substitution检查，测试既有Java API和新Code；Android保留已验证release smoke。root的独立consumer任务依赖同一staging，分别创建新的空白Gradle home/project cache（build下按执行生成，不删除旧目录），用既有wrapper和明确kseVersion/stagedRepository执行；Java test+外部provider合同，Android verifyResolved+release/test APK构建。外置opt-in保持false，不使用main特有外置路径、不clean样本。
- `.github/workflows`接无上传的PR/main验证；发布workflow保留main现有Central+GitHub Packages+softprops行为，只修toolchain/source准备和验证前置。Gradle KTS拥有构建/签名/consumer逻辑，workflow仅准备工具和调任务。修CI不等于远端已运行；未push则明确远端NOT_RUN。
- 双语release notes/API兼容说明、publishing与Code构建说明同批更新；已发布0.1.0文档与示例继续使用原发布物，1.0.0未上传前不把安装指令改成可公开下载声明。

### R1b 验证与合并

按顺序执行：独立设计/调用者冻结审查 → 1.0.0构建/合同与API文档 → 两模块签名及GAV/摘要/legal/metadata核验 → 空白缓存Java/Android Maven consumer → 两API的release ART三字段 → 独立实现审查 → 提交和main合并。签名失败只定位，不自动换key；同gate两次失败先停批根因定位。真实镜像/设备不在本次扩展支持声明中；没有新规则。

```mermaid
flowchart LR
  Source[Reviewed source and 1.0.0 identity] --> Input[Pinned Ghidra and platform tools]
  Input --> Artifacts[JAR AAR sources docs POM module]
  Artifacts --> Signed[Gradle signatures and pinned public-key verification]
  Signed --> Stage[One local staging manifest]
  Stage --> Java[Isolated Java Maven consumer]
  Stage --> Android[Isolated Android release consumer]
  Android --> ART[Local API31 and API35 16KiB ART]
  Java --> Review[Independent review]
  ART --> Review
  Review --> Main[Commit and merge main]
  Main -. later explicit publication .-> Upload[Central and GitHub Packages]
```

作者自检已沿source身份→build→signature→staging→独立解析→公开调用→结果→main检查；签名owner不变，调用者零native工具依赖，CI和本地ART分层，上传不包含在本次动作。待独立critic/caller核对后按现有用户授权实施，无额外确认层。

沿革 R1-AUTH-01：用户要求1.0.0收尾并先merge main，授权必要提交/合并；保留无新规则和本次不上传。R1-MAIN-01：发现main新增GitHub Packages/softprops，合并保留，旧发布workflow不可覆盖回退。R1-PREBUILT-01：预编译SLA/Python wheel与KSE JNI职责不同，保留一次构建、消费者免编译的当前边界。

首版向 Java 和 Android 调用者提供内核元数据查询。范围见
[发布说明](../release-notes/0.1.0.md)，输入条件见
[格式参考](../reference/inputs.md)。

## 0.1.0 发布与示例验证

两个制品已可从 Maven Central 下载。用户要求安装和示例直接使用已发布版本。
按首次阅读审查意见，补齐五类能力的[输入、调用和结果](../tutorials/extraction.md)，
保留贡献者单独验证本地制品的路径。JVM 示例使用合成文件，Android 示例验证构建和 lint。
第二轮初读复审后，按用户要求把示例文件和查询逻辑移到 JVM 与 Android 的共享目录。
示例区分查询未命中、输入不可用和文件打开失败。独立 Java 工程用公开制品验证首页、
入门和完整调用，Android 构建与 lint 覆盖共享示例源码。
这些检查不覆盖真机运行或特定内核，发布记录见[版本说明](../release-notes/0.1.0.md)。

0.1.0 发布范围仅含元数据查询；后续 Code 设计单独跟踪，不属于本次发布范围。

[历史索引](history.md) 保留拆分前的计划、旧接口说明和审计数据入口。

## Code 设计迁移（2026-12-26）

M4已完成：SLEIGH正式接入macOS arm64 JVM JAR与Android arm64-v8a AAR，同一adapter/JNI/service，仍仅复用PRIO、PID/TGID，无新规则、无发布。engine828项中780通过/48跳过；SLEIGH36、实际JAR2全通过；Android host22通过/3跳过；API31和API35/16KiB ART各11通过，release R8固定Maven consumer各1通过。上述门均0失败/错误，独立审查阻断0。完整产物身份、初次fixture缺失失败、构建限制与平台边界见[Code设计M4](code-provider-design.md#m4-正式后端装载与平台打包)；它取代M2/M3的test-only边界。

当前执行入口：用户已授权在新基线上按已审设计分批移植统一结构化规则、AST／DSL和SLEIGH provider，
仅用已有PRIO、PID/TGID验收，不推导新规则。执行批次与进度见[Code设计的当前实施批次](code-provider-design.md#当前实施批次)。
此授权取代下文文档迁移阶段的“只迁文档”限制；迁移结果和旧树冻结状态保留。

用户选择“采用 main 新基线，保留旧研究树供后续移植”。分支 `codex/code-main-design`
基于 main 的 `c7f22534f73b29e6feeb49488bf8312e272b43a7`，沿用其完善后的双语文档、共享示例和维护者导航。
[Code provider 与结构化规则设计](code-provider-design.md) 是本入口指向的唯一活动 Code 设计正文，
包含 SLEIGH 接入、Java／Kotlin 编写入口、PRIO／PID/TGID、多调用者证据和普通代码形态 predicate。

旧分支 `codex/code-research-preserved` 的源码、未提交实验及原证据保留，旧计划冻结为历史。
文档迁移阶段只校正 main 与旧研究 API 的差异；该阶段限制现已被上文实施授权取代。
M1/M2 的 Java AST、Kotlin DSL、统一求值与 SLEIGH 隔离接线已实施，定向65项全通过；
独立实现审查阻断已关闭，M3双语文档同步完成。最终engine回归824项：776通过/48跳过/0失败/0错误；
隔离SLEIGH36项全通过，Gradle与Javadoc检查exit0。上述为M1–M3历史计数；Android native现由M4结果取代，真实输入／实体设备／发布仍未验收或未授权。
新增[规则指南](../guides/code-rules_ZH.md)与[未发布兼容说明](../release-notes/unreleased_ZH.md)，不更改0.1.0发布范围。

沿革 MAIN-BASE-01：旧树带未提交研究成果，依 AGENTS.md §8 提出新基线或显式检查点提交两种路径；
用户选择前者，因此未提交、stash 或变基旧树。

## 文档入口整理（2026-12-26）

按用户要求参考 SQLAlchemy 的统一教程与任务导航，整理现有首版文档。
README 负责项目入口；docs/README 负责调用者阅读路径；CONTRIBUTING 负责维护者入口。
安装与发布操作分别集中，模块边界归维护者文档，API 索引指向现有源码和 Javadoc。
未改变公共 API、制品或发布状态，未将未来／历史研究混入当前使用指南。

```mermaid
flowchart TD
    Readme[README] --> Docs[调用者文档首页]
    Docs --> Learn[安装与第一次调用]
    Docs --> Tasks[按任务查指南]
    Docs --> Reference[API 与格式参考]
    Readme --> Contribute[CONTRIBUTING]
    Contribute --> Development[构建、模块与发布]
    Contribute --> Plan[当前计划与历史]
```

## Maven Central、GitHub Packages 与 GitHub Release

按用户要求，在 [Publish to Maven Central and GitHub Packages](../../.github/workflows/publish-maven-central.yml) 中使用两个 job。保留两个模块的 Maven 坐标、签名、Central 上传任务及 Release 附件来源。

- 新增 GitHub Packages 发布目标。按 [GitHub Gradle registry](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-gradle-registry) 和 [Gradle Maven Publish](https://docs.gradle.org/current/userguide/publishing_maven.html)，根 `build.gradle.kts` 统一注册本仓库的 Maven 发布地址，复用 engine 和 android 的签名 publication。只为 `publish` 增加 `packages: write`，Gradle 以运行人和内置令牌认证，不新增 Secret。消费示例仍使用 Central。
- 同一次 Gradle 调用执行 Central 和 GitHub Packages 两个目标。两处均成功后才进入 Release。仓库间无原子提交，部分失败时只补缺失的仓库和模块，不重发已发布版本。更新中英文发布说明；本地核对任务图、离线聚合、模拟 Maven 端点的两个模块和 CI 语法，不向远端发布或补发 0.1.0。
- `publish` 用 job 条件限定 `main` 或标签。读取 `VERSION_NAME` 后仅检查标签是否匹配，删除版本正则与 Secrets 预检。签名和认证交给 Gradle 与 Central。
- 按 [nmcp 1.6.2 的模块仓库布局](https://github.com/GradleUp/nmcp/blob/v1.6.2/nmcp/src/main/kotlin/nmcp/internal/DefaultNmcpExtension.kt#L17) 从各模块 `build/nmcp/m2` 直接选择当前版本主 JAR、AAR，省去复制和改名。[upload-artifact 保留公共根以下的目录](https://github.com/actions/upload-artifact#upload-using-a-wildcard-pattern)，softprops 递归匹配两个确切文件名。升级插件时用 `nmcpZipAggregation` 核对路径和聚合包内容。
- 按 GitHub Actions 的[同次运行制品传递](https://docs.github.com/en/actions/how-tos/writing-workflows/choosing-what-your-workflow-does/storing-and-sharing-data-from-a-workflow)和[单独重跑 job](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/re-run-workflows-and-jobs)机制，`publish` 输出版本号、保存 JAR 和 AAR，`release` 通过 `needs` 取得版本和成功状态，下载本次制品。取消跨工作流触发、运行编号输入和运行身份查询。
- 仅 `release` 获得仓库内容写权限。按用户要求采用 [softprops/action-gh-release v3.1.1](https://github.com/softprops/action-gh-release/blob/v3.1.1/action.yml)，固定提交。由 Action 创建缺失标签、生成变更说明并上传本次构建的两个指定文件。正文保留 Maven 坐标、中英文文档和运行链接，取消手写摘要。缺文件失败，同名附件不覆盖。无需等待 Central 同步。
- 按用户要求删除标签和 Release 预检及跳过条件。`release` 只下载制品并调用 softprops。[已有标签的目标提交由 GitHub 保持不变](https://docs.github.com/en/rest/releases/releases#create-a-release)。Action 可复用草稿、更新正文并补齐缺失附件。GitHub 发布失败时只重跑 `release`。本地验证不上传，完整链路待下次正式发布验证。

```mermaid
flowchart TD
    Publish[publish · 同一次 Gradle 构建] --> Central[Maven Central]
    Publish --> Packages[GitHub Packages]
    Central --> Artifacts[输出版本并直接保存 nmcp 主 JAR 和 AAR]
    Packages --> Artifacts
    Artifacts --> Release[release · 下载本次制品]
    Release --> Attach[softprops · 发布说明和两个附件]
```

0.1.0 的运行没有保存制品。一次性补发只允许已核实的运行 `51882538745`、提交 `46de83f2b3cc0cddb9737cc138fa42de0d06f13d`、版本 `0.1.0` 和已记录的两个 Central 文件摘要，已通过[独立补发任务](https://github.com/NickJi2019/KernelSymbolExtractor/actions/runs/51887970989)创建 [v0.1.0](https://github.com/NickJi2019/KernelSymbolExtractor/releases/tag/v0.1.0)。公开下载的两个附件均与版本说明中的 SHA-256 一致，补发特例已删除。补标触发的旧上传任务已在 SDK 准备阶段取消，未执行 Maven 上传。
