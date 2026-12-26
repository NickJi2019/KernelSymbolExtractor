# 早期开发记录

历史快照为 Git 提交 `a2f9d4ba2947cc952af8b70ae08523e64f18aac1`。
在仓库根目录使用以下命令即可阅读旧版计划，无需切换分支。

```sh
git show a2f9d4ba2947cc952af8b70ae08523e64f18aac1:docs/plan/kernel-symbol-extractor-plan.md
```

替换命令中的文件路径即可查看其他资料。

| 内容               | 快照内路径                                              |
|--------------------|---------------------------------------------------------|
| 历史进度与设计     | `docs/plan/MASTER-PLAN.md`                              |
| 早期批次索引       | `docs/plan/previous-plan-index.md`                      |
| 开发快照间的变更   | `docs/release-notes/unreleased-0.x.md`                  |
| 条件审计与原始清单 | `docs/analysis/if-check-audit_ZH.md` 和同目录的清单文件 |
| 指令分析研究       | `docs/analysis/local-lifter-comparison_ZH.md`           |

## Code集成与发布脚本沿革

`b7d3d22`保存Java SLEIGH、predicate、CLI和输出选择合入main时的源码与完整阶段记录。后续T1删除自定义publication／consumer／模拟器验证包装，历史实现仍可通过`git show b7d3d22:<path>`查看，不恢复为当前执行入口。现行构建命令见[维护者指南](../../CONTRIBUTING_ZH.md)，状态见[唯一计划](MASTER-PLAN.md)。
