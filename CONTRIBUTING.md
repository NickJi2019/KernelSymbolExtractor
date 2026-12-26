# Build and test KSE

Run the Gradle wrapper from a checkout with JDK 21. Set `ANDROID_HOME`
to an SDK with platform 37. Gradle also configures the Android project
when selecting an engine task. The Java target is 17.

| Change | First check |
|---|---|
| Java API, resource preparation or provider | `./gradlew :engine:test` |
| One engine test | `./gradlew :engine:test --tests '*KernelResourcesFdtTest'` |
| Main JAR for a separate consumer | `./gradlew :engine:publishAllPublicationsToStagingRepository` |

Use [the local repository setup](README.md#consumer-requirements) to test
the staged JAR from another project. Module tasks leave unrelated artifacts
in place. Check the version and artifact you actually resolved.

## Platform builds in this checkout

The Android AAR bundles arm64-v8a native code. Install NDK 30.0.16248370
and CMake 3.22.1. The JVM decoder build requires macOS arm64 and a native
toolchain. See [module boundaries](docs/reference/module-boundaries.md)
before changing shared code.

The root `./gradlew publishAllPublicationsToStagingRepository` clears the
local staging directory and rebuilds the entire set, including both native
targets. Run it only when testing that set. Local staging does not publish
to Central or establish that a signed release is ready.

For a change to a public method, include a caller example and a test for
the failure path. Keep file moves separate from behavior changes. See
[engineering practices](docs/development/engineering-standards.md).
