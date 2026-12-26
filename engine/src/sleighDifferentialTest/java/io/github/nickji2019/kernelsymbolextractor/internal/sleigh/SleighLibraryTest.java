package io.github.nickji2019.kernelsymbolextractor.internal.sleigh;

import java.io.*;
import java.util.Properties;
import java.net.URLClassLoader;
import java.net.URL;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SleighLibraryTest {
    @Test void malformedManifestIsTypedAndFailureRemainsTerminal() throws Exception {
        URL classes = SleighLibrary.class.getProtectionDomain().getCodeSource().getLocation();
        try (var loader = new URLClassLoader(new URL[]{classes, io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder.class.getProtectionDomain().getCodeSource().getLocation()},ClassLoader.getPlatformClassLoader()) {
            @Override public InputStream getResourceAsStream(String name) {
                if (name.equals(SleighLibrary.ROOT.substring(1)+"backend.properties"))
                    return new ByteArrayInputStream(new byte[]{'k','=','\\','u','X','X','X','X'});
                return super.getResourceAsStream(name);
            }
        }) {
            var type = loader.loadClass(SleighLibrary.class.getName());
            var method = type.getDeclaredMethod("ensureLoaded"); method.setAccessible(true);
            assertEquals("VERSION_MISMATCH",method.invoke(null).toString());
            assertEquals("VERSION_MISMATCH",method.invoke(null).toString());
        }
    }
    @Test void manifestRejectsTruncationAndChangedBytes() throws Exception {
        var manifest = new Properties();
        manifest.load(new ByteArrayInputStream(SleighLibrary.resource("backend.properties",16384)));
        var bytes = SleighLibrary.resource("AARCH64.sla",2*1024*1024);
        assertDoesNotThrow(() -> SleighLibrary.verify(bytes,manifest.getProperty("language.sha256"),manifest.getProperty("language.length")));
        assertThrows(SleighLibrary.InvalidIdentity.class,() -> SleighLibrary.verify(bytes,manifest.getProperty("language.sha256"),"1"));
        bytes[32] ^= 1;
        assertThrows(SleighLibrary.InvalidIdentity.class,() -> SleighLibrary.verify(bytes,manifest.getProperty("language.sha256"),manifest.getProperty("language.length")));
    }
    @Test void missingAndOversizedResourcesAreRejected() {
        assertThrows(FileNotFoundException.class,() -> SleighLibrary.resource("absent",1024));
        assertThrows(IOException.class,() -> SleighLibrary.bounded(new ByteArrayInputStream(new byte[9]),8));
    }
    @Test void bundledIdentityAndMemoryDecodeAgree() {
        assertNull(SleighLibrary.ensureLoaded());
        var result = new JniSleighDecoderFactory().open();
        var ready = assertInstanceOf(io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder.OpenResult.Ready.class,result);
        ready.decoder().close();
        assertEquals(0,NativeBindings.liveNative());
    }
}
