# Kernel Symbol Extractor 设计与审查原则

> 本文定义作者自检和非作者 design-critic 的判断方法，不增加审批层。触发与授权以根目录 `AGENTS.md` 为准。

## 1. 从真实 consumer 推导设计

设计先说明当前 consumer 怎样调用：入口、输入、返回／副作用、错误、取消、资源 owner 和终态。再推导必要 API、模块和
adapter。现有实现是证据，不是需求来源；测试便利和“以后可能用”不能单独证明生产抽象。

首个可执行的 consumer 证据来自只解析 staging Maven 坐标的 Java 与 Android 隔离样例。downstream consumer 的 production
provider/API 由 downstream consumer 自身计划批准。独立库禁止依赖 downstream consumer class、manifest 或 caller-owned data
paths。

## 2. 范围与取代

- 改计划前从 `docs/plan/MASTER-PLAN.md` 定位唯一活动计划。重复内容并入；被推翻内容在原入口留迁移／取代指针，不保留两份活动正文。
- 区分本批承诺、后续需求和待裁定。当前批不实现某后续目标仍能独立验收时，只记录触发与 owner，不提前冻结接口。
- 已批准承诺不能悄悄改成后续以躲过 gate；移出必须记录用户裁定、影响和重访触发。

## 3. 设计选择

- 在保持相同用户结果、失败语义、资源终态和依赖方向的方案中，选择直接、低耦合方案。
- 新 interface/adapter/registry/worker 必须隔离真实平台、ownership 或当前复用边界；单纯转发一次调用且没有独立责任时应合并。
- library/public API 与实现分离是必要边界；把每个 parser 再拆成公共 module、动态 plugin 或 callback DSL
  需要真实第二变化轴，不能凭“更通用”预建。
- 保留复杂机制时，在原计划说明直接方案为何不足、主要代价和风险；不填写机械 CBN 表，不虚构数字。

## 4. 作者自检

正式送审前，作者直接检查并修正原交付：

1. 最新用户裁定是否取代旧入口，旧实现路径是否真的停止生效；
2. API／owner／lifecycle／failure 是否从真实 consumer 用法推导；
3. library 是否泄漏 downstream consumer、consumer-specific business rules、caller-owned schemas 或 Capstone native
   implementation；
4. Maven version、descriptor/model object revision、caller-owned serialization边界、artifact checksum/signature是否各有单一含义；
5. 验证矩阵是否覆盖行为、边界、失败和 publication identity，且没有提前把未运行项写成通过；
6. 本批范围与明确保留是否一致，是否偷做后续平台／consumer。

自检只处理本次差异，不另建报告，不替代 independent critic、用户批准或实现门。

## 5. 独立 design-critic

critic 必须非作者、只读，不编辑计划、不跑产品门。首轮按本批需求、consumer、关键可行性、公共合同、owner/lifecycle、失败语义、Maven
identity 和验收方法检查；只因具体矛盾扩读。

阻断必须同时包含：

`问题 ID｜级别｜位置／证据｜对本批批准或安全的具体后果｜关闭条件｜需 critic 复审或 Lead 可机械核对`

规则编号、模板缺项、尚未实现、个人偏好或建议本身不构成阻断。关键平台能力若未经证实且决定架构，可要求最小来源证据／实验；不得借此提前实现整批。

无阻断时只写“可进入对应批准 gate；阻断 0”，并说明未覆盖的实现、发布、真实镜像和设备结论。机械修复按 critic 原条件由 Lead
核对关闭；实质设计变化再定点复审，不无条件追加整轮 PASS。

## 6. 验收设计

- 黑盒从 public API／Maven consumer 断言返回、错误、状态和副作用；白盒按 parser/provider/reconciler/native 结构选择分支、条件和路径覆盖。
- expected value 来自已识别 corpus／需求，不由被测实现重算自证。
- 编译成功只证明编译；AAR/JAR 存在只证明产物存在；library report、调用者配置消费、设备端到端行为分层关闭。
- conflict、请求或库版本不匹配、missing native classifier、bad signature/license metadata 和 cancellation
  均须有明确拒绝或失败预期；不同来源是否同核由caller保证。
