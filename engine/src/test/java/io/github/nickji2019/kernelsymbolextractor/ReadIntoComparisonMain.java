package io.github.nickji2019.kernelsymbolextractor;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipFile;

/** Runs identical workloads while selecting the original or current three fill implementations. */
public final class ReadIntoComparisonMain {
    private static final List<String> FILL_CLASSES = List.of(
            "io.github.nickji2019.kernelsymbolextractor.internal.input.JdkSources",
            "io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader",
            "io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources");

    public static void main(String[] args) throws Exception {
        boolean original = Boolean.parseBoolean(args[0]);
        URL[] classpath = Arrays.stream(args[2].split(java.io.File.pathSeparator))
                .map(path -> {
                    try { return Path.of(path).toUri().toURL(); }
                    catch (java.net.MalformedURLException failure) { throw new IllegalArgumentException(failure); }
                }).toArray(URL[]::new);
        try (ZipFile prior = new ZipFile(args[1]);
                URLClassLoader loader = new URLClassLoader(classpath, ClassLoader.getPlatformClassLoader()) {
                    @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
                        if (original && FILL_CLASSES.stream().anyMatch(prefix ->
                                name.equals(prefix) || name.startsWith(prefix + "$"))) {
                            var entry = prior.getEntry(name.replace('.', '/') + ".class");
                            if (entry == null) throw new ClassNotFoundException(name);
                            try (var input = prior.getInputStream(entry)) {
                                byte[] bytes = input.readAllBytes();
                                return defineClass(name, bytes, 0, bytes.length);
                            } catch (java.io.IOException failure) {
                                throw new ClassNotFoundException(name, failure);
                            }
                        }
                        return super.findClass(name);
                    }
                }) {
            loader.loadClass(args[3]).getMethod("main", String[].class)
                    .invoke(null, (Object) Arrays.copyOfRange(args, 4, args.length));
        }
    }
}
