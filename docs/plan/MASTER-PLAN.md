# KSE 当前计划

合并沿革 MAIN-20261226-01：用户在P1／C1／C2完成后明确要求“合并到main”，授权保存当前开发线所需的本地提交及main合并，取代前述各批实施期间禁止commit／merge的限制；不授权push、tag或发布。目标为canonical checkout的本地main，合并前工作树干净且main为当前研究分支祖先，采用fast-forward保留全部已有历史。当前Java SLEIGH、predicate、CLI、输出选择及对应构建／文档一起纳入；实际验证沿用下方已完成门，无合并冲突时不重复同一源码的全量测试。独立审查沿用户既有豁免保持WAIVED；R1签名验收和远端CI仍未通过／未执行，不将本地合并写成1.0.0可发布证明。提交与合并身份由Git历史记录。

## 统一请求／报告、CLI 与自动输出选择（C1／C2已完成，未发布）

C1-SCOPE-01：用户在P1进行中追加所有provider请求／输出结构化及自动序列化CLI，并明确“保持java调用api不变”。扩展目标已授权；本节给出新增wire/CLI边界供批准，不把目标授权写成尚未交付设计的批准。当时产品实现入口为P1；本轮已按P1→C1a→C1b→C2顺序完成实现与适用验证，不把新CLI混入predicate语义门。用户“不再独立审查”继续适用，独立审查WAIVED；作者自检、实际验证和设计批准保留。没有发布、commit、push或新增内置规则授权。

C1-OUTPUT-01：用户追加输出获取函数的自动选择开关，默认关闭，按投票置信度选择最可用值，算法待设计。此要求修订输出投影范围，不授权改变engine候选归并、`FactResult.usable()`或独立性判定；保留全部原始报告。开关属于caller输出投影，不由provider选择winner。具体算法未批准前不得实现临时多数票、first-success或默认值；算法设计不阻塞P1及关闭开关的完整序列化路径。

C1-OUTPUT-02：用户纠正“只附加推荐”方案，要求与冲突并列表达“冲突但仍有可用值”。取代C1-OUTPUT-01中仅推荐字段的输出语义：输出状态增加`CONFLICT_WITH_USABLE_VALUE`，与`CONFLICT`并列；原始FactReport仍保留CONFLICT，兼容现有Java API。自动选择成功时，输出层明确提供可用的selected candidate，而不是仅作展示建议；算法、准入条件及启用时的退出码仍待设计。

C2-DESIGN-01：用户要求设计自动选择算法，重点区分“相同值加无值”和“不同值并存”。算法草案见本页C2，取代此前DESIGN_PENDING的空白占位，仍为PROPOSED／NOT_IMPLEMENTED，不授权新增提取规则。明确选择规则和覆盖率分离；不能从缺符号自行推断内联／优化原因。独立审查继续WAIVED。

C2-APPROVAL-01：用户以“好”确认上轮算法与接入方向，取代上述待批准状态；批准时实现为NOT_IMPLEMENTED，当前实施与验证状态以本节C2-TEST记录为准。执行顺序P1→C1a→C1b→C2。C2实施前补齐新增输出入口逐文件合同；保持旧Java API行为、默认关闭和既有规则范围，不新增独立审查或发布动作。

### 基线与约束

现有`AnalysisRequest`／`FactQuery<T>`已经统一六个provider的十五类查询，`FactReport`统一结果、候选、支持事实及provider/source身份。Code规则另由`CodeRuleSet`配置；P1新增普通predicate查询。接入前没有CLI、JSON协议或序列化依赖；现已新增独立`:cli`。现有engine的进程内合同继续是语义权威。

“保持Java调用API不变”约束C1不修改现有方法签名、构造器、返回类型、异常、阻塞行为、provider SPI或Android入口，不给公共模型添加JSON注解，不迫使Java caller使用文档对象。P1原已授权的predicate增量仍按G2B实施；C1不会再要求一轮Java调用迁移。Java caller继续直接构造`FactQuery`、配置`CodeRuleSet`、获取`FactReport`。

请求是声明式语法树；报告是带共享引用的证据图，不强行展开成重复树。不同provider统一文档封套和节点标签，不把BTF、symbol、device-tree查询伪装为Code的指令匹配表达式，也不重写它们的提取器。

### 参考调查与设计回查

