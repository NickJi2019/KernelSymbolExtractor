# KSE `if` 检查盘点：当前源码 AST 清单

## 快照范围与方法

- 快照：KSE `HEAD b5b0c31` 加当前工作树修改与未跟踪的迁移后源码；源文件清单含 `262` 个文件。内容 SHA-256 仅用于复现/检测快照漂移，不作为任何库行为证据。
- 范围：Java/Kotlin/KTS/C/C++ 与头文件；排除 `build/`、`bin/`、`generated/`、`.gradle/`、`.cxx/`、第三方/vendor、文档、Git 元数据。KTS 用 Kotlin grammar 解析；Gradle 脚本单列 `build`。
- 文件按角色：main 179，test 69，build 8，sample 6。扩展名计数：`{'.kts': 8, '.java': 190, '.cpp': 1, '.kt': 63}`。
- Tree-sitter 抽取 `2721` 个语法节点：`if_statement`（Java/C++）与 `if_expression`（Kotlin/KTS）。原始词边界扫描得到 2728 个 `if` token、出现在 2723 行；这两个文本数包含注释/Javadoc 等文本，不作为语句数。
- 对 2,728 个原始 token 逐个按 UTF-8 byte offset 与 AST `if` 节点起点对照：2,721 个与 AST 节点一一对应，剩余 7 个均为注释/Javadoc 文本（`ArtifactSource.java` 5 个、`BtfDataFillBridge.java` 1 个、`ByteChunk.java` 1 个）；没有未匹配的字符串 token。
- 解析覆盖 `262/262`；有 16 个 ERROR/missing AST 节点分布于 5 个文件。完整位置与片段在 parser summary；逐个将原始 `if` token 位置与所有 ERROR/missing 节点范围比较，范围内 token 数为 0。因此这些解析错误没有藏住额外的 `if` token；它们仍作为解析覆盖限制记录。

## 输出文件

- [`if-check-audit-source-manifest.jsonl`](if-check-audit-source-manifest.jsonl)：每个源文件记录 `path` 和 `sha256` 两个字段；其中 2 条测试源码路径已脱敏；保留的 SHA-256 指向脱敏前快照。当前源码漂移和复现状态为 `NOT_VERIFIED`，这些条目不能用于当前 checkout 的路径级重算。
- [`if-check-audit-inventory.jsonl`](if-check-audit-inventory.jsonl)：每个 AST `if` 节点一行，含文件、哈希、角色、精确 byte/line/column span、最近函数/类 scope、条件、then/else 直接分支片段、解析错误重叠状态，以及逐节点注释（条件作用、受控操作、删除条件后的反事实、崩溃必要性、语义角色和审查状态）。当前 2,721 行均有注释；没有 `PENDING_REVIEW`。
- [`if-check-audit-parser-summary.json`](if-check-audit-parser-summary.json)：解析器版本、范围、分组计数与错误节点明细。

## 反事实与分类规则

“必要 iff 移除检查会 crash”按公开调用边界判定：仅当**删除该条件**后，有实际可达输入会使非预期异常或原生 fault 逃出公开调用时，`crash_necessary=YES`；若异常未捕获，它可能导致当前调用线程或进程失败。该定义不声称每个逃逸异常都会终止整个进程。如果异常在库的预期边界内被捕获并转成 typed `Failed`、拒绝或诊断，崩溃必要性为 `NO`，但可标记 `semantic_role=VALIDATION_OR_FAILURE_CONTAINMENT`。如果分支改变候选、输出、fallback、资源边界、错误类型或取消响应，但不造成异常/fault 逃出公开调用，标记 `NO` 并解释语义影响。

守卫式条件的反事实是移除该 guard 后继续执行；`if/else` 语义分支的反事实要说明移除/折叠条件后哪一侧操作会被错误执行或丢失。`unknown` 不得静默写为 `NO`：若调用链或输入可达性无法闭合，应记 `UNRESOLVED` 并列出缺证据。普通参数错误、格式拒绝、资源上限和业务选择都不自动算 crash guard。

## 注释状态与初步结果

所有 2,721 个节点都按 ID 精确覆盖一次，没有重复、遗漏、额外 ID 或空注释；冻结清单共 262 条；原始审计时记录的哈希保留不变。原始生成时漂移核验为 0；脱敏后当前源码漂移和复现状态为 `NOT_VERIFIED`。清单中 29 条历史测试记录以 redacted excerpt 表示，其 SHA-256 与跨度指向脱敏前源文件，不是当前源码的精确代码清单，也不可作为可运行片段。这 29 行沿用脱敏前的审查分类；因对应条件和分支已省略，其分类目前不能独立审计。按当前清单 `annotation.review_state` 计数：2,110 条为 `STATIC_DRAFT`（AST/源码跨度辅助的静态注释，尚未逐项独立复核），611 条为 `MANUAL_STATIC_DRAFT`（逐项阅读条件和直接分支并撰写反事实，尚未独立复核）。这些状态不代表测试或产品行为验证已经执行。

