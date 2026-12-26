/*
 * Runs workloads in an observed child JVM for query-count tests.
 */

package io.github.nickji2019.kernelsymbolextractor;

import com.sun.jdi.Bootstrap;
import com.sun.jdi.VMDisconnectedException;
import com.sun.jdi.VirtualMachine;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;

import java.io.File;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Owns the child JVM. Observers install requests before resuming the VMStart event. */
public final class ObservedJvm {
    /** Prevents construction of this JVM observation utility. */
    private ObservedJvm() {}

    /** Launches the workload in a child JVM and lets the observer inspect it. */
    public static <T> T run(Class<?> workload, Observer<T> observer, Class<?>... dependencies)
            throws Exception {
        var connector = Bootstrap.virtualMachineManager().defaultConnector();
        var arguments = connector.defaultArguments();
        arguments.get("main").setValue(workload.getName());
        arguments
                .get("options")
                .setValue(
                        "--add-modules=jdk.jdi -cp \""
                                + childClasspath(workload, dependencies)
                                + "\"");
        var vm = connector.launch(arguments);
        var child = vm.process();
        try {
            T result = observer.observe(vm);
            assertTrue(child.waitFor(10, TimeUnit.SECONDS), "child did not exit");
            assertEquals(
                    0,
                    child.exitValue(),
                    () ->
                            child.errorReader()
                                    .lines()
                                    .limit(10)
                                    .collect(java.util.stream.Collectors.joining("\n")));
            return result;
        } finally {
            try {
                vm.dispose();
            } catch (VMDisconnectedException ignored) {
                // Normal child exit closes the connection.
            } finally {
                if (child.isAlive()) child.destroyForcibly().waitFor();
            }
        }
    }

    /** Builds the classpath needed by the child JVM from the workload and dependencies. */
    private static String childClasspath(Class<?> workload, Class<?>[] dependencies)
            throws Exception {
        var paths = new LinkedHashSet<String>();
        var classes =
                new LinkedHashSet<>(
                        List.of(
                                workload,
                                KernelExtractors.class,
                                BuildIdentityProvider.class,
                                kotlin.Unit.class));
        Collections.addAll(classes, dependencies);
        for (var type : classes)
            paths.add(
                    Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI())
                            .toString());
        // Gradle places generated identity resources outside its Java and Kotlin class directories.
        for (var url : Collections.list(workload.getClassLoader().getResources("")))
            if (url.getProtocol().equals("file")) paths.add(Path.of(url.toURI()).toString());
        return String.join(File.pathSeparator, paths);
    }

    /** Observes a running child virtual machine and returns a measured result. */
    @FunctionalInterface
    public interface Observer<T> {
        /** Collects the observation from the launched virtual machine. */
        T observe(VirtualMachine vm) throws Exception;
    }
}
