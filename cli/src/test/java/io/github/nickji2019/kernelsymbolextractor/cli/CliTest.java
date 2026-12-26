/*
 * Checks command execution, report output, input snapshots, and stream ownership using synthetic
 * fixtures.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Tests CLI behavior using temporary requests and artifact fixtures. */
class CliTest {
    @TempDir Path dir;

    /**
     * Checks that automatic selection affects report output and the exit status according to output
     * usability.
     */
    @Test
    void autoSelectionChangesOnlyTheOutputAndItsExitCode() throws Exception {
        byte[] image = image();
        var words = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN);
        StringBuilder symbols = new StringBuilder("ffff000000000000 T _text\n");
        List<CodeRule> rules = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            int pc = 256 + 64 * i, value = i == 3 ? 136 : 132;
            words.putInt(pc, 0xb9400000 | (value / 4 << 10))
                    .putInt(pc + 4, 0x51019000)
                    .putInt(pc + 8, 0xd65f03c0);
            symbols.append(String.format("ffff00000000%04x T caller%d%n", pc, i));
            var o = offset("prio");
            rules.add(
                    CodeRules.memberOffset(
                            "task_struct",
                            "prio",
                            o,
                            returnsAll(
                                    scope("caller" + i),
                                    argument(0),
                                    subtract(load32(o), u32(100)))));
        }
        var root =
                Map.of(
                        "format",
                        "kse.request",
                        "revision",
                        1,
                        "sources",
                        List.of(
                                Map.of("id", "image", "kind", "arm64_image"),
                                Map.of("id", "symbols", "kind", "system_map")),
                        "codeRules",
                        Map.of("rules", ModelNodes.tree(rules, Map.of())),
                        "queries",
                        List.of(
                                Map.of(
                                        "id",
                                        "prio",
                                        "kind",
                                        "member_offset",
                                        "typeName",
                                        "task_struct",
                                        "memberPath",
                                        List.of("prio"),
                                        "providers",
                                        List.of("arm64_disassembly"))));
        var requestBytes = new ByteArrayOutputStream();
        JsonDocument.write(requestBytes, root);
        Path request = write("request.json", requestBytes.toByteArray());
        var paths =
                Map.of(
                        "image",
                        write("image", image),
                        "symbols",
                        write("symbols", ascii(symbols.toString())));
        Path plain = dir.resolve("plain.json"), selected = dir.resolve("selected.json");
        var errors = new ByteArrayOutputStream();
        assertEquals(
                1,
                Main.run(
                        arguments(request, plain, paths),
                        new ByteArrayOutputStream(),
                        new PrintStream(errors)));
        var args = new ArrayList<>(List.of(arguments(request, selected, paths)));
        args.add("--auto-select");
        assertEquals(
                0,
                Main.run(
                        args.toArray(String[]::new),
                        new ByteArrayOutputStream(),
                        new PrintStream(errors)),
                errors.toString());
        var result = parsed(Files.readAllBytes(selected));
        assertEquals(true, result.get("autoSelect"));
        var nodes =
                JsonDocument.array(result.get("nodes"), "$").stream()
                        .map(n -> JsonDocument.object(n, "$"))
                        .toList();
        assertTrue(
                nodes.stream()
                        .anyMatch(
                                n ->
                                        "fact_output".equals(n.get("node"))
                                                && "conflict_with_usable_value"
                                                        .equals(n.get("state"))
                                                && Boolean.TRUE.equals(n.get("outputUsable"))));
        assertTrue(
                nodes.stream()
                        .anyMatch(
                                n ->
                                        "fact_result".equals(n.get("node"))
                                                && "conflict".equals(n.get("state"))
                                                && Boolean.FALSE.equals(n.get("usable"))));
        assertTrue(
                nodes.stream()
                        .anyMatch(
                                n ->
                                        "selection.agreement".equals(n.get("node"))
                                                && "3".equals(n.get("numerator"))
                                                && "4".equals(n.get("denominator"))));
    }

    /** Checks that a full request runs all six providers and serializes the resulting report. */
    @Test
    void fullRequestRunsAllSixProvidersAndSerializesTheSameReport() throws Exception {
        Path image = write("image", image()),
                symbols =
                        write(
                                "symbols",
                                ascii(
                                        "ffff000000000000 T _text\nffff000000000100 T task_prio\nffff000000000180 T bpf_get_current_pid_tgid\nffff000000000200 D init_foo\n"));
        Path btf = write("btf", btf()),
                tree =
                        write(
                                "tree",
                                fdt(
                                        node(
                                                "",
                                                Map.of("model", ascii("base\0")),
                                                node(
                                                        "sw",
                                                        Map.of(),
                                                        node(
                                                                "uefi",
                                                                Map.of(),
                                                                node(
                                                                        "uefiplat",
                                                                        Map.of(
                                                                                "payload",
                                                                                ascii(
                                                                                        "[MemoryMap]\n0xA8000000, 0x10000000, \"Kernel\", AddMem, SYS_MEM, SYS_MEM_CAP, Reserv, WRITE_BACK_XN\n[Config]\n"))))))));
        String json =
                """
                {"format":"kse.request","revision":1,
                 "sources":[{"id":"image","kind":"arm64_image","textImageOffset":"0"},{"id":"symbols","kind":"system_map"},
                            {"id":"btf","kind":"raw_btf","target":"aarch64_le"},{"id":"tree","kind":"raw_fdt"}],
                 "views":[{"id":"base","kind":"base","baseChild":{"source":"tree","childIndex":0}}],
                 "codeRules":SAMPLE_RULES,
                 "queries":[
                  {"id":"prio","kind":"member_offset","typeName":"task_struct","memberPath":["prio"],"providers":["arm64_disassembly"]},
                  {"id":"pid","kind":"member_offset","typeName":"task_struct","memberPath":["pid"],"providers":["arm64_disassembly"]},
                  {"id":"tgid","kind":"member_offset","typeName":"task_struct","memberPath":["tgid"],"providers":["arm64_disassembly"]},
                  {"id":"size","kind":"type_size","typeName":"foo"},
                  {"id":"symbol","kind":"symbol_lookup","symbolName":"init_foo","addressSpace":"static_virtual"},
                  {"id":"object","kind":"initialized_object","symbolName":"init_foo","typeName":"foo"},
                  {"id":"model","kind":"device_tree_property","view":"base","path":"/","propertyName":"model"},
                  {"id":"physical","kind":"physical_region","view":"base","label":"Kernel"}]}
                """.replace("SAMPLE_RULES", CodecTest.rulesJson());
        Path request = write("request.json", ascii(json)), output = dir.resolve("report.json");
        var paths = Map.of("image", image, "symbols", symbols, "btf", btf, "tree", tree);
        var document = CodecTest.read(json);
        var direct = CliExecution.execute(document, paths);
        Set<ProviderKind> observed = EnumSet.noneOf(ProviderKind.class);
        for (var query : direct.report().request().queries()) {
            var result = direct.report().result(query);
            assertTrue(result.usable(), query + ": " + result.state());
            result.candidates()
                    .forEach(c -> c.evidence().forEach(e -> observed.add(e.providerKind())));
        }
        assertEquals(EnumSet.allOf(ProviderKind.class), observed);
        long[] expected = {132, 0x618, 0x61c};
        for (int i = 0; i < 3; i++)
            assertEquals(
                    expected[i],
                    ((FactValue.OffsetValue)
                                    direct.report()
                                            .result(direct.bound().request().queries().get(i))
                                            .candidates()
                                            .get(0)
                                            .value())
                            .value()
                            .toBits());
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        assertEquals(
                0,
                Main.run(arguments(request, output, paths), out, new PrintStream(err)),
                err.toString());
        assertEquals(0, out.size());
        assertEquals(0, err.size());
        var root = parsed(Files.readAllBytes(output));
        assertEquals("completed", root.get("terminal"));
        assertFalse(Files.readString(output).contains(dir.toString()));
        assertEquals(
                8,
                JsonDocument.array(
                                JsonDocument.object(root.get("request"), "$").get("queries"), "$")
                        .size());
        var exported = new ByteArrayOutputStream();
        new ReportWriter(direct.bound().sourceIds())
                .write(exported, document, direct.bound(), direct.report(), direct.preparation());
        assertEquals(parsed(exported.toByteArray()), root);
    }

    /** Checks that selected vendor children and overlay order are explicit in the report. */
    @Test
    void selectedVendorChildAndOverlayOrderAreExplicit() throws Exception {
        byte[] first = fdt(node("", Map.of("model", ascii("first\0")))),
                second = fdt(node("", Map.of("model", ascii("second\0"))));
        ByteBuffer vendor =
                ByteBuffer.allocate(8192 + first.length + second.length)
                        .order(ByteOrder.LITTLE_ENDIAN);
        vendor.put(ascii("VNDRBOOT"))
                .putInt(8, 3)
                .putInt(12, 4096)
                .putInt(24, 1)
                .putInt(2096, 2112)
                .putInt(2100, first.length + second.length);
        vendor.position(8192).put(first).put(second);
        Path base = write("vendor", vendor.array());
        Path overlay =
                write(
                        "overlay",
                        fdt(
                                node(
                                        "",
                                        Map.of(),
                                        node(
                                                "fragment@0",
                                                Map.of("target-path", ascii("/\0")),
                                                node(
                                                        "__overlay__",
                                                        Map.of("model", ascii("overlay\0")))))));
        String json =
                """
                {"format":"kse.request","revision":1,"sources":[{"id":"base","kind":"vendor_boot"},{"id":"overlay","kind":"raw_fdt"}],
                 "views":[{"id":"second","kind":"base","baseChild":{"source":"base","childIndex":1}},
                          {"id":"composite","kind":"overlay","baseChild":{"source":"base","childIndex":1},"overlays":[{"source":"overlay","childIndex":0}]},
                          {"id":"missing","kind":"base","baseChild":{"source":"base","childIndex":2}}],
                 "queries":[{"id":"second","kind":"device_tree_property","view":"second","path":"/","propertyName":"model"},
                            {"id":"composite","kind":"device_tree_property","view":"composite","path":"/","propertyName":"model"},
                            {"id":"missing","kind":"device_tree_property","view":"missing","path":"/","propertyName":"model"}]}
                """;
        var done =
                CliExecution.execute(
                        CodecTest.read(json), Map.of("base", base, "overlay", overlay));
        for (int i = 0; i < 2; i++) {
            var result = done.report().result(done.bound().request().queries().get(i));
            assertTrue(result.usable());
            assertArrayEquals(
                    ascii(i == 0 ? "second\0" : "overlay\0"),
                    ((FactValue.DeviceTreePropertyValue) result.candidates().get(0).value())
                            .bytes());
        }
        assertFalse(done.report().result(done.bound().request().queries().get(2)).usable());
    }

    /** Checks that input snapshots remain stable during execution and their leases close. */
    @Test
    void inputSnapshotsStayStableAndCloseTheirLeases() throws Exception {
        Path input = write("source", new byte[] {1, 2, 3});
        ArtifactSource source;
        try (SnapshotSources snapshots = SnapshotSources.capture(Map.of("source", input))) {
            source = snapshots.sources().get("source");
            Files.write(input, new byte[] {9, 9, 9});
            try (var lease = source.openRead()) {
                assertEquals(1, lease.readFully(0, 1).asReadOnlyBuffer().get());
                assertEquals(2, lease.readFully(1, 1).asReadOnlyBuffer().get());
                assertThrows(IOException.class, () -> lease.readFully(3, 1));
            }
        }
        assertThrows(IOException.class, source::openRead);
    }

    /** Checks that output does not replace an existing or concurrently created target. */
    @Test
    void outputNeverReplacesAnExistingOrConcurrentlyCreatedTarget() throws Exception {
        Path target = write("target", ascii("keep"));
        assertThrows(
                FileAlreadyExistsException.class,
                () -> new CliOutput(target, new ByteArrayOutputStream()));
        assertEquals("keep", Files.readString(target));
        Files.delete(target);
        try (CliOutput output = new CliOutput(target, new ByteArrayOutputStream())) {
            output.stream().write(ascii("new"));
            assertEquals("new", Files.readString(target));
            assertThrows(
                    FileAlreadyExistsException.class,
                    () -> new CliOutput(target, new ByteArrayOutputStream()));
        }
        assertEquals("new", Files.readString(target));
    }

    /** Checks that a stream write failure does not append a second terminal document. */
    @Test
    void outputFailureDoesNotAppendAnotherDocument() throws Exception {
        Path request = write("request.json", ascii(CodecTest.request(CodecTest.MEMBER)));
        var stdout =
                new ByteArrayOutputStream() {
                    /** Flushes the wrapped stream without changing its ownership. */
                    @Override
                    public void flush() throws IOException {
                        throw new IOException();
                    }
                };
        assertEquals(
                3,
                Main.run(
                        new String[] {"extract", "--request", request.toString(), "--output", "-"},
                        stdout,
                        new PrintStream(new ByteArrayOutputStream())));
        assertEquals("completed", parsed(stdout.toByteArray()).get("terminal"));
    }

    /** Checks CLI exit codes and confirms standard streams remain caller-owned. */
    @Test
    void exitCodesAndStandardStreamOwnershipAreExplicit() throws Exception {
        Path request = write("request.json", ascii(CodecTest.request(CodecTest.MEMBER)));
        var stdout =
                new ByteArrayOutputStream() {
                    /** Closes the test stream without closing the process stream it wraps. */
                    public void close() {
                        fail("caller stream closed");
                    }
                };
        var errors = new ByteArrayOutputStream();
        assertEquals(
                1,
                Main.run(
                        new String[] {"extract", "--request", request.toString(), "--output", "-"},
                        stdout,
                        new PrintStream(errors)));
        assertEquals("completed", parsed(stdout.toByteArray()).get("terminal"));
        assertEquals(
                2,
                Main.run(
                        new String[] {"extract", "--auto-select"},
                        stdout,
                        new PrintStream(errors)));
        assertEquals(
                2,
                Main.run(
                        new String[] {"extract", "--input", "bad"},
                        stdout,
                        new PrintStream(errors)));
        assertEquals(
                3,
                Main.run(
                        new String[] {"extract", "--request", request.toString(), "--output", "-"},
                        new OutputStream() {
                            /**
                             * Writes one byte to the test stream and records the attempted output.
                             */
                            public void write(int value) throws IOException {
                                throw new IOException();
                            }
                        },
                        new PrintStream(errors)));
        Thread.currentThread().interrupt();
        try {
            assertEquals(
                    130,
                    Main.run(
                            new String[] {
                                "extract", "--request", request.toString(), "--output", "-"
                            },
                            stdout,
                            new PrintStream(errors)));
        } finally {
            assertTrue(Thread.interrupted());
        }
    }

    /** Checks that an input read failure emits only safe terminal fields. */
    @Test
    void readFailureProducesOnlySafeTerminalFields() throws Exception {
        Path request =
                write(
                        "request.json",
                        ascii(
                                CodecTest.request(CodecTest.MEMBER)
                                        .replace(
                                                "\"sources\":[]",
                                                "\"sources\":[{\"id\":\"private\",\"kind\":\"arm64_image\"}]")));
        var stdout = new ByteArrayOutputStream();
        var errors = new ByteArrayOutputStream();
        assertEquals(
                3,
                Main.run(
                        new String[] {
                            "extract",
                            "--request",
                            request.toString(),
                            "--input",
                            "private=" + dir.resolve("secret"),
                            "--output",
                            "-"
                        },
                        stdout,
                        new PrintStream(errors)));
        assertEquals("failed", parsed(stdout.toByteArray()).get("terminal"));
        assertFalse(stdout.toString().contains(dir.toString()));
        assertFalse(errors.toString().contains(dir.toString()));
    }

    /** Builds the argument vector for the request, output, and input path bindings. */
    static String[] arguments(Path request, Path output, Map<String, Path> paths) {
        var args =
                new ArrayList<>(
                        List.of(
                                "extract",
                                "--request",
                                request.toString(),
                                "--output",
                                output.toString()));
        paths.forEach(
                (id, path) -> {
                    args.add("--input");
                    args.add(id + "=" + path);
                });
        return args.toArray(String[]::new);
    }

    /** Writes fixture bytes to a named temporary file and returns its path. */
    Path write(String name, byte[] bytes) throws IOException {
        return Files.write(dir.resolve(name), bytes);
    }

    /** Parses serialized output into the JSON value model for assertions. */
    static Map<String, Object> parsed(byte[] bytes) throws IOException {
        return JsonDocument.object(JsonDocument.read(new ByteArrayInputStream(bytes)), "$");
    }

    /** Encodes the supplied text as ASCII fixture bytes. */
    static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    /** Builds a minimal arm64 image fixture. */
    static byte[] image() {
        ByteBuffer image = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
        image.putLong(16, 4096).putInt(56, 0x644d5241).putInt(516, 42);
        int[] prio = {0xb9408400, 0x51019000, 0xd65f03c0},
                ids =
                        {
                            0xd5384108,
                            0xb40000a8,
                            0xb9461d09,
                            0xb9861908,
                            0xaa098100,
                            0xd65f03c0,
                            0x928002a0,
                            0xd65f03c0
                        };
        for (int i = 0; i < prio.length; i++) image.putInt(256 + i * 4, prio[i]);
        for (int i = 0; i < ids.length; i++) image.putInt(384 + i * 4, ids[i]);
        return image.array();
    }

    /** Builds a minimal BTF fixture. */
    static byte[] btf() {
        byte[] strings = ascii("\0int\0foo\0bar\0");
        ByteBuffer out =
                ByteBuffer.allocate(24 + 40 + strings.length).order(ByteOrder.LITTLE_ENDIAN);
        out.putShort((short) 0xeb9f)
                .put((byte) 1)
                .put((byte) 0)
                .putInt(24)
                .putInt(0)
                .putInt(40)
                .putInt(40)
                .putInt(strings.length);
        out.putInt(1).putInt(1 << 24).putInt(4).putInt(0);
        out.putInt(5).putInt((4 << 24) | 1).putInt(16).putInt(9).putInt(1).putInt(32).put(strings);
        return out.array();
    }

    /** Represents a synthetic FDT node with named properties and child nodes. */
    record Node(String name, Map<String, byte[]> properties, List<Node> children) {}

    /** Creates a synthetic device-tree node with the supplied properties and children. */
    static Node node(String name, Map<String, byte[]> properties, Node... children) {
        return new Node(name, properties, List.of(children));
    }

    /** Encodes the synthetic node tree as an FDT byte sequence. */
    static byte[] fdt(Node root) {
        ByteBuffer structure = ByteBuffer.allocate(4096).order(ByteOrder.BIG_ENDIAN);
        ByteArrayOutputStream strings = new ByteArrayOutputStream();
        Map<String, Integer> names = new LinkedHashMap<>();
        append(root, structure, strings, names);
        structure.putInt(9);
        int length = structure.position(), stringsOffset = 56 + length;
        ByteBuffer image =
                ByteBuffer.allocate(stringsOffset + strings.size()).order(ByteOrder.BIG_ENDIAN);
        image.putInt(0xd00dfeed)
                .putInt(image.capacity())
                .putInt(56)
                .putInt(stringsOffset)
                .putInt(40)
                .putInt(17)
                .putInt(16)
                .putInt(0)
                .putInt(strings.size())
                .putInt(length);
        image.position(56).put(structure.array(), 0, length).put(strings.toByteArray());
        return image.array();
    }

    /** Writes one node and its properties into the FDT structure and strings blocks. */
    static void append(
            Node node,
            ByteBuffer structure,
            ByteArrayOutputStream strings,
            Map<String, Integer> names) {
        structure.putInt(1).put(ascii(node.name() + "\0"));
        pad(structure);
        node.properties()
                .forEach(
                        (name, value) -> {
                            int offset =
                                    names.computeIfAbsent(
                                            name,
                                            key -> {
                                                int at = strings.size();
                                                strings.writeBytes(ascii(key + "\0"));
                                                return at;
                                            });
                            structure.putInt(3).putInt(value.length).putInt(offset).put(value);
                            pad(structure);
                        });
        node.children().forEach(child -> append(child, structure, strings, names));
        structure.putInt(2);
    }

    /** Pads the structure buffer to the FDT alignment boundary. */
    static void pad(ByteBuffer buffer) {
        while (buffer.position() % 4 != 0) buffer.put((byte) 0);
    }
}