当前崩溃必要性分类为 `YES=7`、`NO=2,292`、`N/A=418`、`UNCERTAIN=4`。`N/A` 表示普通选择、投影或输出分支，不是崩溃守卫；`NO` 可包含重要的格式、状态、范围、取消或失败语义，但移除该条件并没有已证明的未捕获异常越过调用边界；`YES` 是已给出可达反例且异常/故障越过公开入口的七项：两处 native decoder 分配失败、`KernelScan` provider 空返回、`CheckedExpression` 不同子类型，以及 `SupportStructure` 的空参、列表长度和 record component guard。独立复核纠正了 scalar component fallback 和 exact-name kallsyms 分支的反事实；每个最终反事实和源码位置见清单行。

四项 `UNCERTAIN` 不计作 `NO`：其中三项来自 JNI 新建数组/类查找失败时的 ART 异常行为，一项来自 Capstone post-index operand 可达性尚未闭合。原先四项测试辅助 bytecode/source reader 边界已逐项检查并归为 `NO`：它们只影响测试转换/fixture；EOF guard 移除可能令 profiling harness 忙等，但没有证明异常或 native fault 逃出公开调用。

抽查还确认，`SymbolEvidenceProvider` 的 `.single()`/`!!` 守卫若被绕过，在公开抽取调用中会由 `SymbolExtractionCoordinator` 捕获为 `INTERNAL_INVARIANT`，所以这些守卫是受控失败/语义保护，不是 crash-required。AOSP v6.1 kallsyms 的 `kallsyms_seqs_of_names` 可合法位于 markers 与 token table 之间；对应 KSE adjacency 检查会拒绝这种有效布局，属于结果覆盖/正确性问题，崩溃必要性为 `NO`。外部 callback 抛出 `Error` 的逃逸路径必须和具体条件删除反事实分开：没有对应 if guard 反事实时，不计入任何 if 的 `YES`。


## 定向复核范围与边界

独立定向复核的 8 条 failure-containment 行已从 `N/A` 改为 `NO`：删除这些 guard 会让局部 NPE/索引异常发生，但对应的 BTF、输入清理、SourceReader 或 projection coordinator 会将异常转成 typed failure；它们不是普通选择分支，也不是逃逸崩溃。逐项反事实在清单中，ID 为：

- `b486b85fc5de6e37cbf5e41e`、`eef748895589c99de8e36bf2`：BTF 两个缓存窗口读取。
- `0f04cfd31b9b7ac0dedaba39`、`7293518153d3b92a3087f130`：`ScratchImage` 创建清理和异常合并。
- `2a882ecb9e9d6568d47df02e`、`4f71d9f59314f62cf362a61a`、`40088c1ec00e5f6d6c316e98`、`8453e585666bf8430e7affad`：`SourceReader` 关闭与 suppressed exception 处理。

修正了 guarded then-body 被误写为“删除后跳过”的 6 条反事实：`KernelExtractors.java` 的 candidate/miss/unavailable 首分支 `7ed323f8aa4dfee4e1cda4b3`、`d491e5b489d870b770e4167a`、`7cb1d96dec3428645ac5428f`；`KernelScan.java` 的 VALUE 记录 `6e94d19d9cfd2c4dfdb2fac5`；以及 `KernelAnalyzer.java` 的 evidence source 读取 `e70d37f62ba57ce4418d9026` 和 physical-region 解析 `db77856921da01b208061880`。这些行保持 `NO`：若删除 guard 使局部索引/类型异常发生，projection、scan 或 analyzer 的公开异常边界会将其转成失败结果；`KernelExtractors` 的首个 matched guard 则会把空列表错误送入 CANDIDATE 分支并破坏 state/evidence 对应关系。

曾报告的 `162` 条高风险候选撤回：独立复核无法从已公布的规则重现该数量。按下面严格筛选当前可复算的清单记录得到 **78** 条（main 59、test 19、sample 0、build 0）；另有一个脱敏摘录行保留了脱敏前被选中的 ID 和 `NO` 分类，但其条件及分支已省略，无法按规则复算，因此历史摘要仍列出 79 个 ID。筛选只定位静态候选，不能说明每个访问都由同一条件支配，也不代表候选已逐项人工审完；清单中的 `review_state` 保留逐行审查深度。该脱敏行的预先评估沿用脱敏前结论，当前不可独立审计。

```python
terms = ("null", "size", "empty", "index", "offset", "length", "count")
condition_comparison = re.compile(r"==|!=|<=|>=|<|>")
branch_access = re.compile(r"!!|\.get\(|\.single\(\)|\.length|addSuppressed")
selected = []
for row in rows:
    if row["annotation"]["crash_necessary"] not in {"NO", "N/A"}:
        continue
    condition = row["condition"]
    branches = "\n".join(row.get(key) or "" for key in ("then", "else"))
    if not (any(term in condition.lower() for term in terms)
            or condition_comparison.search(condition)):
        continue
    if branch_access.search(branches):
        selected.append(row)
```

此轮逐项确认了全部 7 条 `YES` 和 4 条 `UNCERTAIN`，并根据独立清单修正上述 14 个风险行；其余 79 候选中未被点名的行继续保持原有审查状态。4 项不确定仍是：Android ART 对 2 处 null `jarray` 传入 `SetLongArrayRegion` 和 1 处 null `jclass` 传入 `ThrowNew` 的行为未在目标 runtime 验证；Capstone last-operand post-index 可达性未由版本固定的输出探针或完整源码证明闭合。外部 callback 抛出 `Error` 的路径不是删除这些 if 条件的反事实，不计入 `YES`。
