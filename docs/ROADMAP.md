# Kernel Symbol Extractor roadmap

[简体中文](ROADMAP_ZH.md) · [Project home](../README.md)

## Automatic rule generation

Our goal is to let you supply a `boot.img` and a field name like `task_struct.prio`, then see the field offset and the instructions that reveal it.

- [ ] Generate rules from local source and compiler flags, starting with the [three Android 5.10 ARM64 examples](../samples/code-rules/README.md).
- [ ] Match Android GKI source to a kernel release and build number.
- [ ] Find public vendor source by device model and firmware version.
- [ ] Find functions that access the field and check whether they agree on its offset in the target image.

## Interactive terminal

- [ ] Select files, edit queries and compare the sources of conflicting results.
- [ ] Save queries as JSON to rerun them in [CLI scripts](guides/cli.md).

## Optional indexing and interactive queries

KSE currently focuses on extracting the information needed for each request and its dependencies. Future work includes the following options.

- [ ] Build a reusable index for an input before you know every question you want to ask. Look up any indexed symbol, type, member or other entry later.
- [ ] Stream matches as they become available so callers can process large query results incrementally.
