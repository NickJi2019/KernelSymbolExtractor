# 从输入到查询结果

[English](extraction-model.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

假设你想知道内核镜像中某个类型占多少字节。你已经知道要读取哪个文件、要查什么。
这个文件可能同时包含符号表和类型元数据，也可能两者都没有。

1. **提供输入字节。** `ArtifactSource` 打开一个读取租约，保证租约有效期间读到的内容稳定。
   `KernelSource` 把读取方式和输入类型组合起来。声明输入为 Android 启动镜像或原始 BTF 等类型后，KSE 就知道如何解析这些字节。
2. **创建带类型的查询。** 保留 `FactQuery.typeSize("timespec64")` 返回的对象。
   它描述要查的内容，也决定了 `report.result(query)` 的返回类型。
3. **决定由谁管理资源。** 直接提取时，库会自动准备并关闭资源。
   如果想在多次请求中复用同一份 Image，可以用 `PreparedResources` 管理资源的生命周期。
   `KernelResource` 是从中借用的视图。
4. **读取报告。** 提供者检查相关资源，报告按查询汇总观察结果。每个候选值都附有证据。
   多次观察可能支持同一个值，也可能得到互相冲突的值。
5. **判断是否采用结果。** 取值前检查 `usable()`。推导结果可能依赖其他查询。
   即使直接查到的候选值一致，也可能因依赖项而无法使用。查看 `supportingFacts()` 即可追溯原因。

可以先试试[直接发起一次请求](../guides/reading-results_ZH.md)，或[复用同一份 Image 发起两次请求](../guides/reuse-image_ZH.md)。
