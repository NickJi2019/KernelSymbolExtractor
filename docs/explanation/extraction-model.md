# How a source becomes a result

**English** · [简体中文](extraction-model_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

Imagine you want the size of a type in a kernel image. You know which
file to read and what question to ask. The same file might contain a symbol
table and type metadata, or neither.

1. **Supply the bytes.** A `KernelSource` borrows a stable `ByteBuffer` window or opens a `Path`.
   A `KernelSource` pairs that access with a declaration such as Android
   boot or raw BTF. The declaration tells KSE how to interpret the bytes.
2. **Ask a typed question.** Keep the object returned by
   `FactQuery.typeSize("timespec64")`. It describes the question and
   determines the type returned by `report.result(query)`.
3. **Choose the lifetime.** Direct extraction prepares and closes resources
   for you. To reuse an Image across requests, open a `PreparedResources`
   owner. A `KernelResource` is a view borrowed from that owner.
4. **Read the report.** Providers inspect relevant resources. A report
   groups observations by query. A candidate pairs a value with evidence.
   Multiple observations can support one value. Different values can conflict.
5. **Decide what to use.** Check `usable()` before selecting a value.
   A derived answer may depend on other queries. Follow `supportingFacts()`
   to see why an answer was withheld, even when the direct candidates agree.

Try [one direct request](../guides/reading-results.md) or
[two requests over the same Image](../guides/reuse-image.md).

## How several sources answer a query

Since 1.1.0, [blocking and async extraction](../guides/async-extraction.md#process-several-sources-together)
can prepare independent inputs in parallel. A symbol map can supply an address while BTF supplies
a type size. Reading an object member waits for both the address and the layout.

Check that the inputs belong to the same kernel build. The report groups evidence in input
and provider order. Finishing first gives a source no priority. Conflicting candidates remain visible.

## Why an answer can have incomplete coverage

Since 1.1.0, independent read sites can support an offset once a local read rule meets its policy. Other paths may remain unexplored, so the report keeps `complete=false`. The same observations cannot establish that every normal return matches or that an event is absent throughout a domain. See the [result decision table](../guides/reading-results.md).
