package io.github.nickji2019.kernelsymbolextractor.jvm.internal;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.CapstoneAarch64Decoder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Loads the fixed native resource packaged with this JVM artifact. */
final class JvmNativeLoader {
    private enum State { UNTRIED, LOADED, NATIVE_UNAVAILABLE, ALLOCATION_FAILED }
    private static State state = State.UNTRIED;

    private JvmNativeLoader() {}

    static synchronized Aarch64Decoder.Failure load() {
        if (state == State.UNTRIED) {
            try {
                String resource = resourceFor(System.getProperty("os.name"), System.getProperty("os.arch"));
                state = resource == null ? State.NATIVE_UNAVAILABLE :
                        loadResource(resource, CapstoneAarch64Decoder.class);
            } catch (OutOfMemoryError failure) {
                state = State.ALLOCATION_FAILED;
            } catch (SecurityException failure) {
                state = State.NATIVE_UNAVAILABLE;
            }
        }
        return switch (state) {
            case LOADED -> null;
            case ALLOCATION_FAILED -> Aarch64Decoder.Failure.ALLOCATION_FAILED;
            case UNTRIED, NATIVE_UNAVAILABLE -> Aarch64Decoder.Failure.NATIVE_UNAVAILABLE;
        };
    }

    static String resourceFor(String osName, String architecture) {
        if (osName == null || architecture == null) return null;
        String os = osName.toLowerCase(java.util.Locale.ROOT);
        String arch = architecture.toLowerCase(java.util.Locale.ROOT);
        if (!(os.equals("mac os x") || os.equals("macos")) ||
                !(arch.equals("aarch64") || arch.equals("arm64"))) return null;
        return "/META-INF/native/macos-aarch64/libkernel_symbol_extractor_decoder.dylib";
    }

    private static State loadResource(String resource, Class<?> anchor) {
        Path temporary = null;
        try {
            InputStream input = anchor.getResourceAsStream(resource);
            if (input == null) return State.NATIVE_UNAVAILABLE;
            try (input) {
                temporary = Files.createTempFile("kse-decoder-", ".dylib");
                temporary.toFile().deleteOnExit();
                Files.copy(input, temporary, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (OutOfMemoryError failure) {
            deleteBestEffort(temporary);
            return State.ALLOCATION_FAILED;
        } catch (IOException | SecurityException failure) {
            deleteBestEffort(temporary);
            return State.NATIVE_UNAVAILABLE;
        }

        try {
            System.load(temporary.toAbsolutePath().toString());
        } catch (OutOfMemoryError failure) {
            deleteBestEffort(temporary);
            return State.ALLOCATION_FAILED;
        } catch (LinkageError | SecurityException failure) {
            deleteBestEffort(temporary);
            return State.NATIVE_UNAVAILABLE;
        }

        // A successful System.load is terminal for this classloader, even if immediate deletion fails.
        try {
            Files.deleteIfExists(temporary);
        } catch (IOException | SecurityException | OutOfMemoryError ignored) {
            // The VM owns the loaded image until process exit; deleteOnExit remains registered.
        }
        return State.LOADED;
    }

    static Aarch64Decoder.Failure loadResourceForTest(String resource) {
        State result = loadResource(resource, CapstoneAarch64Decoder.class);
        return switch (result) {
            case LOADED -> null;
            case ALLOCATION_FAILED -> Aarch64Decoder.Failure.ALLOCATION_FAILED;
            case UNTRIED, NATIVE_UNAVAILABLE -> Aarch64Decoder.Failure.NATIVE_UNAVAILABLE;
        };
    }

    private static void deleteBestEffort(Path temporary) {
        if (temporary == null) return;
        try {
            Files.deleteIfExists(temporary);
        } catch (IOException | SecurityException | OutOfMemoryError ignored) {
            // Preserve the load failure as the terminal result.
        }
    }
}
