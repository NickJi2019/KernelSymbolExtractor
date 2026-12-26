/*
 * Implements the standalone blocking command line for request validation, analysis, and report
 * output.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import static java.util.stream.Collectors.collectingAndThen;
import static java.util.stream.Collectors.toList;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;

/** Standalone blocking CLI. Java library callers continue to use the existing typed API. */
public final class Main {
    /** Prevents instantiation of the command-line entry-point utility class. */
    private Main() {}

    /** Runs the CLI with process streams and exits with the command's status. */
    public static void main(String[] args) {
        Thread caller = Thread.currentThread();
        CountDownLatch finished = new CountDownLatch(1);
        Thread cancellation =
                new Thread(
                        () -> {
                            caller.interrupt();
                            boolean interrupted = false;
                            while (true)
                                try {
                                    finished.await();
                                    break;
                                } catch (InterruptedException ignored) {
                                    interrupted = true;
                                }
                            if (interrupted) Thread.currentThread().interrupt();
                        },
                        "kse-cli-cancellation");
        Runtime.getRuntime().addShutdownHook(cancellation);
        int exit;
        try {
            exit = run(args, System.out, System.err);
        } finally {
            finished.countDown();
            try {
                Runtime.getRuntime().removeShutdownHook(cancellation);
            } catch (IllegalStateException shuttingDown) {
                /* Hook owns cancellation. */
            }
        }
        if (exit != 0) System.exit(exit);
    }

    /** Holds the parsed request path, source bindings, output destination, and selection mode. */
    record Arguments(Path request, Map<String, Path> inputs, Path output, boolean autoSelect) {}

    /**
     * Parses the extract command and its options, rejecting missing, repeated, or malformed
     * arguments.
     */
    static Arguments arguments(String[] args) {
        if (args.length == 0 || !args[0].equals("extract"))
            throw JsonDocument.bad("cli.command", "$args");
        Path request = null, output = null;
        boolean outputSeen = false, autoSelect = false;
        Map<String, Path> inputs = new LinkedHashMap<>();
        for (int i = 1; i < args.length; i++) {
            String option = args[i];
            if (option.equals("--auto-select")) {
                if (autoSelect) throw JsonDocument.bad("cli.duplicate_option", "$args");
                autoSelect = true;
                continue;
            }
            if (!Set.of("--request", "--input", "--output").contains(option) || ++i == args.length)
                throw JsonDocument.bad("cli.option", "$args");
            String value = args[i];
            switch (option) {
                case "--request" -> {
                    if (request != null) throw JsonDocument.bad("cli.duplicate_option", "$args");
                    request = Paths.get(value);
                }
                case "--output" -> {
                    if (outputSeen) throw JsonDocument.bad("cli.duplicate_option", "$args");
                    outputSeen = true;
                    output =
                            value.equals("-")
                                    ? null
                                    : Paths.get(value).toAbsolutePath().normalize();
                }
                case "--input" -> {
                    int equals = value.indexOf('=');
                    if (equals < 1 || equals == value.length() - 1)
                        throw JsonDocument.bad("cli.binding", "$args");
                    String id = JsonDocument.id(value.substring(0, equals), "$args");
                    if (inputs.put(id, Paths.get(value.substring(equals + 1))) != null)
                        throw JsonDocument.bad("cli.duplicate_binding", "$args");
                }
            }
        }
        if (request == null || !outputSeen) throw JsonDocument.bad("cli.required_option", "$args");
        return new Arguments(request, Collections.unmodifiableMap(inputs), output, autoSelect);
    }

    /** Runs one CLI invocation using the supplied streams and returns its process status. */
    static int run(String[] args, OutputStream stdout, PrintStream stderr) {
        if (Arrays.equals(args, new String[] {"--help"})) {
            try {
                stdout.write(
                        "kse extract --request request.json --input source=file --output report.json|- [--auto-select]\n"
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                stdout.flush();
                return 0;
            } catch (IOException failure) {
                stderr.println("output.io");
                return 3;
            }
        }
        try {
            Arguments options = arguments(args);
            if (!Files.isRegularFile(options.request()))
                throw JsonDocument.bad("request.regular_file_required", "$");
            RequestDocument document;
            try (InputStream input = Files.newInputStream(options.request())) {
                document = RequestCodec.read(input);
            }
            if (!options.inputs()
                    .keySet()
                    .equals(
                            new HashSet<>(
                                    document.sources().stream()
                                            .map(RequestDocument.Source::id)
                                            .collect(
                                                    collectingAndThen(
                                                            toList(),
                                                            Collections::unmodifiableList)))))
                throw JsonDocument.bad("request.source_bindings", "$.sources");
            if (options.output() != null
                    && Files.exists(options.output(), LinkOption.NOFOLLOW_LINKS))
                throw JsonDocument.bad("output.exists", "$args");
            CliExecution.Completed done = null;
            Map<String, Object> failure = null;
            int exit = 3;
            try {
                done = CliExecution.execute(document, options.inputs());
            } catch (CliExecution.Terminal terminal) {
                if (terminal.getSuppressed().length != 0 || terminal.phase.equals("cleanup")) {
                    stderr.println("cleanup.failed");
                    return 3;
                }
                if (terminal.exit == 130) {
                    stderr.println("call.cancelled");
                    return 130;
                }
                failure = failure(terminal.phase, terminal.code, terminal.detail);
                stderr.println(terminal.code);
                exit = terminal.exit;
            } catch (IOException problem) {
                if (problem instanceof SnapshotSources.CleanupFailure
                        || problem.getSuppressed().length != 0) {
                    stderr.println("cleanup.failed");
                    return 3;
                }
                if (Thread.currentThread().isInterrupted()) {
                    stderr.println("call.cancelled");
                    return 130;
                }
                failure = failure("io", "cli.io", "none");
                stderr.println("cli.io");
            }
            SnapshotSources.checkpoint();
            try (CliOutput output = new CliOutput(options.output(), stdout)) {
                if (done != null) {
                    boolean allUsable =
                            new ReportWriter(done.bound().sourceIds())
                                    .write(
                                            output.stream(),
                                            document,
                                            done.bound(),
                                            done.report(),
                                            done.preparation(),
                                            options.autoSelect());
                    exit = allUsable ? 0 : 1;
                } else {
                    JsonDocument.write(output.stream(), failure);
                }
            }
            return exit;
        } catch (DocumentException invalid) {
            stderr.println(invalid.code + " at " + invalid.location);
            return 2;
        } catch (InvalidPathException invalid) {
            stderr.println("cli.path_invalid");
            return 2;
        } catch (FileAlreadyExistsException exists) {
            stderr.println("output.exists");
            return 2;
        } catch (IOException failure) {
            stderr.println(Thread.currentThread().isInterrupted() ? "call.cancelled" : "cli.io");
            return Thread.currentThread().isInterrupted() ? 130 : 3;
        } catch (RuntimeException failure) {
            stderr.println("cli.internal");
            return 3;
        }
    }

    /** Builds the safe terminal-failure fields serialized when execution cannot complete. */
    private static Map<String, Object> failure(String phase, String code, String detail) {
        return Map.of(
                "format",
                "kse.report",
                "revision",
                1,
                "terminal",
                "failed",
                "phase",
                phase,
                "reason",
                code,
                "detail",
                detail);
    }
}
