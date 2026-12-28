# Unreleased changes

**English** · [简体中文](unreleased_ZH.md) · [Documentation home](../README.md)

These changes follow [1.0.0](1.0.0.md). The next version number is pending.

## Asynchronous extraction and progress

`KernelExtractors` and a `KernelExtractor` configured with rules now offer `extractAsync`.
You can [show progress, cancel a task and read the report in the background](../guides/async-extraction.md).
Existing synchronous `extract` calls still wait for completion. Report formats and
caller responsibilities for serialization are unchanged.

## Check your sources before upgrading

- Synchronous and asynchronous extraction now process independent sources concurrently
  by default. Source methods may run on worker threads. If they rely on the calling
  thread's `ThreadLocal` values, [set the limit to one](../guides/async-extraction.md#limit-parallel-sources)
  for synchronous calls. Async calls still run in the background at a limit of one.
- A fatal error stops remaining work. Parallel execution may expose a different set of
  errors from a serial run. Cleanup failures still take precedence over extraction failures.
- `analyzePrepared`, external provider calls and streaming scans remain blocking.
