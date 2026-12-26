# Kernel Symbol Extractor 路线图

[English](ROADMAP.md) · [项目首页](../README_ZH.md)

## 自动生成提取规则

我们的目标是让你只需提供 `boot.img` 和字段名（如 `task_struct.prio`），就能查到偏移，并看到结果来自哪些指令。

- [ ] 根据本地源码和编译参数生成规则，先从 [Android 5.10 ARM64 的三个示例](../samples/code-rules/README.md) 开始。
- [ ] 根据内核版本和构建号匹配 Android GKI 源码。
- [ ] 按机型和固件版本查找厂商公开的源码。
- [ ] 自动找到访问该字段的函数，在目标镜像中交叉验证偏移。

## 交互式终端

- [ ] 在终端里选择文件、编辑查询、对比冲突结果的来源。
- [ ] 将查询保存为 JSON，供[命令行脚本](guides/cli_ZH.md)重复运行。
