package io.github.nickji2019.kernelsymbolextractor.internal.sleigh;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder.Failure;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.util.Properties;

/** One load attempt per defining classloader. Native contexts remain call-owned. */
final class SleighLibrary {
    static final String ROOT = "/META-INF/kernel-symbol-extractor/sleigh/";
    private static boolean attempted;
    private static Failure failure;
    private static byte[] language;
    private SleighLibrary() {}

    static synchronized Failure ensureLoaded() {
        if (attempted) return failure;
        // A fatal VM error propagates, but must not leave the loader apparently successful.
        attempted = true;
        failure = Failure.NATIVE_UNAVAILABLE;
        try {
            Properties manifest = new Properties();
            try { manifest.load(new ByteArrayInputStream(resource("backend.properties", 16 * 1024))); }
            catch (IllegalArgumentException malformed) { throw new InvalidIdentity(); }
            byte[] candidate = resource("AARCH64.sla", 2 * 1024 * 1024);
            verify(candidate, manifest.getProperty("language.sha256"), manifest.getProperty("language.length"));
            if ("Dalvik".equals(System.getProperty("java.vm.name"))) {
                System.loadLibrary("kse_sleigh");
            } else {
                if (!"Mac OS X".equals(System.getProperty("os.name"))
                        || !("aarch64".equals(System.getProperty("os.arch")) || "arm64".equals(System.getProperty("os.arch"))))
                    return failure;
                byte[] library = resource("macos-aarch64/libkse_sleigh.dylib", 16 * 1024 * 1024);
                verify(library, manifest.getProperty("native.sha256"), manifest.getProperty("native.length"));
                loadJvm(library);
            }
            if (!manifest.getProperty("identity", "").equals(NativeBindings.identityNative())
                    || !Integer.toString(NativeBindings.revisionNative()).equals(manifest.getProperty("wire.revision")))
                throw new InvalidIdentity();
            language = candidate;
            failure = null;
        } catch (InvalidIdentity mismatch) {
            failure = Failure.VERSION_MISMATCH;
        } catch (CleanupFailed cleanup) {
            failure = Failure.CLEANUP_FAILED;
        } catch (IOException | UnsatisfiedLinkError | SecurityException unavailable) {
            failure = Failure.NATIVE_UNAVAILABLE;
        }
        return failure;
    }

    // Only JNI reads these bytes; they never escape the adapter or enter caller-owned state.
    static synchronized byte[] language() {
        if (!attempted || failure != null || language == null) throw new IllegalStateException("Backend not loaded");
        return language;
    }
    static byte[] resource(String name, int maximum) throws IOException {
        try (InputStream stream = SleighLibrary.class.getResourceAsStream(ROOT + name)) {
            if (stream == null) throw new FileNotFoundException("Missing bundled SLEIGH resource");
            return bounded(stream, maximum);
        }
    }
    static byte[] bounded(InputStream stream, int maximum) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] block = new byte[8192];
        int count;
        while ((count = stream.read(block)) != -1) {
            if (count == 0 || count > maximum - bytes.size()) throw new IOException("Invalid bundled resource length");
            bytes.write(block, 0, count);
        }
        return bytes.toByteArray();
    }
    static void verify(byte[] bytes, String expectedHash, String expectedLength) throws InvalidIdentity {
        if (!Integer.toString(bytes.length).equals(expectedLength) || !digest(bytes).equals(expectedHash)) throw new InvalidIdentity();
    }
    private static String digest(byte[] bytes) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
            char[] hex = new char[hash.length * 2];
            String alphabet = "0123456789abcdef";
            for (int i = 0; i < hash.length; i++) {
                hex[i * 2] = alphabet.charAt((hash[i] & 255) >>> 4);
                hex[i * 2 + 1] = alphabet.charAt(hash[i] & 15);
            }
            return new String(hex);
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    private static void loadJvm(byte[] bytes) throws IOException, CleanupFailed {
        Path directory = Files.createTempDirectory("kse-sleigh-", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        Path file = null;
        Throwable pending = null;
        try {
            file = directory.resolve("libkse_sleigh.dylib");
            Files.write(file, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            System.load(file.toAbsolutePath().toString());
        } catch (IOException | RuntimeException | Error error) {
            pending = error;
            throw error;
        } finally {
            Exception cleanup = null;
            try { if (file != null) Files.deleteIfExists(file); } catch (IOException | SecurityException error) { cleanup = error; }
            try { Files.delete(directory); } catch (IOException | SecurityException error) {
                if (cleanup == null) cleanup = error; else cleanup.addSuppressed(error);
            }
            if (cleanup != null) {
                if (pending instanceof Error && !(pending instanceof UnsatisfiedLinkError)) pending.addSuppressed(cleanup);
                else throw new CleanupFailed();
            }
        }
    }
    static final class InvalidIdentity extends Exception {}
    private static final class CleanupFailed extends Exception {}
}