| 参考及一手来源 | 概念映射、复用与差异 |
|---|---|
| [Volatility 3 basics](https://volatility3.readthedocs.io/en/latest/basics.html)，configuration tree、TreeGrid、renderer | 复用配置／执行／输出分离；KSE保留已有typed Java模型和账本，不复制Python Context、automagic或插件运行时。TreeGrid适合展示，但不足以保存KSE支持事实、witness和来源身份，不能直接用表格取代报告图。无需引入其Python依赖或复制其许可代码。 |
| [Microsoft SARIF教程](https://github.com/microsoft/sarif-tutorials/blob/main/docs/2-Basics.md)，对象表与引用 | 复用文档内ID／引用以保留共享节点；不套用告警、严重级别及rule violation含义。KSE包含偏移、类型和设备树事实，不能用SARIF告警充当通用FactReport。只借鉴机制，不引入.NET SDK或外部格式承诺。 |
| [JSON Schema对象约束](https://json-schema.org/understanding-json-schema/reference/object)，[schema拆分](https://json-schema.org/understanding-json-schema/structuring) | 使用2020-12、带标签union、`$defs`和封闭属性约束帮助手写及编辑器校验；schema不替代Java构造校验、引用身份或执行时语义。runtime只读随包schema，不请求网络上的`$ref`。 |
| [Jackson Core](https://github.com/FasterXML/jackson-core)，streaming API与read/write constraints | 使用成熟JSON token parser/generator，避免自写JSON词法器；显式映射KSE字段，不使用按类名反射的多态反序列化。依赖仅进入CLI。具体固定版本、digest、Apache-2.0 notice及JDK17兼容在C1a依赖引入前登记，未核验不得新增依赖；不使用动态版本。 |

设计回查：以上分别落实到CLI单向依赖、report身份表、封闭schema和有界codec；没有新增provider registry、通用表达式语言、第二套reconciliation或格式fallback。现有独立性判定读取原Java对象，只序列化判定及证据，不因JSON对象内容相同合并来源或重新计票。

### 所有权与数据流

只新增一个`:cli` application模块，含CLI私有文档节点、codec及I/O adapter；暂不新增可发布serialization库或Maven坐标。CLI作为本库caller拥有文档协议、路径绑定、输入快照和输出文件。engine／Android均不依赖CLI或JSON库。新的schema revision只在CLI文档封套出现，不加入`AnalysisRequest`／`FactReport`。

```mermaid
flowchart LR
    Java[Existing Java / Kotlin callers] --> API[Existing typed API]
    JSON[Versioned request document] --> Codec[CLI bounded decoder]
    Bindings[CLI input bindings] --> Bind[CLI source and view binding]
    Codec --> Bind
    Bind --> API
    API --> Prepare[Existing resource preparation]
    Prepare --> Analyze[Existing analyzer and providers]
    Analyze --> Ledger[Existing FactReport and reconciliation]
    Ledger --> Java
    Ledger --> Encode[CLI report graph encoder]
    Ledger --> Selection[Optional typed output selection]
    Selection --> Encode
    Encode --> Output[Versioned JSON report]
```

请求document先解析为CLI私有不可变节点，然后绑定成现有`KernelSource`、`KernelInput`、`DeviceTreeChild/View`、`AnalysisRequest`和`CodeRuleSet`。每个source ID在一次调用内只绑定一次；引用同一ID复用同一对象。多个来源同核仍由caller保证；不同ID不自动证明独立性。

执行统一使用现有`KernelResources.prepare`及配置后的`KernelAnalyzer.analyzePrepared`。普通查询及Code沿原资源集合；设备树明确构造child→FdtBlob绑定，保留base及overlay顺序；ELF设备树用准确offset/size，不能取首项或猜活动overlay。缺失选择保留现有失败／无候选语义，不降级到另一棵树。需要映射的静态数据沿现有映射合同，不通过JSON引入隐式物理地址或虚拟地址转换。不要复用直接`extract`的空tree-binding调用来声称覆盖device-tree。

### 请求格式与手写示例（已实现）

命令为`kse extract --request request.json --input kernel=boot.img --input types=vmlinux.btf --output report.json`。文档保存source ID及声明，实际路径由CLI参数绑定，路径不回写报告；同一ID重复绑定、未知ID、缺少绑定均拒绝。输出`-`表示stdout，日志只走stderr。相对文件路径按进程cwd解释。

```json
{
  "format": "kse.request",
  "revision": 1,
  "sources": [
    {"id": "kernel", "kind": "android_boot"},
    {"id": "types", "kind": "raw_btf", "target": "aarch64_le"}
  ],
  "codeRules": {"includeBuiltins": true, "rules": []},
  "queries": [
    {
      "id": "prio",
      "kind": "member_offset",
      "scope": {"kind": "kernel_image"},
      "typeName": "task_struct",
      "memberPath": ["prio"],
      "providers": ["btf", "arm64_disassembly"],
      "verification": {"kind": "require_independent_families", "minimum": 2}
    }
  ]
}
```

该示例只请求已有PRIO并要求两个独立证据family；不承诺任意输入都能满足。builtin展开调用本版本`CodeRules.builtin()`，当前仅PRIO/PID/TGID；规范化输出携带展开后的规则，不把布尔开关作为完整规则证据。缺省不加载builtin，显式规则与builtin共同冻结到同一`CodeRuleSet`。

请求覆盖下表的全部现行变体；节点字段一一映射已有Java合同，不增加CLI专用查询语义。

| 范围 | 文档内容 |
|---|---|
| 查询 | MemberOffset、TypeSize、StructLayout、EnumValue、SymbolLookup、SymbolNeighbor、InitializedObject；八类device-tree/physical查询；P1 CodePredicate |
| provider | BTF、SYMBOL、STATIC_DATA、DEVICE_TREE、PHYSICAL_LAYOUT、ARM64_DISASSEMBLY，wire使用明确登记的小写snake_case标签，不编码ordinal |
| 来源 | 全部13个SourceKind；raw/sysfs BTF明确target，kallsyms明确地址空间；只绑定caller提供的文件，不主动读取proc/sysfs、设备或网络 |
| 视图 | kernel image/module scope；device-tree base/overlay、准确child索引或ELF范围；共享引用保留身份与顺序 |
| 规则 | 既有CodeRule及全部表达式／关系节点，加P1 predicate/Exists；变量在同一rule中按名字绑定；DSL lambda不序列化，冻结后的AST可序列化 |
| 策略 | 现有RequireIndependentFamilies及AllowIndependentRecipes；providers可省略以沿Java默认，显式空数组拒绝，避免误以为表示“不选provider” |

每个请求query ID唯一；完全相等的重复Java query在解码时拒绝并指出字段位置，不静默别名。不同verification/provider选择保留为不同查询。未知revision、kind、字段、重复JSON key、悬空source/view/variable引用和不适用字段均拒绝；不执行脚本、类名、外部include或远程schema。

64位地址／偏移／有符号数使用带类型的十进制字符串，避免超过JSON消费者安全整数范围；小型计数及索引用JSON整数，二进制属性用base64，true/false用JSON boolean。`false`、`null`、字段缺省、空候选和unknown严格区分。读取支持固定revision，写出当前revision；不声称canonical bytes或跨版本逐字节相同。

### 输出图、失败与资源合同

输出封套包括`format: kse.report`、revision、producer、规范化请求、规则、调用终态及report图。图包含全部requested results、supporting results、candidates及recovered candidates、query attempts、provider attempts、source attempts、diagnostics、typed values、locations／origin／mapping／recovery／damage、Code observation／proof／obligations／witness／selection；不压平为key→value，不丢弃不可用结果，输出选择不得修改原图的归并结果。

输出获取／投影入口增加`autoSelect`布尔选项，缺省为false。Java没有默认参数：原入口保留签名与行为，新重载显式接受开关，原入口等价于传false；若新增输出入口，则同时提供无开关和显式开关重载。不修改`FactReport.result(query)`的返回类型或原始结果，也不改变Java直接提取API。CLI对应可选`--auto-select`，不写时关闭；这不是query的verification policy，不能改变事实身份或执行结果。

输出层状态沿用原事实状态，并增加与`CONFLICT`并列的`CONFLICT_WITH_USABLE_VALUE`（wire标签`conflict_with_usable_value`）。关闭autoSelect，或开启后算法弃权时，冲突保持`CONFLICT`、无selected candidate、输出不可用。仅在显式开启且经已批准算法选出满足其准入条件的候选时，输出为`CONFLICT_WITH_USABLE_VALUE`、输出可用，并携带非空selected candidate引用和完整选择依据；该值必须来自原报告普通候选集合，不能编造值或将recovered candidate提升为正常候选。原始报告、所有冲突候选、完整性、`policySatisfied`及原`FactResult.usable()`仍保留，不把原CONFLICT改成VALUE。新增输出状态不加入原`FactState`枚举，避免破坏旧Java调用者穷举分派；只由新增输出投影合同表达。

新增状态表示“按显式选择策略可用，证据仍有冲突”，不是原查询已满足验证策略。输出可用性与原报告可用性分别命名和定义，不能用两个同名且语义不同的`usable`字段造成混淆。无冲突结果沿原语义处理；FAILED、INVALID、PARTIAL、未知或缺候选不能只因开启开关提升为此状态。算法未实现时显式开启返回具名`output.auto_selection_unsupported`（参数功能不支持，退出2），不能静默忽略开关、假称置信度或返回首个候选。

算法草案、计票和弃权门见下文C2。批准并实现前，启用路径仍返回暂不支持；不得提前把草案阈值写入生产。AGENTS.md §4及软件工程守则§3保留engine归并和consumer充分性判断的职责；守则§6禁止通过多数票掩盖冲突，本设计通过显式保留冲突的新输出状态和完整原报告遵守该边界。

身份节点按一次遍历分配文档内ID，用引用保留共享关系；以Java对象身份建立provider/source/origin等身份表，不能以`equals`或字段摘要去重。支持事实图共享节点也仅输出一次，避免递归展开造成膨胀。ID不是跨报告身份、同核证明或来源独立性声明。图导出只用公共访问器，不反射私有实现、不反序列化live资源；实际路径、镜像全文、句柄、temp路径和异常原文不得进入日志或报告。显式查询返回的typed bytes属于报告结果，可以编码；不能把整个输入作为调试附件输出。

本批是请求read/write与报告write，报告JSON可被外部程序消费；不增加JSON→FactReport导入／纯merge命令。输出是执行快照，不是可重新导入后直接信任的证据凭据。后续如需报告导入，必须单独定义身份重建、图校验及producer兼容，不能用本批writer的存在声明往返已支持。

默认关闭时退出码：0表示已写出完整文档且所有请求`usable()`；1表示已写出文档但至少一个事实不可用（含conflict/no-candidate/unknown/partial）；2表示参数／文档／绑定无效；3表示调用硬失败、I/O或cleanup失败；130表示取消。C2实现后显式开启时，0依据所有请求的`outputUsable`，并仍在JSON中区分VALUE与CONFLICT_WITH_USABLE_VALUE及原始report状态；硬失败／取消优先级不变。谓词false在符合相应策略时也是可用值。能写出时，硬失败用具名phase/reason封套，不伪造FactReport；报告失败与stdout管道中断不能冒充有效输出。stderr只含稳定code和文档位置／source ID，不附带原始异常消息。

请求预算在CLI内集中定义并测试边界：8MiB UTF-8、深度64、单字符串64KiB、sources最多64、queries最多1024；Code规则继续受现有AST更严格限制。报告writer按图表迭代写出、保留共享节点，不静默截断任何集合。预算拒绝返回具名错误，不产生看似完整的部分JSON文件。

CLI对输入只读，先做有界私有快照后再提供稳定ReadLease；普通文件读取有大小／总量上限（实现前按现有image与decompression上限对齐），不把读取前后mtime相同当作快照证明。快照固定后多次borrow读取同一字节；不声称捕获了caller源文件某一原子版本。CLI拥有快照及prepared资源：执行停止／join→关闭prepared／leases→删除私有快照→发布完整报告；cleanup失败为硬失败。调用线程中断沿现有取消机制传播，CLI shutdown hook请求取消并等待收束，不使用轮询工作流。

输出文件在同目录临时文件完整写出后提交，不覆盖已存在目标；stdout只作为单一JSON流，失败时不补第二个JSON对象。输出目标不得与输入相同。临时文件失败清理；标准流由宿主拥有、不关闭。CLI打包用Gradle application distribution，当前只构建本地分发，不增加发布任务。

### C2 独立证据选择算法（已实现并验证）

**目标与边界。** 对同一typed query、scope和地址空间内的候选，区分可用证据、没有证据、证据冲突以及执行故障。数值相近不算相同，地址不做隐式转换，候选按现有FactValue语义精确比较。autoSelect=false保持旧行为；true才允许下面的输出投影。不改变原报告的state/complete/policySatisfied/usable，不推导新的字段或符号识别算法。

**参考与回查。** [GCC inline文档](https://gcc.gnu.org/onlinedocs/gcc/Inline.html)说明全部调用被内联且地址未使用时可以不产生独立函数汇编；因此独立符号缺失不必反对从其他调用者取得的字段值，但无法据此证明某个具体输入为何缺符号。[Volatility缺值类型](https://volatility3.readthedocs.io/en/stable/simple-plugin.html)区分unreadable/unparsable/not-applicable/not-available，复用“缺值附理由”的边界，不把缺值变为普通数值或false。[scikit-learn VotingClassifier](https://scikit-learn.org/stable/modules/generated/sklearn.ensemble.VotingClassifier.html)区分hard voting和依赖已校准分类器概率的soft voting；KSE没有已标定错误概率，不能把票比称为正确率。复用计票／概率的区分，不引入Python、训练模型或概率依赖。三项参考分别落实到缺失分类、独立组及可解释的非概率一致度，不复制外部代码或引入依赖。

**1. 先分类，不直接把attempt当票。** 当前`FactAttempt.State`有CANDIDATE/MISS/UNAVAILABLE/FAILED/SKIPPED/NO_INPUT；单靠枚举不足以判定是否完整检查。结合source/provider终态、typed reason、Code observation的coverage/obligations和支持事实分类，不能解析异常文本猜原因。

| 分类 | 例子与处理 |
|---|---|
| 已证实值 | 正常candidate、证据及必要依赖有效；提供一个确定值。候选仅存在于列表中尚不足以获得投票资格 |
| 可解释缺值 | 完整符号搜索未找到规则需要的函数、闭域规则不匹配、输入中明确没有相关元数据；弃权，不支持也不反对任何字段值，单列coverage gap |
| 不适用／未配置 | query不支持该provider、未请求的规则、没有对应来源；不参加投票，不计入已尝试路径覆盖率，单列未覆盖能力。CLI明确要求却未绑定文件仍是参数错误 |
| 开放未知 | 解码未知、截断、搜索预算耗尽、符号搜索不完整、无法确定callee／地址映射；不是反对票，但阻止自动消解其可能影响的查询。不得伪装成“优化导致缺失” |
| 硬失败／污染 | FAILED、INVALID、相关PARTIAL／recovered、取消、错误映射、损坏输入、关键依赖冲突；按原失败/污染语义保留，不通过投票修复 |
| 明确不同值 | 另一个合格candidate，计作真实分歧。predicate的已证明false也是值；MISSING/MISS不自动转为false |

缺值理由必须具备允许列表及结构化证据；无法解释的INCOMPLETE/UNAVAILABLE默认进入开放未知。部分内联只影响一个独立取证路径时可以弃权；若它使所选值自身所需的关系、callee或依赖无法验证，则该候选不合格。闭域“规则不匹配”是该规则没有证据，并不自动否定另一个规则的数值。

**2. 在全部候选之间一起去重。** 同一次物理观测的重复引用、同一helper、alias、同一规则换label和pure merge重复输入不得产生新票。复用`EvidenceIndependence`的保守合组：Code沿选中witness的实际binding sites（predicate沿完整physical support）、相同mapping与root身份判断；非Code沿现有family/recipe分组。分离未证就合组。不能为每个value单独合组，否则同一物理支持可能分别给两个值投票。

一个组只涉及一个合格值时投一票；一个组包含多个不同值时，记录为mixed组，不支持任何一个值，但保留一份分歧权重。mixed不是无值，不能从分母删除。共享依赖若只是相同且已验证的定位信息，不额外生成票；依赖本身冲突则进入前置阻断。Code每个recipe/函数的witness数量不是票数。

**3. 一致度与覆盖率分开。** 对有值证据的每个family f，令`n_f`为该family已去重且涉及值的组数（含mixed），`s_f(v)`为只支持v的组数。每个family总权重为1：

`agreement(v) = average_f(s_f(v) / n_f)`

family内部多个独立调用者可以交叉验证，但不能凭大量Code规则将单独的TYPE_INFO证据淹没。第一版不设置BTF=100、Code=10等未经校准的优先级。`supportGroups(v)`、`opposingGroups(v)`、`mixedGroups`及分family明细同时输出；不存在有值组时agreement未定义，不输出0或100%。物理支持分离只构成工程上保守的独立性下界，不证明统计独立；同一编译器／规则建模的共同误差仍可能影响多组，不能由票数证明消除。

缺值／不适用不进入上述分母。覆盖率单列`valueRoutes / attemptedApplicableRoutes`及缺失、未知、未配置原因；路径按归一化query/provider/source/规则去重，不能把同一依赖的多层attempt重复算成多个路径。coverage是声明任务的执行覆盖描述，不是证据独立性或真实正确概率；缺失路径只影响覆盖描述和准入门，不作为数值反对票。第一版不把coverage乘入agreement，不以降低覆盖率的方式把相同值伪装成值冲突。

**4. 决策门。** 按顺序执行；前置阻断优先于分数。

1. 原`FactResult.usable()`为true时保持原正常输出；autoSelect=false时不再执行选择。硬终态、相关污染／开放未知、不能闭合的候选必要依赖或不可解释的报告不完整均不自动选值。仅有支持事实冲突而没有两个可比较的自身候选时，不编造第二个值，不用票数消解依赖冲突。
2. 各值使用合格证据子集重新检查原query的VerificationPolicy，不能直接信任过滤前candidate.policySatisfied；策略不满足则无可用选择。完整的对立值即使本身票少或不满足policy，仍计入分歧，不因过滤而消失。
3. 只有一种正常值，其他路径均为可解释缺值／不适用：这是`VALUE`，不是CONFLICT。若原不可用仅因这些独立缺值，至少两组独立合格支持并满足原policy时，允许输出`outputUsable=true`、selection reason为`consistent_with_gaps`。原report.complete仍保留false；缺失原因不抹去。一组支持不能通过一群弃权获得自动增强，原策略已足够且原usable为true的单组结果不受影响。
4. 存在不同正常值或mixed组：只有唯一领先v满足`supportGroups(v) >= 3`、`agreement(v) >= 3/4`、`supportGroups(v) - (opposingGroups(v) + mixedGroups) >= 2`，并通过上述policy及证据门，才输出`CONFLICT_WITH_USABLE_VALUE`。其余保持CONFLICT、不提供可用值；平票不按provider顺序、数值大小或先返回者打破。
5. 所有路径都无值时保持NO_CANDIDATE／UNSUPPORTED等原终态。已知predicate false作为正常值参与相同流程，不能与unknown或无候选混淆。

`3组、3/4、领先2组`是用户已确认的保守初始策略阈值，不是统计学证明或已测准确率；实施时用已知结构化报告构造与旧规则语义case验证。若实际query只有两种独立方法且相互反对，算法应明确弃权，不为了“总能给结果”调整阈值。

**5. 输出解释及兼容。** 每项输出保留raw state/complete、selection state、outputUsable、selected candidate引用、合格／被排除证据及原因、分组支持／反对／mixed统计、分family agreement和coverage gaps、策略身份及阈值。对外称“一致度”或“证据支持度”，不显示“75%正确率”。全部对立值与原证明图继续可达。关闭开关时无自动选择，旧Java入口和FactState不改。

owner修订：现有公开report只有VerificationLevel，不提供可安全复用的精确分组；CLI不得复制`EvidenceIndependence`或反射调用internal。C1a/C1b仍只实现关闭开关的codec/CLI；后续C2实现把分组结果作为engine内部单一owner的投影，由新增的可选typed输出入口调用，CLI只序列化返回值。沿用户允许的输出重载增加能力，不改变旧提取／result方法。须先细化该新增入口的逐文件合同再实施；不能以当前CLI-only范围偷改engine验证政策。

**6. 验收例表。** 下表v=132、w=136仅为算法算例，不是新增规则或内核偏移结论；除明确注明外，值来自相同family的独立、完整、可比较支持，autoSelect=true且原policy已满足；gap均为可解释缺值。

| 观测 | 预期 |
|---|---|
| v、v、gap、gap | VALUE；两组支持，一致度1，路径覆盖2/4；可按consistent_with_gaps输出，不是CONFLICT |
| v、gap、gap | 如原usable为true则保持；否则不能仅靠一致度1自动提升 |
| v、v、w、gap | CONFLICT；一致度2/3，拒绝自动选择，gap不算w的票 |
| v、v、v、w、gap | CONFLICT_WITH_USABLE_VALUE(v)；一致度3/4，支持3、反对1、领先2，仍保留w |
| v、w、98个gap | CONFLICT；一致度1/2，不是1/100，也不因缺值而任选 |
| v的同一helper重复9次、w一次 | 合组后1:1，CONFLICT |
| 20组Code支持v、1组TYPE_INFO支持w | family平均一致度1/2，CONFLICT；规则数量不能压过异类反证 |
| Code中2组v/1组w，TYPE_INFO中1组v | v一致度(2/3+1)/2=5/6，支持3、反对1，满足其他门时冲突但可用 |
| 3组v、1个mixed(v,w)组 | mixed占分母且保留冲突；3/4与领先2成立，其他门通过才可冲突但可用 |
| v、v、未知指令／截断 | 未知不是反对票，但阻止自动提升；不输出consistent_with_gaps |
| 3组v、自身地址映射或必要依赖冲突 | 不自动选择，票数不能修复依赖 |
| true、true、gap | 不把gap变为false；仍按正常同值准入门判断 |
| true、false、gap | 明确布尔冲突，1:1不选择 |
| 全部gap | 没有候选；agreement未定义，不输出默认值 |

追加性质检查：输入排列不影响选择；重复引用／改label不增加票；增加可解释缺值不改变agreement但降低相应覆盖率；固定组从支持变为反对或mixed不得提高该值分数；无效证据不能满足quorum；query策略加严不能从拒绝变为可用；原图及原Java可用性不变；自动输出JSON不能被当成原报告已无冲突。表中是验收判据，已执行项的真实计数见C2-TEST记录。

### 分批改动与验证

| 批次 | 文件闭包与验收 |
|---|---|
| P1（已有授权） | 原G2B AST／DSL／predicate执行及报告链路；沿下节矩阵验证；C1不改变该语义门 |
| C1a（已完成） | `settings.gradle.kts`、`cli/build.gradle.kts`、版本目录中固定JSON依赖；`cli/src/main/java/.../cli/`内RequestDocument、RequestCodec、ReportWriter及身份表；`cli/src/main/resources/`内request/report schema；`cli/src/test/`内固定格式corpus和codec测试。无engine/Android生产改动。覆盖全部query、source、value及evidence变体，旧Java入口编译不变；拒绝重复key/未知revision/越界/非法引用；UInt64最大值、共享identity、冲突、partial、predicate false与unknown的输出区分 |
| C1b（已完成） | 同一模块Main、source/view绑定、快照owner、退出码、distribution与进程集成测试；Java direct与CLI运行同一已有输入并比较语义，覆盖六provider、三字段、旧系统寄存器读取条件、设备树准确选择及overlay。取消／失败／cleanup与无部分文件；分发离开repository仍可运行，不隐含本地工具路径。更新双语使用文档、模块图、reference与未发布说明 |
| C2（已完成） | 统一证据分组内部投影、可选typed输出入口与选择解释、CLI开关；逐文件API合同已细化，按本页算例及性质验证；原Java行为和归并结果不变，不复制造独立性owner，不新增提取规则 |

实际gate状态见C1a/C1b/C2-TEST沿革记录。语义结果与现有公开Java调用对照，不用新codec自己生成预期再自证。已有Android consumer验证P1及C2 default-off/显式开启输出，CLI不进入AAR或Android依赖闭包；不为CLI重复无关设备全量测试。实际pass/failure/error/skip及命令记录在各批完成时。

作者自检：沿输入文本→字段/引用校验→现有typed对象→准确资源绑定→同一provider/账本→完整图导出→终结检查。已修正“所有来源都可走直接extract”假设：device-tree绑定需显式analyzePrepared；已排除按内容合并身份、将false视为失败、将缺证据写成false、把结果序列化当作可信报告导入等错误。独立审查按用户要求WAIVED；设计批准由C2-APPROVAL-01记录，不重新启动critic或重复请求批准。

C1a实施细化：JSON依赖固定`com.fasterxml.jackson.core:jackson-core:2.23.1`，Maven Central JAR SHA-256 `1c12e69c46a89eef0d503b7e34bf9c9571e7e1d1b01e700b64bfea6f09c9b0c2`（实施前以下载字节核对；不得以文本记录代替gate）。已检查JAR 603591 bytes、JsonFactory class major52、POM Apache-2.0；原JAR内LICENSE、NOTICE、FastDoubleParser及Schubfach notices随application distribution保留。仅CLI implementation依赖，无新发布坐标。

codec映射由CLI内显式class/tag白名单拥有；只调用已登记Java record的公共canonical constructor/accessor及少量非record公共工厂，不接受输入类名、不扫描classpath、不开放私有反射。各字段按Java公开合同编码；schema由同一描述表生成并随分发打包，避免维护另一份语义AST。schema约束形状，引用身份、预算及语义仍由codec与Java构造校验。request中query/规则为树，view/source以文档ID引用；report中所有复合模型使用文档节点引用和迭代队列，集合不按内容去重。新增类闭包包括`JsonDocument`（有界JSON语法）、`ModelNodes`（白名单与公开字段）、`RequestDocument/RequestCodec`、`ReportWriter`和`Schemas`；CLI仍无engine internal依赖。

C1a-TEST-01：首个Gradle脚本编译因`java`扩展遮蔽包名失败，改用显式JDK imports后`:cli:compileJava :cli:verifyJsonDependency`通过，固定digest及五项notice实际核验。首轮14项codec测试12通过/2失败：测试误用不存在的`at_or_before`（公开合同只有严格before/after）；两次独立source提取产生两个相等但不同identity的provider attempt，不能假设合为一个。修正用例，保留“两节点即使equals也不合并”的判据，不改产品归并。

C1a-TEST-02：第二轮17项16通过/1失败，同一gate连续两次失败，停止新增实现先定位。新增PARTIAL fixture将逻辑损坏区间[32,64)错误配到物理[0,64)，FactGraph在writer运行前按既有证据合同拒绝；参考现有ProviderFactReportGraphTest修成准确[32,64)映射。两轮既有失败均为测试输入假设，产品校验保留；根因定位后先单测该fixture，再恢复批次。

C1a-TEST-03：修正损坏范围后单项通过，随后`:cli:test` 17项全通过、failure/error/skip=0；覆盖16类query、13类source、6种provider选择模型、旧三字段实际Java后端、predicate真假／缺scope、冲突、PARTIAL恢复/损坏、共享引用和相等但不同身份、边界拒绝。request/report schema已由固定141条公开record描述生成并打包；报告导入不支持。结束C1a，进入C1b。

C1b实施细化：新增`Main`（参数、退出码与宿主标准流）、`SnapshotSources`（唯一私有快照owner）、`CliExecution`（现有public prepare/analyzePrepared绑定）、`AtomicOutput`（完整文件发布）。只接收普通文件，磁盘快照每来源最多512MiB、一次总量最多1GiB，分块复制并检查中断；该caller预算不提高engine现有128MiB eager image/decompression等内部限制，较大ELF仍由现有streaming边界决定。所有准备attempt在封套独立保存；public analyzePrepared没有emptyRootAttempts参数，CLI不调用package-private入口、不伪造provider证据。DT按root对象身份和childIndex或精确ELF span绑定，未找到保持未绑定，拒绝歧义；textImageOffset仅按明确source字段绑定对应Arm64Image。执行返回前关闭prepared与快照，report不读取已关闭资源。

C1b-TEST-01：`:cli:test` 23通过、0失败/错误/跳过；`:cli:distributionTest` 1通过、0失败/错误/跳过。六provider同一请求均有可用事实，CLI JSON与同一公开Java调用导出一致；旧三字段132/1560/1564仅是既有合成向量预期。vendor_boot child1、overlay及缺失child2分别验证；快照稳定性、已有/竞争输出不覆盖、断管／取消／错误码和安全失败封套通过。分发复制到测试临时位置、cwd离开仓库，在Java17进程执行三字段成功；未上传任何artifact。C1b完成，进入C2。

### C2 公共输出入口与实施闭包（已确认算法的接入细化）

`FactReport`只新增default `<T> FactOutput<T> output(FactQuery<T> query)`及`output(query, boolean autoSelect)`，无开关重载严格等价false；原`result(query)`及提取API不变。新增immutable `FactOutput<T>`保存原`FactResult<T>`引用、独立`FactOutputState`、`outputUsable`、来自原普通candidate集合的selected引用及`OutputSelection`解释。关闭时原usable值照常返回，不可用时selected为空；原report未变。无I/O、资源owner或后台任务；query不存在沿原result的具名模型异常。

`OutputSelection`嵌套不可变DTO表达独立group（family、值集合及原evidence引用）、各candidate score、精确分数Agreement（十进制分子/分母字符串，非概率）、规范化route与分类、排除证据及blocker，携带固定policy ID与阈值。覆盖率使用valueRoutes/attemptedRoutes两个整数，分母0不制造0%或100%。原输出及解释都可回溯原candidate/attempt/evidence，不重建摘要身份。CLI只序列化这些对象和output引用，`--auto-select`转发此开关；新增JSON状态只出现在FactOutput，不改变FactState或原report。

逐文件：`api/fact/FactReport` additive默认方法；新增`FactOutput`、`FactOutputState`、`OutputSelection`；`api/internal/EvidenceIndependence`将原union-find内部结果投影成共享group（旧level/satisfies仍调用同一owner）；新增`api/internal/OutputSelector`拥有资格、路线和决策。CLI的ModelNodes/Schemas/ReportWriter/Main只登记新DTO、输出数组和开关。测试新增`OutputSelectionTest`及真实JavaSLEIGH旧规则多caller/缺scope/冲突用例，既有Java/Android consumers增加default-off/new-overload编译与调用；不改变provider、AST/DSL或提取策略。

资格细化：不从SourceState.READY推断完整扫描。非Code证据在原result不完整且无局部闭域证明时阻断自动提升；Code逐obligation检查，只有完整SymbolLookup的NO_CANDIDATE能解释同scope缺失，不能只看aggregate reason字符串。必要支持事实FAILED/INVALID/PARTIAL/CONFLICT或开放不完整均阻断；完整缺失可作为独立route弃权，但不能补全缺失关系。完整NO_MATCH及已知不适用记录用typed状态/允许列表分类，其余UNAVAILABLE默认unknown。重复route按source身份或同Code root/mapping＋rule.target/pattern（不含label）去重，不能以provider重复调用或label增加coverage/vote；同一observation内多个witness仍沿原EvidenceIndependence的保守整体，不擅自拆票。具体分组阈值只由OutputSelector常量owner提供。

C2保守边界澄清：现有proof只有聚合reason，不能证明一个不完整Any中的正witness未受其它预算截断影响。因此投票候选自身的Code observation必须complete；完整候选可以与另一独立规则的缺失scope共同投影。开放observation只有“无任何已执行指令、无witness、所有未闭合obligation均对应完整缺失符号”才归可解释缺值；有执行但仍开放的组合规则继续阻断。这样不把聚合reason当成完整性证据，也不需要改变已冻结AST或伪造额外证明。

C2-TEST-01：`:engine:test --tests '*OutputSelectionTest'` 10通过/0失败/0错误/0跳过；`:engine:sleighTest` 49通过/0失败/0错误/0跳过。算例覆盖缺值与反证、3:1准入、98弃权、重复helper/label、family等权、mixed、policy收紧、unknown阻断、排列不变；真实Java后端验证PRIO四caller冲突及predicate同值加缺scope、true/false分歧、未知、不完整Any和依赖冲突。原result/候选引用和默认关闭保持。

C2-TEST-02：首轮组合回归：engine 841项（793通过/48跳过），SLEIGH 49通过，差分8通过，packaged 3通过，Android host 25项（22通过/3跳过），CLI 24通过，脱离仓库Java17分发1通过，独立Java consumer 2通过，以上失败/错误均0。Android API31 release/R8 consumer 0通过/1失败/0错误/0跳过：新增EvidenceIndependence.partition调用Collectors.toUnmodifiableList，ART缺该方法导致NoSuchMethodError；API35本轮未执行，不能沿用旧PASS。修正为显式ArrayList逐组List.copyOf后整体List.copyOf，保留不可变分组与原顺序，不改变算法/API、不扩大Android依赖。重验受影响输出选择、SLEIGH、CLI分发与独立consumer；日志build/c2-platform-verification.log保留首轮失败。

C2-TEST-03：兼容性修正后定点组合命令退出0（2m31s）。`:engine:test --tests '*OutputSelectionTest' --tests '*FactReportMergeContractTest'` 18通过；`:engine:sleighTest` 49通过；`:cli:test` 24通过；`:cli:distributionTest` 1通过；`verifyReleaseJavaConsumer` 2通过；`verifyReleaseAndroidConsumerDevices` 在API31/4096页和API35/16384页各1通过，以上failure/error/skip全部0。两Android门使用同一release/R8 APK SHA-256 `9eee7db69cbe0efe64052158a920d65b25680a61f63e34ea25960917bcd1c1ea`，验证旧PRIO/PID/TGID、predicate真假及新增输出重载。CLI开关实际证明默认冲突退出1、显式选择达门槛退出0，JSON同时保留原CONFLICT与CONFLICT_WITH_USABLE_VALUE。首轮完整回归与修正后定点回归分别记录，不把定点18项写成重新执行841项。C1/C2适用门完成；仍无真实内核／实体设备声明，未发布、提交、推送或新增内置规则。

复现：工作树默认仓内输出，JDK21执行Gradle并显式提供已固定的JDK17 toolchain路径与ANDROID_HOME。首轮命令为`./gradlew --no-configuration-cache --console=plain -Porg.gradle.java.installations.paths=<固定JDK17路径> :engine:test :engine:sleighTest :engine:javaSleighDifferentialTest :engine:packagedSleighTest :android:testDebugUnitTest :cli:test :cli:distributionTest verifyReleaseJavaConsumer verifyReleaseAndroidConsumerDevices`；修正后命令将engine:test限制为上述两个测试类、保留SLEIGH/CLI/两个独立consumer门。首轮及修正日志分别为`build/c2-platform-verification.log`、`build/c2-platform-recheck.log`；可再生日志不充当唯一持久证据，本页保留实际计数、失败根因和最终身份。

作者自检：原默认合同、predicate false、依赖冲突与自身冲突、精确分数／混合组、旧Java方法描述符及Android17类库边界逐项保留；精确运算只用JDK BigInteger内部，不引入概率模型／JSON依赖到engine。独立审查继续按用户要求WAIVED。执行本节不需要重复批准已确认的输出重载与算法。

Main保留阻塞调用；shutdown hook只中断调用线程并通过latch等待其清理结束，常规返回卸载hook，不创建轮询线程。正常Java中断返回130；OS终止信号最终进程码仍由JVM/OS决定。文件输出以同目录临时文件写完并关闭后使用createLink原子创建不存在的目标，再删除临时链接，目标已存在时拒绝；不支持hard link的目标文件系统返回具名I/O失败，不做可能覆盖的fallback。若发布后的临时链接删除失败，目标仍是完整文档，退出3并报告cleanup失败；不删除已发布目标来掩盖清理错误。stdout先写私有临时文件、完成后复制到宿主流，不关闭宿主流；断管返回3，不追加第二个JSON对象。schema补入硬失败封套，局部进程测试覆盖六provider、退出码／准确视图、快照稳定性、取消和分发脱离仓库启动。C1b阶段尚未实现选择时`--auto-select`退出2；C2已接入，当前行为由输出投影和上述退出码合同决定。

## G2B 通用 predicate 实施（P1，已完成）

P1-TEST-01：首个组合验证在新增Kotlin测试的括号错误处编译失败；修正后编译通过，SLEIGH 45项全部通过，Code模型35项中空predicate key拒绝测试1项失败。暂停组合重跑定位：ModelSupport.requireString仅拒绝null，不能代替非空key约束；在新target/query构造器补齐，不改变旧模型接受域。两次失败属于不同gate，分别记录，不以SLEIGH成功覆盖模型失败。

P1-TEST-02：补齐空key后定点门通过：`:engine:test --tests '*Code*Test'` 35/35，`:engine:sleighTest` 46/46，`:engine:packagedSleighTest` 3/3，均failure/error/skip=0。包含旧三字段、实际寄存器读/闭域absence/未知、缺scope、布尔冲突、完整selection与pure merge、独立性及raw/boot v3/v4 × plain/gzip/legacy LZ4的18个真假组合。完整回归与consumer仍在执行；首次平台命令错误选择不存在的`:android:testReleaseUnitTest`，未启动测试，沿现有CI改为`:android:testDebugUnitTest`。

P1-TEST-03：第一次全量回归的查询种类覆盖表尚列旧15种，`everyQueryKindRequiresEvidence`失败；其余执行结果另按XML登记。补入CodePredicate，保留EnumSet全覆盖及空证据拒绝断言，不减少覆盖范围；补测后再进入后续门。

P1-TEST-04：修正覆盖表后全量`:engine:test`实际830项：782通过、0失败、0错误、48跳过；`:engine:javaSleighDifferentialTest` 8通过、0失败/错误/跳过；`:android:testDebugUnitTest` 25项：22通过、0失败、0错误、3跳过。差分现同时检查三字段与两个真假predicate报告。独立Java consumer已完成，Android release/R8 APK已构建；设备运行门仍在执行，未据构建成功标PASS。

P1-TEST-05：组合平台命令退出0（7m26s）。独立Java consumer 2通过、0失败/错误/跳过；Android release/R8 consumer在API31/4096页与API35/16384页各1通过、0失败/错误/跳过。同一APK SHA-256 `df079f9a0d12b427df77a5d73fda2c4181917c4b78c11454937ee546f99ccfd9`。两平台均在一个smoke中检查PRIO、PID/TGID和predicate真假；这是固定合成输入的平台证据，不是实体设备／真实内核支持声明。P1适用门完成，开始C1a；未发布。

用户授权按既有G2B设计补齐AST、Java/Kotlin DSL、执行与完整报告链路，使用已有PRIO/PID-TGID及旧43499识别条件验证；不推导新规则，不发布、提交或合并。取代G2B“只设计”限制；J2后端保持，旧JNI仍仅对照。

P1-EXCEPTION-01：用户明确要求“别再搞独立审查了”，本批独立critic/caller审查WAIVED，不委派或等待。风险为公开sealed/record扩展缺少本轮独立意见；沿已审G2B合同实施、作者自检和实际验证仍执行。确认者用户；后续是否恢复独立审查由用户决定，不作为本批阻塞。

实施文件闭包沿`code-provider-design.md` G2B：CodeTarget/PredicateTarget/CodePredicateRule/CodeEventPattern，CodeRule/MemberTarget/RulePattern/工厂/DSL，FactKind/FactQuery/QuerySemantics/EvidenceMethod，CodeSemanticProof/Observation/CandidateEvidence/FactGraph/EvidenceIndependence，CodeRuleCoordinator/SemanticPatternRuntime；必要provider分派及公共合同测试同批补齐。不增加新事实账本、布尔solver、漏洞编号分派或输入格式parser。旧读取条件仅作为测试/调用者规则，内置仍为三字段。

执行细化：所有内部关系仍为正tuple集合；predicate只在整棵关系求值完成后投影true/false和absence证据。缺scope不可形成false；稳定重复状态可关闭Exists搜索，增长状态仍受预算限制。实际SP_EL0读必须来自已lift操作的寄存器输入，不能用初始root代替事件。false的证据必须覆盖本次已检查域和obligations，且query/target/value/selection在report与pure merge走同一校验。公开Witness追加predicateValue，保留原三参数成员构造入口；未发布1.0.0的sealed/record变化在发行说明登记。

参考复用既有G2B已完成的Ghidra中性效果、CodeQL关系、Clang/ast-grep事件组合与Joern source/sink对照，无新领域机制或依赖。设计回查：沿现有scope/CFG/资源owner，All/Any不混入false tuple、未闭合不变false，parser仍只由preparation拥有。作者自检沿query→rule→准备资源→同一解释器→proof/selection→报告/merge→close核对；本批无新外部资源owner。

```mermaid
flowchart LR
    Caller[Java factories / Kotlin DSL] --> AST[MemberOffsetRule / CodePredicateRule]
    Query[typed FactQuery] --> Coordinator[existing Code coordinator]
    AST --> Coordinator
    Prepare[existing format preparation] --> Coordinator
    Coordinator --> Runtime[shared bounded relation runtime]
    Runtime --> SPI[neutral SPI / Java SLEIGH]
    Runtime --> Projection[final offset or boolean projection]
    Projection --> Proof[Code observation / witness / obligations]
    Proof --> Ledger[existing report / reconciliation / pure merge]
```

验证分批：模型/DSL/报告拒绝与pure merge；真实Java后端的旧识别条件正负例、不可达/不同寄存器/闭环/未知/缺scope/截断/预算/组合/冲突/独立性；复跑原三字段规则与差分；已有raw/boot v3/v4/gzip/legacy LZ4准备入口；最终JVM JAR与独立Java/Android consumer、API31/API35 16K APK。本批新门初始NOT_RUN，不把J2旧计数覆盖为本批结果。


## Java SLEIGH 正式替换（J2，已完成；P1基线）

用户授权以 Java SLEIGH 替换正式 JNI 后端；取代 J1 的“仅隔离 PoC、不替换”限制。J1 已完成并作为差分和 ART 可行性证据；R1 发布／合并仍暂停。本批不改变 AST／DSL、Java 公共合同、Maven 坐标或版本，不推导新规则，不 commit/push/merge/tag 或发布。

J2-EXCEPTION-01：用户明确要求“别审查了有什么好审查的”，本批按最新指示豁免 AGENTS §2–3 和守则 §10 的非作者 design-critic／caller 审查，不再委派或等待审批。确认者：用户。风险：第三方裁剪、命名空间及打包边界缺少独立意见；作者自检和实际验证仍执行，独立审查记为 WAIVED 而非 PASS。偿还时机：以后用户恢复审查或发布收尾时再明确，不阻塞本次已授权实现。

实现分两批：J2a 正式 JVM 后端及打包；J2b Android AAR、独立 Maven consumer 与文档。沿用 J1 固定 Ghidra revision、SLA 摘要、适配片段、输入无关 R8 roots、线程 owner／1024 PC 账本／256 p-code 预算及 typed failure。每次 open 独占 runtime；close 释放 Java 引用与账本；资源流 try-with-resources 关闭。取消保持 OperationStop／中断标记，fatal Error 不吞掉，没有 native fallback。

构建职责：`sleigh.gradle.kts` 管固定源码、SLA 编译和资源；`sleigh-java.gradle.kts` 管 Java17 runtime 裁剪、命名空间隔离及身份／许可。固定 Ghidra 发行包仅作 build-time 编译参照；JDK25 编译 --release17，最终 closure 只依赖 JDK17；固定 SDK build-tools 37.0.0 R8 作构建工具。Gradle Shadow 9.4.3 仅为 build dependency，把 ghidra/generic/com.google 迁入 KSE internal namespace，避免污染 caller 的 Ghidra/Guava；Kotlin 不重打包。普通 JAR 内含裁剪类、SLA、许可、来源及适配记录，POM 不暴露 Ghidra／Guava runtime 依赖。sources JAR 含实际选用上游源码与适配来源／包映射。SLA 保持现有字节身份，仍由固定源码 C++ compiler 在构建时生成；运行时无 native 库，Android 不再需要 NDK／ABI filter。旧 JNI 移到显式 test-only oracle source set，不进入 production JAR/AAR/source publication，不参与 service discovery。

参考双向对照：继续复用 J1 的 Ghidra `SleighLanguage.parse/getPcode` 与 R8 closed-world classfile 机制；[Shadow 官方 relocation](https://gradleup.com/shadow/configuration/relocation/) 明确用于 Guava 等 classpath 冲突场景，以 ASM 改写字节码／引用而非自行编写 shading。与完整 Ghidra embedding 相同的是上游语义，差异是删除不可达 desktop/bootstrap/compiler 职责、内存加载固定 SLA；不能照搬宿主 Application 生命周期。与 Shadow 普通 fat JAR 不同的是仅嵌入已经闭合的私有 runtime，不打包整个 engine dependency graph 或 Kotlin；没有新增 public abstraction、backend registry 或重复规则。Apache-2.0 上游、Guava notices 随包；Shadow 是构建插件，不作为 consumer dependency。

```mermaid
flowchart LR
    Caller[Java / Kotlin / Android caller] --> AST[existing AST / DSL]
    AST --> Engine[Code engine / neutral SPI]
    Engine --> Service[sole Java SleighDecoderFactory]
    Service --> Runtime[private relocated Java runtime]
    Runtime --> SLA[verified fixed SLA resource]
    Oracle[test-only JNI oracle] -. semantic differential .-> Service
    JAR[ordinary JVM JAR with runtime and legal] --> AAR[Android facade / same-version dependency]
```

作者自检：caller 仍通过原入口阻塞返回 immutable report；SPI 不出现 Ghidra 类型；没有新外部资源 owner；缺失／损坏 SLA、取消、unsupported、budget、失败 poison、跨线程及 close 都沿现有语义验证。生产 service 唯一，JNI oracle 仅显式差分任务使用。包身份和 consumer 使用当前构建摘要核对；本地 staging 不等于发布。

验收：原 PRIO/PID-TGID 规则 23 项与 adapter lifecycle／failure；Java/JNI 原 4 项完整语义／report 差分；实际 Java17 packaged JAR 的 service、并发上下文、无 JNI/未隔离 Ghidra/Guava；Android AAR／POM／module/source/legal；空 Gradle home Java consumer 和 minified Android consumer；API31 与 API35/16K emulator 的真实 APK instrumentation。只声明固定合成 corpus，不扩展真实 kernel 支持。以下最终记录替代初始 NOT_RUN；J1 的 shell ART 结果不替代本批 APK 验证。


J2a 验证（2026-12-26）：`:engine:test :engine:sleighTest :engine:packagedSleighTest :engine:javaSleighDifferentialTest` exit0，耗时5m42s。engine 共824项：776通过、48跳过、0失败、0错误；Code专门门35项（原规则22、DSL1、adapter12）全部通过；实际Java17 packaged JAR 3项通过；差分4项与oracle装载4项全部通过。先前oracle manifest隔离classloader缺SPI类的问题已按迁移后的source set补齐classpath并复验关闭，没有修改规则预期值。J1的opt-in脚本及专用探针已退役，runtime单一来源迁至`src/sleighRuntime`，原差分迁至`sleighDifferentialTest`。正式生产路径与发布物不含JNI oracle。

J2b 已完成：最终资源／sources provenance与仅testRuntimeOnly的内部编译依赖已接入，避免Android project dependency重复打包runtime；`stageCodeConsumerArtifacts`核对普通JAR/AAR无native、主JAR内含隔离runtime/SLA/legal及当前metadata摘要。service keep由engine中的一份源文件拥有，同时供JAR及AAR打包。最终独立consumer与真实APK结果见下表。


J2-ANDROID-01：AAR与空缓存consumer构建通过后，API31设备门首次未运行到instrumentation：同名AVD已有其它运行实例，emulator拒绝第二实例。没有停止或修改既有emulator-5554。改用Android官方[ANDROID_AVD_HOME](https://developer.android.com/tools/variables)与[avdmanager create avd](https://developer.android.com/tools/avdmanager)在root build生成独立AVD定义，使用同一已安装API31/google_apis、API35/google_apis_ps16k arm64系统镜像；只终结本任务启动的process。定义与生成userdata为可再生构建输出，保留在root build；不复制用户AVD或注册到用户全局AVD目录。测试范围、API/page判据不变，运行门仍待完成。


J2-ANDROID-02：设备门连续第二次失败后停止重试并回到启动阶段定位。新独立API31 AVD上实际APK 1项通过；API35/16K在boot完成前被AGP安装，日志明确`Can't find service: package/activity`、0 tests，随后emulator才报告Boot completed。AGP没有替本任务等待此阶段。修正为独占日志reader以emulator的Boot completed事件完成future，120s仅作失败上限，再单次核对sys.boot_completed；无sleep／getprop轮询。终结emulator后join日志reader。运行门保持未通过，待按同一APK重跑两平台，不改产品／规则或测试预期。


**J2最终结果（2026-12-26）：正式Java后端、JVM/Android打包及本批独立consumer验收完成。** AST／DSL／规则实现无diff；仅原PRIO、PID/TGID。独立审查按用户要求WAIVED；作者自检和执行门通过。仍在`codex/code-main-design`，没有commit/push/merge/tag/远程发布；原R1签名及远端CI状态不被本地结果覆盖。

| 门 | 实际结果 |
|---|---|
| runtime闭包／隔离 | 167类，所有class major<=61，jdeps缺失0、native方法0，禁宿主／未隔离包检查通过；含legal/provenance共297829 bytes，不含SLA |
| engine回归 | 总824；通过776、跳过48、失败0、错误0；跳过仍保留，不计通过 |
| 原规则／DSL／adapter | 原规则22、DSL1、adapter12，共35通过；失败／错误／跳过均0 |
| Java17实际packaged JAR | 3通过；验证sole service、三字段重复／并发、runtime确实来自主JAR及无JNI／未隔离Ghidra/Guava；不从额外runtime.jar补classpath |
| Java17语义差分／JNI oracle | 原差分4、oracle装载4，共8通过；11条窗口、中性对象、1024账本、typed失败和4变体×3查询完整report；失败／错误／跳过均0 |
| Android host unit | 总25；通过22、跳过3、失败0、错误0 |
| 独立Java Maven consumer | 新空Gradle home/project cache，当前固定1.0.0 GAV及主JAR SHA核对；JUnit 2通过／0失败错误跳过，外部provider/analyzer编译运行合同门exit0；Java17工具链 |
| 独立Android Maven consumer | 新空Gradle home/project cache；当前两artifact版本／SHA／无project substitution核对；release与test APK均R8压缩，构建exit0 |
| API31 arm64 / 4096页 APK | 独立AVD、包内正式Java后端；1通过／0失败错误跳过；同test方法重复提取原三字段 |
| API35 arm64 / 16384页 APK | 同一APK；1通过／0失败错误跳过；不是shell app_process替代验收 |
| 清理／差异 | 本任务两个emulator process与日志reader已终结；既有emulator-5554保持运行；git diff --check通过 |

最终一组命令为`./gradlew --no-configuration-cache :engine:packagedSleighTest :engine:javaSleighDifferentialTest verifyReleaseJavaConsumer verifyReleaseAndroidConsumerDevices`，exit0，2m44s；本机显式提供现有JDK17路径供Gradle toolchain发现，Gradle用JDK21、上游source compiler用JDK25，ANDROID_HOME指已安装SDK。全回归前一组exit0；最后只因最终打包、classpath与设备启动修正重跑受影响门，没有重复全回归。设备门由官方avdmanager在root build创建独立定义，依靠Boot completed日志事件等待服务就绪；初次占用及过早安装失败保留在上述沿革，不计成功。

最终本地产物SHA-256（固定版本1.0.0，未发布）：

| 产物 | bytes / SHA-256 |
|---|---|
| 主JAR | 2530526 / `b99f36ecd41513d32cf9ec2903c56316b0449b858eeb39a62ef844eaad85c2b7` |
| Android AAR | 167922 / `a8b2422e1bdea1ee4755992784cdc4ff516849ada1534b590a015567e8be91a0` |
| 嵌入的裁剪runtime | 297829 / `50a7123fe584f20d71b0c2fa3071bdbff7c5bef635b78f7976c8988d22471ed7` |
| SLA | 495279 / `4413de530fd253a480416a1e10a7b503dcc868fbfdff6a7a6f42035d306486df`，与JNI基线相同 |
| 两平台同一release consumer APK | `4924a155172d3f2d7864ef33bda722a801904b38d4112595a9d2aae58acc7540` |

JVM实际运行证据为本机macOS arm64/Java17，Android为上述两种arm64模拟器。没有真实kernel镜像或实体设备的新支持声明，也没有Windows/Linux执行、远端CI或release signing通过声明。维护者构建仍通过C++ compiler生成同一SLA；运行时不装载native。CI配置已补JDK17/25/21和固定R8 build-tools，但未触发远端工作流。原J1完整结果及R1未闭合发布项保留为沿革。



J2-READINESS-01：用户追问AST／DSL是否承载完整需求，复核源码确认当前CodeRule仅permits MemberOffsetRule、target返回MemberTarget；RulePattern无Exists，Witness无predicateValue且要求offsetBindings非空。G2B的普通predicate／代码形态与闭域absence仍仅设计，未实施。J2完成只表示既有三字段与后端替换验收完成，不表示原需求全集完成；此前“剩下仅发布链路”判断过宽，在此纠正。若1.0.0范围包含用户已提出的旧43499相关形态判定，则先补齐已设计的通用predicate模型／Java与Kotlin入口／报告链路，再冻结公共sealed/record合同；不在本次问答中实施，也不推导新规则。15目标目前只验证PRIO、PID、TGID，其余可表达性未据此获证。


## 1.0.0 发布收尾（R1，暂停；历史上下文）

### Java runtime-only PoC（J1，已完成；J2 前置证据）

用户要求继续裁剪PoC、保持AST/DSL、仅已有PRIO/PID-TGID语义差分及JVM/Android验证，禁止替换正式后端或发布。此授权取代上次仅评估的限制；R1发布/merge继续暂停，其他工作树与已有未提交改动保留。

**J1当前结果（2026-12-26）：隔离PoC实现、JVM/ART执行门及最终实施复审已关闭。** critic与caller均完成只读复审；最后J1C-CLEANUP-01按原关闭条件定点修复并由Lead机械核对关闭，未留阻断。正式AST/DSL与production service/backend不变，无新规则、发布或合并。以下分批设计与失败沿革解释验收形成过程，不把早期NOT_RUN当最终状态。

| 验收门 | 实际结果 | 边界 |
|---|---|---|
| runtime闭包 | 最终167类、267840 bytes；全部major<=61，缺失依赖0、native方法0、禁止宿主类0 | JDK25编译/探索阶段仍引用固定官方JAR；最终JDK17/ART运行不带它们 |
| JDK17原规则/DSL | 23通过、0失败、0错误、0跳过 | 原22规则测试+1 Kotlin DSL测试，Java-only classpath |
| JDK17语义/报告差分 | 4通过、0失败、0错误、0跳过 | 11既有窗口与重复、1024账本边界/poison、open/cancel/error、4输入×3查询完整报告 |
| 同一ART harness的JDK17预运行 | 原始11指令/23pcode及生命周期检查、22规则+1 DSL通过 | 无正式native类可加载 |
| API31 arm64，4096字节页 | 同上，23规则/DSL通过，0失败/错误/跳过，live=0 | `GhostLock_Plugin_API31`，本次emulator-5580，只读AVD的shell ART进程 |
| API35 arm64，16384字节页 | 同上，23规则/DSL通过，0失败/错误/跳过，live=0 | `GhostLock_6_6_16K`，本次emulator-5582，只读AVD的shell ART进程 |
| 异常清理终态 | 4项通过；4个自有子进程均退出；force后join、原失败保留、3个清理动作独立执行、interrupt恢复均通过 | `verifyJavaSleighArtCleanup` exit0，未重跑规则/Android功能门 |

最终runtime PoC JAR SHA256 `4934215e47e83cfbc304b89d26aa281980667c18b14def121e6ca757a4128f04`（不含SLA与engine）；两个ART运行使用同一dex/resources JAR SHA256 `4e4a5efc3c888d071e22060acc344340057248e8264ccef04a05e38565a5be85`，含固定SLA/测试/engine与其依赖，不作为发布体积。push前核对serial/AVD/API/page-size，临时目录此前不存在；完成后只删除本次文件并停止本次实例，adb设备列表为空。无真实内核镜像、正常Android应用沙箱、AAR发布consumer或性能门的新增结论。

重放入口为`engine/sleigh-java-evaluation.init.gradle.kts`，共用`JAVA_HOME=<JDK21> ANDROID_HOME=<SDK> ./gradlew --no-configuration-cache --console=plain -I engine/sleigh-java-evaluation.init.gradle.kts`，首次须有固定`:engine:prepareSleighSource`输入与本机JDK25；顺序任务为`:engine:evaluateJavaSleighRuntime`、`:engine:javaSleighRulesTest`、`:engine:javaSleighDifferentialTest`、`:engine:packageJavaSleighArtProbe`、`:engine:evaluateJavaSleighArt31`、`:engine:evaluateJavaSleighArt35`。所有生成物在engine/build/sleigh-java-evaluation，源码/适配/清单/keep与测试持久保存在engine/src/sleighJavaEvaluation；init未应用到常规构建或发布。

按L级分批：J1a先切断Ghidra宿主bootstrap，证明只读固定SLA内存装载与四字窗口p-code；J1b收敛Java17可编译运行依赖并做中性语义/规则差分；J1c验证隔离Android API31/35 ART及取消/关闭。前一门失败不跳到下一门；不得把上次原包探针或DEX转换算作本批通过。

参考沿用下方R1-JAVA实测及固定上游源码。可复用的是SLA解码、决策树、ParserWalker和p-code emitter；不复用Application初始化、provider单例、文件系统发现、编译器、mtime/锁轮询和全局原型缓存。现有C++ adapter只作差分参照。源代码许可证为Apache-2.0，固定来源与原header/NOTICE保留；不引Joern另一revision或新production依赖。

J1a逐文件范围：扩展显式 `engine/sleigh-java-evaluation.init.gradle.kts`，新增 `engine/src/sleighJavaEvaluation` 内PoC调用代码及可审计适配片段。固定上游源码不写回；Gradle在engine/build内生成带原许可的编译输入（上游SleighLanguage + 精确锚点/唯一匹配的构造器补丁），这是生成的第三方适配输入，不是本库源码备份。先用官方JAR作为编译/运行参照，明确此阶段还不是独立runtime闭包；随后缩减/重新编译，最终产物不得包含Application/编译器/GUI或native后端。

内存构造器只接受当前固定SHA的SLA bytes，长度<=2MiB、解压沿上游MAX_FILE_SIZE上限；显式PackedDecode/Inflater流try-with-resources关闭。构造description只声明AARCH64 LE/64架构，不含field偏移或内核常量。从SLA建立地址空间、寄存器、context描述，不调用文件/pspec读取。每个decoder独占语言可变状态和context；J1a先不用跨调用缓存，每次parse前清除原型缓存，使保留量受单窗口约束。可共享只读表留到有证据再优化，PoC不建池或registry。

调用入口检查所属线程、关闭状态、中断；严格16字节窗口，同一PC内容变更不得复用旧context。上游异常不能经日志折叠成UNIMPLEMENTED成功：隔离适配路径需保留异常类别，发射器输出数<=256/临时变量<=1024，取消在装载、解析、发射边界检查并保持interrupt。J1a首先验证宿主切断，不声称全部取消/预算门已完成。J1b的Aarch64Decoder适配只在隔离classpath注册，生产service保持原状。

验证：固定SLA摘要、无Application初始化/系统属性写入/文件编译，已有11条四字窗口提升；随后与JNI逐项比较InstructionSemantics（含寄存器切片、常量、相对/机器分支目标、符号扩展），再用原规则测试完整报告/不完整证据；错误SLA、关闭/错线程/取消及budget具名失败单独验证。Android阶段使用同一PoC运行时，不能依靠原包或JNI回退。产物身份、实际计数和未运行项逐批回写本节。

```mermaid
flowchart LR
  Upstream[固定上游Java源码和许可证] --> Patch[显式隔离适配片段]
  Patch --> Runtime[只读SLA内存加载与有界decoder]
  SLA[固定AARCH64 SLA] --> Runtime
  Runtime --> SPI[既有InstructionSemantics]
  Native[现有JNI参照] --> Diff[逐项语义差分]
  SPI --> Diff
  Diff --> Rules[已有PRIO PID TGID规则]
  Rules --> Platforms[Java17与API31/35 ART]
```

作者自检：输入/失败/取消/终结与中性SPI合同保持，生成输入有单一固定来源，明确宿主切断与独立闭包是两道不同门，不预建双后端fallback。独立design-critic/caller审查待完成，实施门NOT_RUN。

J1-REVIEW-01：design-critic批准J1a，提醒parse/applyCommits及getPcode两处异常折叠均须在J1b适配前恢复分类，J1a不计typed failure通过。caller指出same-PC窗口身份约束不能弱化为清缓存：同实例同PC同16bytes可重复；同PC改变任何字节必须拒绝并沿现有SEMANTIC_CONTRACT/poison语义；不同实例可用不同字节，不同PC必须重算相对目标。每实例PC-window账本<=1024，清原型缓存不清身份账本。ProcessorContext和PseudoInstruction每窗口重建；ContextCache的lastValue是实例内单项缓存，与原型map分别说明。已停止受影响执行，先关闭原设计歧义，构造器片段尚未编译或运行。

J1a结果：caller已确认关闭，随后`evaluateJavaSleighMemory` exit0。适配SleighLanguage及probe用`--release17`编译，但依赖仍为官方Java25 JAR，运行JDK25，不称Java17独立通过。11条固定四字窗口/23 pcode；11次同窗口重复、1次同PC变更拒绝、1次poison、1次跨owner、1次PC相对目标验证均通过；Application未初始化、System properties未变化。class-load实际来自SoftwareModeling165类、Generic17类、Utility5类、Guava23类及本地4类；无pcodeCPort编译器类。Application仅由probe检测引用，另有OSFileNotFoundException类加载，不误称完全无宿主类型依赖。尚未验证全部预算/取消/typed failure或规则E2E。作者已核对原上游未写回、生成片段保留原许可、production source set/service未改。

J1b依赖收敛设计：用J1a实际加载类定位固定上游outer source作为初始集合，直接引用原路径编译，只有明确适配的文件由Gradle生成补丁输入。JavaCompile `--release17`先暴露源级兼容缺口，官方JAR只作该探索步骤编译参照，不能出现在最终运行classpath。加载轨迹不覆盖异常/取消，因此最终须静态闭包检查和这些路径测试，不能把动态集合当完整依赖。采用现成[R8 classfile输出](https://r8.googlesource.com/r8/+/refs/heads/main/README.md)去除宿主不可达方法，再以[jdeps缺失依赖检查](https://docs.oracle.com/en/java/javase/25/docs/specs/man/jdeps.html)、所有class major<=61、禁包/禁native检查验证独立产物；不手改class版本号、不掩盖缺失依赖。运行时adapter从固定SLA及上游寄存器表映射既有中性节点，直接比较现有JNI，不按expected字段值构造结果。若类型/方法闭包尚未收敛，则Java17门保持未通过，不提前进行Android验收。当前仅依赖收敛子批设计待审，错误分类与中性adapter细化随后独立审查。

J1B-CLOSURE-01：critic要求明确whole-program保留入口，已停止受影响实施并补齐：隔离`RawSleighRuntime`的构造、任意合约内四字window/PC提升、寄存器查询和close是R8 keep root，保留整个入口方法体，禁优化/改名；不以固定向量main作为唯一root。以本库实现的InstructionContext直接调用prototype，避免PseudoInstruction的listing/program宿主职责；额外地址context明确拒绝，AARCH64不接受delay-slot/next2依赖。显式保留中性adapter需要的PcodeOp/Varnode/Register/address访问器；不支持运行时反射发现，SLA bytes由caller提供。最终R8/jdeps只允许重编译源码、已声明第三方依赖与Java17系统库，无官方Ghidra JAR兜底，并在实际JDK17重放。当前机器无JDK17，使用官方固定版本/摘要工具链下载到本module build；不安装或改变系统JDK。上述关闭条件由作者机械核对关闭；原J1a实施复审阻断0。

**当前暂停点 R1-JAVA-01。** 用户追问 SLEIGH/JVM 后，复查固定 Ghidra 12.2 源码确认已有 Java `SleighLanguage.parse`、`SleighInstructionPrototype.getPcode` 和 `SleighCompile`。前序仅比较 C++ 独立引擎、Python wheel 和 SLA 数据，遗漏 Java 实现，JNI 选型的参考项目对照不完整。依 AGENTS §2，暂停受影响的后端发行方案冻结及最终合并，保留 M1–M4 和本地 R1 改动。先补 Java 最小依赖、Java 17/Android API 31 兼容、初始化、资源和失败语义调查，再形成经复审的取舍；不直接替换实现，不推导新规则。

**本次评估执行边界（用户已授权“评估”）。** 只增加显式 `-I engine/sleigh-java-evaluation.init.gradle.kts` 的隔离 Gradle 入口和 `engine/src/sleighJavaEvaluation/java` 调用探针，不接 production source set、service、依赖或发布。固定官方 12.2 release zip（SHA-256 `2c2cd776db3c1f6a097ba418922378ac3649cadd5e844a6f5f088ae628a7be67`），缓存及解包只在 engine/build/sleigh-java-evaluation；不复制上游源码、不修改已有 Ghidra checkout。探针使用已有 PRIO/PID-TGID 指令，先验证 Java p-code lift，记录实际类/模块加载、失败和构建字节码版本；没有实现中性语义 adapter 时不得将 lift 成功称为 KSE 三规则端到端通过。新探针文件是本库调用代码，第三方发行物保持原始 LICENSE/NOTICE，仅评估不再分发。必要工具来自本机 JDK25 和既有 Android SDK。源码静态检查补齐 Java17/Android 缺失 API、desktop 依赖、取消/错误/缓存owner；已足以否定原包直接接入时停止该路线，不为凑ART门修改上游或生产库。

参考调查补充：官方 `SoftwareModeling` 的直接 Java runtime/compiler 可复用，但包级构建依赖不等于实际运行最小闭包；Joern 的 [Maven Ghidra重打包](https://central.sonatype.com/artifact/io.joern/ghidra) 表明 JVM 嵌入已有实践，其固定版本是另一提交，不能当作当前revision或Android兼容证据；官方 [standalone issue #3652](https://github.com/NationalSecurityAgency/ghidra/issues/3652) 讨论独立库维护和上游同步成本，不能据此宣称Java不可用。最终对照原包复用、裁剪Java运行时、现有JNI三条路径，评估结果回写本节，不新增平行计划。

J1B-EXPLORE-02：R8探索入口连续两次失败，依§2停止重试并定位：第一次把Ghidra剩余类误放library，违反library不能继承program的边界；改为探索classpath后第二次仅缺Guava注解。固定上游Generic/build.gradle明确排除了这些compile-only注解，故官方发行包不提供。修正为显式隔离编译输入（jsr305 3.0.2、checker-qual 3.37.0、error_prone_annotations 2.21.1、j2objc-annotations 2.8，均沿Guava固定POM），不使用dontwarn；最终缺失检查仍无官方classpath。源码171份已release17编译成功，未计runtime门。JDK17工具链固定Temurin17.0.17+10/mac-aarch64，官方release资产SHA256 `856059de21518c2ff6eba6126ffc93390affe363c3ee205b3146a3bac3be0aa5`，仅落engine/build。

J1b收敛补充设计：首次R8探索成功后，jdeps暴露了未执行的错误日志、debug logger、XML handler与地址/context辅助类；说明动态集合不足。keep规则继续禁止RawSleighRuntime所有入口优化，允许非入口内部实现做R8标准优化，消除始终为null的debug/override和未使用宿主initializer；所有合法输入仍由保留的入口接收，不能用常量向量替代。错误路径提前纳入本批：SleighLanguage.parse的applyCommits捕获改为保留cause的运行时TRANSLATE失败；SleighInstructionPrototype.getPcode的NotYetImplemented仍为UNIMPLEMENTED，其他异常改抛带cause的失败且不记录日志；SleighParserContext的next2错误与RegisterBuilder重复寄存器错误改抛具名失败，避免宿主Msg依赖。PcodeEmitObjects在每次dump前检查interrupt和256操作上限，避免发射后才检查；预算异常与取消不被外层吞掉。上述均为精确源码锚点补丁，正常决策树/算术不改；close/线程/window账本沿J1a。最终adapter再把异常转换到已有SPI，不新增公共Failure或DSL节点。补充差异待critic审查；静态闭包尚未通过，规则/ART仍NOT_RUN。

J1B-CLOSURE-03：独立R8门两次失败后停止重试并检查真实调用引用：R8在优化前解析方法/字段引用，第一次直接处理完整重编译class时也要求待删宿主signature；改为先以官方classpath作探索类型参照生成中间class，再用仅Java17的最终R8检查，第二次准确暴露UniqueLayout、AddressRangeImpl、SegmentedAddress、DisassemblerContext四个未收敛定义。它们均有固定上游Java源码，加入显式源码清单而非忽略；jdeps只发现其中1项，故不能替代最终R8检查。Pair.isEqual两处由上游单行Objects.equals包装改成直接Objects.equals，去除SystemUtilities初始化，正常语义不变。编译/裁剪中间输入不是验收产物；最终运行与检查不携带官方JAR。补充错误/预算/优化边界设计已由critic通过（阻断0）。

J1B-RUNTIME-04：运行门前两次失败（Gradle JavaExec executable只读属性赋值、随后consumer编译发现R8默认移除checked Exceptions属性），依§2停下定位；已改用setExecutable并显式keep Exceptions，不通过放宽catch或改异常合同绕过。先前静态门实际通过：166 classes、266738 bytes、major<=61、缺失0、native0；该字节数/摘要仅为中间产物，不算运行通过。

J1b闭包运行结果：实际Temurin17.0.17运行隔离JAR成功，11条/23pcode、11重复、线程/关闭/中断/窗口poison等6项生命周期、1错误SLA、1相对地址均通过；宿主类型不可加载且系统属性不变。最终166类，266759 bytes（含Ghidra/Guava许可），major<=61、最终R8无官方classpath、jdeps缺失0、native方法0；依赖模块java.base/java.logging。本结果不是中性语义/规则差分或Android通过。

J1b中性adapter子批设计：仅在现有PoC目录新增`internal.sleigh.JavaSleighDecoderFactory`及差分/生命周期测试，Gradle隔离source set直接编译本库既有SPI，不修改AST/DSL/production service。factory从专用PoC资源读取固定SLA（2MiB上限、try-with-resources），每open独占RawSleighRuntime；寄存器按上游表映射现有43个中性ID，临时变量按单次发射首次出现顺序编号<=1024。LOAD/STORE检查首参空间ID确为默认data space并移除；BRANCH/CBRANCH/CALL仅默认code space的对齐8字节地址成为MACHINE_ADDRESS，p-code相对目标保持unsupported。操作种类/宽度/形状直接复用InstructionSemantics验证；unknown opcode/宽度为UNSUPPORTED_EFFECT，op/temp/账本预算为BUDGET_EXHAUSTED，输入或中性合同不符为SEMANTIC_CONTRACT，parse/emit异常为TRANSLATE_FAILED，缺失/坏SLA为OPEN_FAILED。所有lift Failed按现有JNI poison，Unknown不poison；null/长度错误沿JNI的前置失败不poison，错线程优先、close幂等且不清interrupt。中断保留flag并通过已有OperationStop(CALLER_REQUEST)进入统一取消链（含open阶段），不伪装成Failed/Unknown；致命Error向上传播，open在owner交付失败时finally关闭。

验证入口：一项JDK17差分测试同时显式打开JNI和Java，对已有PRIO/PID-TGID窗口逐个比较完整InstructionSemantics和失败终态；规则任务只有Java factory服务且剔除正式service、native资源/类。直接复用既有SleighRulesIntegrationTest与SleighDslIntegrationTest源码；原fault decorator由Gradle按唯一锚点生成Java版本，仅替换delegate/实际Java存活计数，原文件不写回，不复制规则或修改断言。对已有正例、闭合miss、不完整、冲突、多caller、cancel/cleanup验证；不增加规则。DSL仍编译到同一AST。额外差分报告比较现有三字段的候选/来源/完整性/证明/终态，不只比offset。Android在该JVM门通过后单独细化。此子批待作者/critic/caller审查，未进入实施。

J1B-ADAPTER-05：caller指出坏SLA不能统一OPEN_FAILED，原JNI把长度/摘要身份错误归VERSION_MISMATCH；停止受影响映射并改为专用LanguageIdentityException→VERSION_MISMATCH，缺失/读取/其余构造失败→OPEN_FAILED，补两类open断言。critic指出默认空间来源接线未写明：Raw新增只读codeSpaceId/dataSpaceId，分别来自language.getDefaultSpace/getDefaultDataSpace，并作为keep root；禁止硬编码或从首操作反推。原分类歧义由此取代，API/AST/DSL不变。

J1B-ADAPTER-06：规则门前两次失败后停下定位：init脚本资源目录File?类型需显式非空；随后adapter编译无法解析RuntimeFault.Code，因为R8只保留Exceptions而未保留InnerClasses。已补InnerClasses/EnclosingMethod/Signature，保持Java源调用合同；不是放宽测试断言。生成Java decorator同时移除原wire-only parse shim，规则classpath剔除正式adapter类和native资源。

J1b规则/差分结果：实际JDK17的`javaSleighRulesTest`复用原测试22规则+1 DSL，23通过/0失败/0错误/0跳过；`javaSleighDifferentialTest`4通过/0失败/0错误/0跳过，包括11窗口完整中性对象与重复、1024窗口账本及poison、identity/read/cancel/fatal分类，以及4组输入×3查询的完整报告等值。首次报告差分失败因测试两次创建不同ArtifactSource根身份，修为相同caller-owned source分别开新lease后通过，保留全部report字段比较而非删掉provenance。当前runtime 167类267700 bytes；本轮未动生产AST/DSL/backend。

J1c设计：显式init脚本新增ART包与运行入口，源码仍仅PoC目录。使用既有D8（build-tools37）min-api31将已闭合Java runtime、剔除native的engine、Java adapter、原23规则/DSL测试及必要JUnit断言/Kotlin库装成隔离dex JAR；main直接执行原测试方法与before/after，失败抛出且退出非0，不把D8成功算运行通过。先用JDK17运行相同main证明测试入口，再在API31与API35/16KiB arm64 AVD用[AOSP app_process](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/cmds/app_process/app_main.cpp)启动独立ART进程。JAR内保留SLA/service/身份/许可资源，校验无so/dylib/正式NativeBindings/SleighDecoderFactory；进程内也断言正式native类不可加载。该门证明ART shell进程下Java provider/规则/DSL，不声称Android应用沙箱、APK/AAR/consumer发布验证或真实kernel/device支持。

API31前置适配：自有constructor使用的[HexFormat](https://developer.android.com/reference/java/util/HexFormat)始于API34，改为固定小写hex循环；adapter使用的[InputStream.readNBytes](https://developer.android.com/reference/java/io/InputStream#readNBytes(int))始于API33，改为最多2MiB+1的分段read并逐块检查interrupt、零进展直接失败，保留try-with-resources。不增加desugar库，不用api35成功冒充api31；其他缺API按实际ART失败定位。每个AVD以read-only/no-snapshot启动，不改现有镜像；只往本次/data/local/tmp/kse-java-sleigh-poc写生成JAR及执行，结束仅停本次启动实例；serial/API/page-size和实际计数回写唯一计划。owner/cancel继续跑原规则资源计数断言，并运行Raw探针的关闭/线程/interrupt/身份项。JVM差分回归只因两处兼容适配重跑一次。J1c待独立critic批准。

J1C-CLEANUP-01：最终critic指出ART finally忽略rm/rmdir/emu kill退出码，某次调用抛异常会跳过后续终结，force后也未join；依§6暂停关闭J1并定点修复。现在每个已确认owner独立尝试、逐项检查退出码、保留原失败并附加cleanup suppressed；无原失败则cleanup失败使门失败；本次Process无论adb结果都destroy/force并等待确认退出，临时清除interrupt仅为完成join，随后恢复。adb wait子进程也走同一终结路径。只增加4项清理故障验证，不重跑规则/语义门；原两平台功能通过仍有效。

清理关闭证据：初次force fixture使用读stdin的cat，destroy关闭stdin后自行退出，未命中强制分支；改为忽略TERM且不依赖stdin的单进程fixture。`verifyJavaSleighArtCleanup` exit0，4项全部通过，实际forcedJoin=1、ownedProcessesExited=4、primaryPreserved=1、independentActions=3、interruptPreserved=1；git diff --check通过，adb列表为空。按critic授权的精确机械关闭条件关闭J1C-CLEANUP-01。后续生产后端选择/产品化设计仍须单独批准；本轮停止验证，不继续发布收尾。

### R1-JAVA 评估结果与建议（2026-12-26）

结论：Java SLEIGH 的核心提升能力已实测可用，值得做 runtime-only 裁剪；官方原包不适合直接替换本库 Java17/Android API31 后端。无需从 C++ 重写解码器，也不因已做JNI而排除Java。此次只评估，正式后端保持原样；后端最终选择及1.0合并仍待用户裁定和对应实施设计。

**可重放输入与范围。** 官方 zip 为上方固定 SHA；源码 revision 为 `8ca9077040cc43cd790babcfccf19475622a3e9a`。探针、Gradle显式入口分别位于 `engine/src/sleighJavaEvaluation/java/.../JavaSleighProbe.java` 和 `engine/sleigh-java-evaluation.init.gradle.kts`。调用 `SleighLanguage.parse` → `PseudoInstruction.getPcode`，使用现有两组11条指令，检查4字节长度、非空、无UNIMPLEMENTED、3 LOAD/3 RETURN。只验证原始p-code，不声称operand逐项等价、偏移提取、provider/AST/DSL端到端。探针源码和本节持久保留；下载、解包、class-load日志、DEX均为可再生engine/build输出。显式入口不进入日常构建、生产依赖、service或发布。

| 检查 | 实际结果 | 能证明什么／限制 |
|---|---|---|
| `evaluateJavaSleigh`，JDK25，官方Framework JAR集合 | exit0；1次探针成功，11/11条提升，0 UNIMPLEMENTED；23个p-code op | 49个可用JAR共42,028,899 bytes，仅14个实际加载；不是全部指令语义覆盖 |
| `evaluateJavaSleighReduced` | exit0；1次成功，11/11条，23 op | 14个JAR共16,779,670 bytes可运行；这是已验证的可用集合上界，不是严格最小闭包 |
| `evaluateJavaSleighPinnedLanguage` | exit0；1次成功，11/11条，23 op；装载前后核对SLA摘要 | 使用当前JNI后端同一份 `4413de53…486df` SLA（495,279 bytes），排除必须改语言数据的假设；未做完整Java/C++语义差分 |
| `evaluateJavaSleighJava17Sources` | FAILED：3个上游初始化源码产生5个 `SequencedCollection` 未找到错误 | 不修改源码仅设置release17不可行；官方关键class major69，原JAR也不是Java17二进制 |
| `evaluateJavaSleighDex`，build-tools37.0.0，min-api31/compile37 | D8任务成功，有旧第三方JAR InnerClasses/EnclosingMethod提示；同次Gradle总exit1来自上述Java17任务 | Java25字节码可以经当前D8转换，不能以字节码版本否定Android；未运行ART、R8和API31解析/提升 |
| API/加载追踪 | 本次无AWT/Swing类加载；Docking仅`ghidra.docking.settings.Settings`；JDK desktop模块仅观察到`java.beans.PropertyChangeEvent` | [PropertyChangeEvent](https://developer.android.com/reference/java/beans/PropertyChangeEvent)自Android API3已有，不是Android阻断。[SequencedCollection](https://developer.android.com/reference/java/util/SequencedCollection)自API35加入，当前API31需回移植或单独验证desugaring；不新增此依赖 |

执行命令使用本机JDK21启动Gradle、工具链JDK25运行探针，设置既有ANDROID_HOME；共同前缀为 `./gradlew --no-configuration-cache --console=plain -I engine/sleigh-java-evaluation.init.gradle.kts :engine:<task>`。Java17源码探针要求先有已核验的 `:engine:prepareSleighSource` 输入；pinned-language探针要求已有M4/R1生成、摘要匹配的SLA。前三次实际探针共3次成功/0失败，每次11条；不把33次指令执行当33条不同测试或三字段结果。Java17失败保留，不改写为PASS；原包直接复用路线据此停止，不为凑ART门另开移植。

**运行时观察。** 首次完整探针发生自动SLA重编译，整个初始化约2264ms；第二次加载已有SLA约517ms；固定KSE SLA约500ms，11条提升分别约12/12/15ms。均为单次观测，含Ghidra应用初始化，非稳定基准，不能与JNI宣称性能优劣。官方SLA摘要为`7d48076e…4c5`，与KSE由C++编译器生成的摘要不同；两者不可冒充同一制品。固定SLA探针已单独验证KSE字节未被Java重新编译替换。

**调用与owner对照。** `Application.initializeApplication` 使用进程静态实例、写headless/single-jar系统属性、初始化全局ID/错误显示，且重复初始化抛错；`SleighLanguageProvider` 是单例，语言和失败缓存持续存在。`SleighLanguage` 持有`ConcurrentHashMap`原型缓存及contextcache，当前parse路径未见本库所需容量门。文件装载还会扫描ldefs/pspec/slaspec、以最多100ms间隔等待锁，按mtime自动编译。上述是Ghidra桌面宿主合理职责，但不应原样引入KSE每次调用owner、确定阶段和固定资源身份。`getPcode` 对异常记录日志后返回UNIMPLEMENTED，适配时必须保留不完整/失败区分，不能转成空操作成功；文件路径也不能透入本库报告/日志。取消须在有界读取/解析/发射阶段响应，不能沿用锁轮询作为本库任务调度。

| 路线 | 复用收益 | 必要成本／本次判断 |
|---|---|---|
| 官方/Joern原包直接依赖 | 已有Java runtime/compiler，可在桌面JVM嵌入 | 官方Java25及宿主初始化与现合同不合；Joern是另一revision且整包重打包，不能直接解决API31和owner问题。本次不选为直接替换 |
| 固定上游源码，抽取只读SLA → p-code Java运行时 | 复用决策树、ParserWalker、p-code emitter；同SLA实测可用，可免JNI和按OS/ABI发包 | 有希望，建议作为下一独立PoC。需最小编译依赖闭包、Java17/API31适配、显式资源/缓存owner、具名失败、许可证/差分与升级维护；本次未实现，不能称已可发布 |
| 保留现有C++/JNI | 已有正式PRIO/PID-TGID、API31/35、R8验证基线，约208行自有native adapter；当前host dylib590,080 bytes、Android so1,146,720 bytes（未压缩） | 可作为1.0近期备选和Java差分参照；继续承担平台构建/打包/装载成本。已有投入不是排除Java的理由 |

下一PoC的最小验收建议：不改变AST/DSL/报告合同；同一SLA与既有指令 → 中性`InstructionSemantics`逐项差分 → 既有PRIO/PID-TGID规则输出与不完整证据一致 → Java17和API31/API35运行、取消及资源终结。当前probe的MemBuffer提供函数剩余字节、使用TaskMonitor.DUMMY；下一步须先收紧为KSE四字窗口并补取消，不能把现有probe当这些合同的证据。经验证的只读语言表可共享，可变context/prototype缓存须明确容量、线程和调用owner，不要求每次调用复制整包。仅在这一步成功后，决定是否替换production adapter。现阶段不新增双后端fallback、runtime选择API、通用SLEIGH平台或新规则。260个可映射的已加载上游外层源码、约55,965行仅反映本次路径涉及的源文件规模（含大量未执行方法），不是最小移植量/需修改行数，不能据此给精确工期。

```mermaid
flowchart LR
  SLA[同一固定AARCH64 SLA] --> Java[上游Java SLEIGH · 提升已实测]
  SLA --> Native[现有C++ JNI · 生产基线]
  Java -. 待PoC适配 .-> Neutral[中性InstructionSemantics]
  Native --> Neutral
  Neutral --> Rules[既有AST DSL与统一规则求值]
  Rules --> Reports[PRIO PID TGID终态与证据]
```

独立评估设计、结果design-critic及caller/owner复审均已通过（阻断0）；通过仅关闭评估交付，不授权生产替换。caller提出的四字输入窗口、只读表可共享和可变状态owner要求已加入下一PoC验收。R1-JAVA-02：依用户“评估”仅新增隔离探针；官方Java实现漏查已补实测，原包不适配不能外推为所有Java方案不可行。最后定点补强展开后JAR/语言资源与官方ZIP一致性检查，`prepareJavaSleighEvaluation`独立exit0；`git diff --check`通过，不重复已足够的提升检查。

源码证据：[Java 运行时](https://github.com/NationalSecurityAgency/ghidra/blob/Ghidra_12.2_build/Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/SleighLanguage.java)、[p-code 生成](https://github.com/NationalSecurityAgency/ghidra/blob/Ghidra_12.2_build/Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/SleighInstructionPrototype.java)、[Java 编译器](https://github.com/NationalSecurityAgency/ghidra/blob/Ghidra_12.2_build/Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/pcodeCPort/slgh_compile/SleighCompile.java)。固定版本整项目的 compiler/min Java 为 25；SoftwareModeling 依赖 Project/Graph，Graph 依赖 Docking。Java 实现存在不等于可原样作为 Java 17/Android 独立库，最小依赖及 ART 验证尚未完成。下表原 JNI 取舍须由本次调查补齐后重定。

R1 中间状态：版本、构建、签名、consumer 和 CI 脚本已有未提交修改。首次验签入口因 task 配置上下文失败已修；第二次生成两个 publication 签名后，公钥验签 GnuPG 进程 exit 2，根因未定位，不能计为通过。连续两次门失败后已停批；最终完整回归、空白 consumer 和 ART 尚未完成。调查期间不继续提交或合并这些未验收变更。

用户授权按1.0.0修通CI、审查冻结公共API、补齐签名及Java/Android独立consumer，并先合并main。本批取代此前“禁止commit/merge”的执行限制，仅授权为本次合并所需的提交与本地merge；不触发Maven/GitHub Packages上传、tag或GitHub Release。用户随后询问SLEIGH预编译库，调查结论纳入下表，不改变三字段及无新规则边界。

**基线与范围。** Code工作树为codex/code-main-design，原基线c7f22534；main新增的GitHub Packages与softprops已通过1979f95合入工作分支，M1–M4保存于8f29c36。main尚未快进，旧研究树保持冻结。R1设计审查通过，签名验收失败后的状态以上文为准，最终consumer/ART/实现审查未完成；M4结果仅为基线。

**1.0.0公共合同。** 文档支持的Java façade/immutable object model及Kotlin DSL公开使用方法（含ScopedExpr和builder）作为1.x兼容基线；明确排除internal包、@InternalEngineApi、@hidden内部桥及Kotlin internal生成入口；逐入口检查输入、结果、失败、取消、线程与资源owner。Java继续同步终态返回，DSL仅构造同一AST，默认空Code规则不变。现有record组件、构造器、sealed允许子类和enum集合冻结；未来若新增节点/枚举破坏调用者穷举、改变record形状或已有语义，必须新的major，不能用“功能新增”规避。向后兼容的新工厂/重载/新目标规则可按minor推进。运行时搜索预算/native wire/缓存为内部实现；搜索预算调整只能形成具名不完整结果，不能产生伪成功。公共构造接受域（包括AST深度/节点/变量及proof/witness集合上限）和拒绝语义属于兼容合同，不得以内部预算为由静默收紧既有合法输入；report不定义持久化wire，不保证跨版本proof列表逐字节相同，仍保证语义和完整性合同。公开Javadoc和现有规则/证据指南是合同入口，新增1.0.0双语release notes说明从0.1.0迁移、minSdk31和实际平台；不增加未来predicate/十五字段API空壳。独立caller按Java与Kotlin两条真实编写/消费路线审查冻结是否可接受。

### 来源对照与取舍

| 官方/成熟来源 | 具体调查与可复用机制 | 本批设计评价与差异 |
|---|---|---|
| [Ghidra 12.2 native构建](https://github.com/NationalSecurityAgency/ghidra/blob/Ghidra_12.2_build/Ghidra/Features/Decompiler/buildNatives.gradle)、[pypcode安装](https://api.angr.io/projects/pypcode/en/latest/guide.html#installation)、[ghidra-sleigh](https://github.com/patacca/ghidra-sleigh) | 官方sleigh/decompile是NativeExecutableSpec；pypcode有Python wheels；ghidra-sleigh供应预编译SLA数据 | 原调查漏掉Java实现。上述预编译包不是现有JNI的直接替换，但不能据此排除JVM复用；原“继续JNI”取舍由上方R1-JAVA评估取代，发布冻结保持暂停 |
| [GitHub hosted runners](https://docs.github.com/en/actions/reference/runners/github-hosted-runners) | macos-15为arm64；该虚拟机不支持嵌套虚拟化 | CI/publish改用macos-15构建当前平台矩阵；不为迁就Ubuntu临时扩充Linux后端。host与AAR/consumer构建进CI；实际arm64 ART沿现有本地API31/35只读AVD验证，不把hosted runner编译当ART通过 |
| [Gradle signing](https://docs.gradle.org/current/userguide/signing_plugin.html)、既有nmcp1.6.2 | sign(publications)覆盖制品及发布元数据；CI内存key、本地GnuPG agent均为既有能力 | 继续Gradle signing/nmcp，不造签名器；显式kse.signingBackend=gpg才用本地agent，默认沿CI内存注入。已登记指纹是身份权威，使用其公开证书验证实际签名；私钥不导出、不写仓库或日志 |
| [SemVer](https://semver.org/lang/zh-CN/)、Gradle发布/既有isolated samples | 1.0确立公共合同；Maven consumer按固定坐标独立解析 | 复用现有Java/Android样例和M4摘要检查，以空白Gradle home验证最终1.0.0；不要求所有未来规则完成，不将本地staging当已发布版本，不用project/includeBuild替代 |

### R1a 原拟构建、身份与冻结落点（受R1-JAVA暂停约束）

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

作者自检已沿source身份→build→signature→staging→独立解析→公开调用→结果→main检查；签名owner不变，调用者零native工具依赖，CI和本地ART分层，上传不包含在本次动作。独立发布design-critic已通过（阻断0）；caller指出内部桥排除和公开构造接受域两处歧义，已在上方原合同定点澄清，caller已复审确认关闭，阻断0。按现有用户授权实施，无额外确认层。

沿革 R1-API-01：独立caller要求排除内部桥并冻结公共构造接受域，直接修正合同，不新增接口。R1-GIT-01：已提交M1–M4为8f29c36并合并main为1979f95；保留GitHubPackages与softprops，main尚未快进。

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

J2-BUILD-01：正式 runtime 构建入口两次失败后停止门重试并定位。首次是 applied Gradle script 不继承主脚本插件 classpath，改用脚本显式 buildscript 固定 Shadow；第二次是产物尚未解包时 CopySpec provider 在依赖解析阶段枚举 Guava JAR，属于任务输入时序问题。修正为发行包内固定 Guava 路径、由 prepare 任务先解包并核验；不放宽内容／摘要核验。两次均未执行 runtime 行为门，不计为语义失败。
